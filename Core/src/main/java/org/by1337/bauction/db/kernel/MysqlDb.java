package org.by1337.bauction.db.kernel;

import me.wyne.connection.api.ConnectionProvider;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.scheduler.BukkitTask;
import org.by1337.bauction.Main;
import org.by1337.bauction.api.util.UniqueName;
import org.by1337.bauction.db.action.Action;
import org.by1337.bauction.db.action.ActionGiveMoney;
import org.by1337.bauction.db.action.ActionType;
import org.by1337.bauction.db.event.BuyItemCountEvent;
import org.by1337.bauction.db.event.BuyItemEvent;
import org.by1337.bauction.menu.ActiveMenuTracker;
import org.by1337.bauction.network.Packet;
import org.by1337.bauction.network.PacketConnection;
import org.by1337.bauction.network.PacketListener;
import org.by1337.bauction.network.PacketType;
import org.by1337.bauction.network.impl.*;
import org.by1337.bauction.util.auction.Category;
import org.by1337.bauction.util.auction.Sorting;
import org.by1337.bauction.util.config.DbCfg;
import org.by1337.bauction.util.player.MoneyGiver;
import org.by1337.blib.util.NameKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * SQL storage backend backed 100% by the shared ConnectionSource HikariCP pool.
 * Never opens DriverManager connections and never closes the shared ConnectionPool;
 * every borrow is closed via try-with-resources and every write commits explicitly
 * because ConnectionSource disables auto-commit by default.
 */
public class MysqlDb extends FileDataBase implements PacketListener {

    @FunctionalInterface
    private interface SqlWork {
        void run(Connection conn) throws SQLException;
    }

    @FunctionalInterface
    private interface SqlQuery<T> {
        T run(Connection conn) throws SQLException;
    }

    private final ConnectionProvider connectionProvider;
    private final ExecutorService writeExecutor;
    private final PacketConnection packetConnection;
    private final UUID server = UUID.randomUUID();
    @Nullable
    private final BukkitTask logClearTask;
    private final BukkitTask updateTask;
    private final boolean isHead;
    private volatile long lastLogCheck;
    private final MoneyGiver moneyGiver;

    public MysqlDb(
            Map<NameKey, Category> categoryMap,
            Map<NameKey, Sorting> sortingMap,
            DbCfg dbCfg,
            @NotNull ConnectionProvider connectionProvider
    ) throws SQLException {
        super(categoryMap, sortingMap);
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "ConnectionProvider is null");
        if (!this.connectionProvider.isActive()) {
            throw new SQLException("ConnectionSource pool is not active!");
        }
        this.isHead = dbCfg.isHead();
        this.writeExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "bauction-cs-writer");
            t.setDaemon(true);
            return t;
        });
        this.packetConnection = new PacketConnection(this);
        this.moneyGiver = new MoneyGiver(this);

        createTables();

        if (isHead) {
            logClearTask = Bukkit.getScheduler().runTaskTimerAsynchronously(
                    Main.getInstance(),
                    () -> enqueueWrite(conn -> {
                        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM logs WHERE time < ?")) {
                            ps.setLong(1, System.currentTimeMillis() - 3600000L / 2);
                            ps.executeUpdate();
                        }
                    }),
                    500, 3600000L / 2
            );
        } else {
            logClearTask = null;
        }
        updateTask = Bukkit.getScheduler().runTaskTimerAsynchronously(Main.getInstance(), () -> update(), 40, 40);
    }

    private void createTables() throws SQLException {
        String[] createTableStatements = {
                """
CREATE TABLE IF NOT EXISTS give_money (
  server VARBINARY(36) NOT NULL,
  uuid VARCHAR(36) NOT NULL,
  count DOUBLE NOT NULL
)""",
                """
CREATE TABLE IF NOT EXISTS unsold_items (
  uuid VARBINARY(36) NOT NULL PRIMARY KEY,
  seller_uuid VARCHAR(36) NOT NULL,
  item TEXT NOT NULL,
  delete_via BIGINT NOT NULL,
  expired BIGINT NOT NULL,
  compressed BOOLEAN NOT NULL
)""",
                """
CREATE TABLE IF NOT EXISTS sell_items (
  uuid VARBINARY(36) NOT NULL PRIMARY KEY,
  seller_uuid VARCHAR(36) NOT NULL,
  item TEXT NOT NULL,
  seller_name VARCHAR(50) NOT NULL,
  price DOUBLE NOT NULL,
  sale_by_the_piece BOOLEAN NOT NULL,
  tags TEXT NOT NULL,
  time_listed_for_sale BIGINT NOT NULL,
  removal_date BIGINT NOT NULL,
  material VARCHAR(50) NOT NULL,
  amount TINYINT NOT NULL,
  price_for_one DOUBLE NOT NULL,
  sell_for TEXT NOT NULL,
  server VARBINARY(36) NOT NULL,
  compressed BOOLEAN NOT NULL
)""",
                """
CREATE TABLE IF NOT EXISTS users (
  uuid VARBINARY(36) NOT NULL PRIMARY KEY,
  name VARCHAR(50) NOT NULL,
  deal_count INT NOT NULL,
  deal_sum DOUBLE NOT NULL
)""",
                """
CREATE TABLE IF NOT EXISTS logs (
  time BIGINT NOT NULL,
  type VARCHAR(20) NOT NULL,
  owner VARCHAR(36) NOT NULL,
  server VARCHAR(36) NOT NULL,
  uuid VARCHAR(36),
  INDEX idx_time (time)
)""",
                """
CREATE TABLE IF NOT EXISTS bid_items (
  uuid VARBINARY(36) NOT NULL PRIMARY KEY,
  seller_uuid VARCHAR(36) NOT NULL,
  seller_name VARCHAR(50) NOT NULL,
  item TEXT NOT NULL,
  compressed BOOLEAN NOT NULL,
  tags TEXT NOT NULL,
  material VARCHAR(50) NOT NULL,
  amount TINYINT NOT NULL,
  start_price DOUBLE NOT NULL,
  current_price DOUBLE NOT NULL,
  step DOUBLE NOT NULL,
  create_time BIGINT NOT NULL,
  expiry_time BIGINT NOT NULL,
  server VARBINARY(36) NOT NULL
)""",
                """
CREATE TABLE IF NOT EXISTS bids (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  bid_item_uuid VARCHAR(36) NOT NULL,
  bidder_uuid VARCHAR(36) NOT NULL,
  bidder_name VARCHAR(50) NOT NULL,
  price DOUBLE NOT NULL,
  timestamp BIGINT NOT NULL,
  INDEX idx_bid_item (bid_item_uuid)
)""",
                """
CREATE TABLE IF NOT EXISTS auction_history (
  id VARCHAR(36) NOT NULL PRIMARY KEY,
  seller_uuid VARCHAR(36) NOT NULL,
  seller_name VARCHAR(50) NOT NULL,
  buyer_uuid VARCHAR(36) NOT NULL,
  buyer_name VARCHAR(50) NOT NULL,
  item TEXT NOT NULL,
  compressed BOOLEAN NOT NULL,
  amount INT NOT NULL,
  total_price DOUBLE NOT NULL,
  timestamp BIGINT NOT NULL,
  displayed BOOLEAN NOT NULL,
  INDEX idx_hist_seller (seller_uuid)
)""",
                """
CREATE TABLE IF NOT EXISTS auction_prefs (
  uuid VARCHAR(36) NOT NULL PRIMARY KEY,
  sound_enabled BOOLEAN NOT NULL,
  mode VARCHAR(16) NOT NULL,
  category_key VARCHAR(64) NOT NULL,
  market_sorting_key VARCHAR(64) NOT NULL,
  bids_sorting_key VARCHAR(64) NOT NULL
)"""
        };

        executeTransactionSync(conn -> {
            for (String sql : createTableStatements) {
                try (PreparedStatement ps = conn.prepareStatement(sql.replace("\n", " "))) {
                    ps.execute();
                }
            }
        });
    }

    private <T> T executeRead(@NotNull SqlQuery<T> query) throws SQLException {
        if (!connectionProvider.isActive()) {
            throw new SQLException("ConnectionSource pool is not active");
        }
        try (Connection conn = connectionProvider.getConnectionPool().getConnection()) {
            return query.run(conn);
        }
    }

    private void executeTransactionSync(@NotNull SqlWork work) throws SQLException {
        if (!connectionProvider.isActive()) {
            throw new SQLException("ConnectionSource pool is not active");
        }
        try (Connection conn = connectionProvider.getConnectionPool().getConnection()) {
            try {
                work.run(conn);
                if (!conn.getAutoCommit()) {
                    conn.commit();
                }
            } catch (Throwable t) {
                if (!conn.getAutoCommit()) {
                    try {
                        conn.rollback();
                    } catch (SQLException suppressed) {
                        t.addSuppressed(suppressed);
                    }
                }
                if (t instanceof SQLException sqlEx) {
                    throw sqlEx;
                }
                throw new SQLException("Transaction failed", t);
            }
        }
    }

    private void enqueueWrite(@NotNull SqlWork work) {
        if (writeExecutor.isShutdown()) {
            try {
                executeTransactionSync(work);
            } catch (SQLException e) {
                Main.getMessage().error("Failed executing fallback SQL write", e);
            }
            return;
        }
        writeExecutor.execute(() -> {
            try {
                executeTransactionSync(work);
            } catch (SQLException e) {
                Main.getMessage().error("Failed executing ConnectionSource SQL write", e);
            }
        });
    }

    public void enqueueGiveMoney(@NotNull String toServer, @NotNull UUID playerUuid, double count) {
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO give_money (server, uuid, count) VALUES (?, ?, ?)")) {
                ps.setString(1, toServer);
                ps.setString(2, playerUuid.toString());
                ps.setDouble(3, count);
                ps.executeUpdate();
            }
        });
    }

    private void writeLog(Connection conn, Action action) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO logs (time, type, owner, server, uuid) VALUES (?, ?, ?, ?, ?)")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setString(2, action.getType().name());
            ps.setString(3, action.getOwner() == null ? "null" : action.getOwner().toString());
            ps.setString(4, server.toString());
            ps.setString(5, action.getItem() == null ? "null" : action.getItem().getKey());
            ps.executeUpdate();
        }
    }

    @Override
    protected void unsoldItemRemover() {
        if (removeExpiredItems) {
            unsoldItemRemChecker = () -> {
                long time = System.currentTimeMillis();
                try {
                    long sleep = 50L * 5;
                    int removed = 0;
                    while (getUnsoldItemsSize() > 0) {
                        UnsoldItem unsoldItem = getFirstUnsoldItem();
                        if (unsoldItem.getDeleteVia() < time) {
                            if (isHead) {
                                removeUnsoldItem(unsoldItem.getUniqueName());
                            } else {
                                super.removeUnsoldItem(unsoldItem.getUniqueName());
                            }
                            removed++;
                            if (removed >= 30)
                                break;
                        } else {
                            sleep = Math.min((unsoldItem.getDeleteVia() - time) + 50, 50L * 100);
                            break;
                        }
                    }
                    if (unsoldItemRemCheckerTask == null || unsoldItemRemCheckerTask.isCancelled()) return;
                    unsoldItemRemCheckerTask = Bukkit.getScheduler().runTaskLaterAsynchronously(Main.getInstance(), unsoldItemRemChecker, Math.max(1L, sleep / 50));
                } catch (Exception e) {
                    Main.getMessage().error(e);
                }
            };
            unsoldItemRemCheckerTask = Bukkit.getScheduler().runTaskLaterAsynchronously(Main.getInstance(), unsoldItemRemChecker, 20L);
        }
    }

    @Override
    protected void expiredItem(SellItem item) {
        if (isHead) {
            super.expiredItem(item);
        } else {
            super.removeSellItem(item.getUniqueName());
            ActiveMenuTracker.broadcastSellItemRemoved(item.getUniqueName());
        }
    }

    @Override
    protected void expiredBidItem(BidItem bidItem) {
        if (isHead) {
            super.expiredBidItem(bidItem);
        } else {
            super.removeBidItem(bidItem.getUniqueName());
            ActiveMenuTracker.broadcastBidItemRemoved(bidItem.getUniqueName());
        }
    }

    @Override
    public void addSellItem(@NotNull SellItem sellItem) {
        super.addSellItem(sellItem);
        Action action = new Action(ActionType.ADD_SELL_ITEM, sellItem.getSellerUuid(), sellItem.getUniqueName(), server);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sell_items (uuid, seller_uuid, item, seller_name, price, sale_by_the_piece, tags, time_listed_for_sale, removal_date, material, amount, price_for_one, sell_for, server, compressed) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, sellItem.getUniqueName().getKey());
                ps.setString(2, sellItem.getSellerUuid().toString());
                ps.setString(3, sellItem.getItem());
                ps.setString(4, sellItem.getSellerName());
                ps.setDouble(5, sellItem.getPrice());
                ps.setBoolean(6, sellItem.isSaleByThePiece());
                ps.setString(7, String.join(",", sellItem.getTags()));
                ps.setLong(8, sellItem.getTimeListedForSale());
                ps.setLong(9, sellItem.getRemovalDate());
                ps.setString(10, sellItem.getMaterial().name());
                ps.setInt(11, sellItem.getAmount());
                ps.setDouble(12, sellItem.getPriceForOne());
                ps.setString(13, String.join(",", sellItem.sellFor));
                ps.setString(14, sellItem.getServer());
                ps.setBoolean(15, sellItem.isCompressed());
                ps.executeUpdate();
            }
            writeLog(conn, action);
        });
        packetConnection.saveSend(new PacketAddSellItem(sellItem));
    }

    @Override
    protected void replaceUser(User user) {
        super.replaceUser(user);
        enqueueUpsertUser(user);
        packetConnection.saveSend(new PacketUpdateUser(user));
    }

    @Override
    protected User addUser(User user) {
        super.addUser(user);
        enqueueUpsertUser(user);
        packetConnection.saveSend(new PacketUpdateUser(user));
        return user;
    }

    private void enqueueUpsertUser(@NotNull User user) {
        UUID uuid = user.getUuid();
        String name = user.getNickName();
        int dealCount = user.getDealCount();
        double dealSum = user.getDealSum();
        Action action = new Action(ActionType.UPDATE_USER, uuid, null, server);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO users (uuid, name, deal_count, deal_sum) VALUES (?, ?, ?, ?) " +
                            "ON DUPLICATE KEY UPDATE name = VALUES(name), deal_count = VALUES(deal_count), deal_sum = VALUES(deal_sum)")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, name);
                ps.setInt(3, dealCount);
                ps.setDouble(4, dealSum);
                ps.executeUpdate();
            }
            writeLog(conn, action);
        });
    }

    private void updateUsers(UUID user, UUID user1) {
        User buyer = getUser(user);
        User owner = getUser(user1);
        if (buyer != null) {
            enqueueUpsertUser(buyer);
            packetConnection.saveSend(new PacketUpdateUser(buyer));
        }
        if (owner != null) {
            enqueueUpsertUser(owner);
            packetConnection.saveSend(new PacketUpdateUser(owner));
        }
    }

    @Override
    public void validateAndRemoveItem(BuyItemEvent event) {
        super.validateAndRemoveItem(event);
        if (event.isValid()) {
            updateUsers(event.getUser().getUuid(), event.getSellItem().getSellerUuid());
        }
    }

    @Override
    public void validateAndRemoveItem(BuyItemCountEvent event) {
        super.validateAndRemoveItem(event);
        if (event.isValid()) {
            updateUsers(event.getUser().getUuid(), event.getSellItem().getSellerUuid());
        }
    }

    @Override
    public UnsoldItem removeUnsoldItem(UniqueName name) {
        UnsoldItem unsoldItem = super.removeUnsoldItem(name);
        Action action = new Action(ActionType.REMOVE_UNSOLD_ITEM, unsoldItem.getSellerUuid(), name, server);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM unsold_items WHERE uuid = ?")) {
                ps.setString(1, name.getKey());
                ps.executeUpdate();
            }
            writeLog(conn, action);
        });
        packetConnection.saveSend(new PacketRemoveUnsoldItem(name));
        return unsoldItem;
    }

    @Override
    public void addUnsoldItem(UnsoldItem unsoldItem) {
        super.addUnsoldItem(unsoldItem);
        Action action = new Action(ActionType.ADD_UNSOLD_ITEM, unsoldItem.getSellerUuid(), unsoldItem.uniqueName, server);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO unsold_items (uuid, seller_uuid, item, delete_via, expired, compressed) VALUES (?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, unsoldItem.getUniqueName().getKey());
                ps.setString(2, unsoldItem.getSellerUuid().toString());
                ps.setString(3, unsoldItem.getItem());
                ps.setLong(4, unsoldItem.getDeleteVia());
                ps.setLong(5, unsoldItem.getExpired());
                ps.setBoolean(6, unsoldItem.compressed);
                ps.executeUpdate();
            }
            writeLog(conn, action);
        });
        packetConnection.saveSend(new PacketAddUnsoldItem(unsoldItem));
    }

    @Override
    public SellItem removeSellItem(UniqueName name) {
        SellItem item = super.removeSellItem(name);
        Action action = new Action(ActionType.REMOVE_SELL_ITEM, item.getSellerUuid(), item.getUniqueName(), server);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sell_items WHERE uuid = ?")) {
                ps.setString(1, name.getKey());
                ps.executeUpdate();
            }
            writeLog(conn, action);
        });
        packetConnection.saveSend(new PacketRemoveSellItem(name));
        return item;
    }

    @Override
    public void addBidItem(@NotNull BidItem bidItem) {
        super.addBidItem(bidItem);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO bid_items (uuid, seller_uuid, seller_name, item, compressed, tags, material, amount, start_price, current_price, step, create_time, expiry_time, server) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, bidItem.getUniqueName().getKey());
                ps.setString(2, bidItem.getSellerUuid().toString());
                ps.setString(3, bidItem.getSellerName());
                ps.setString(4, bidItem.getItem());
                ps.setBoolean(5, bidItem.isCompressed());
                ps.setString(6, String.join(",", bidItem.getTags()));
                ps.setString(7, bidItem.getMaterial().name());
                ps.setInt(8, bidItem.getAmount());
                ps.setDouble(9, bidItem.getStartPrice());
                ps.setDouble(10, bidItem.getCurrentPrice());
                ps.setDouble(11, bidItem.getStep());
                ps.setLong(12, bidItem.getCreateTime());
                ps.setLong(13, bidItem.getExpiryTime());
                ps.setString(14, bidItem.getServer());
                ps.executeUpdate();
            }
        });
    }

    @Override
    public BidItem removeBidItem(@NotNull UniqueName name) {
        BidItem removed = super.removeBidItem(name);
        if (removed != null) {
            String key = name.getKey();
            enqueueWrite(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM bid_items WHERE uuid = ?")) {
                    ps.setString(1, key);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM bids WHERE bid_item_uuid = ?")) {
                    ps.setString(1, key);
                    ps.executeUpdate();
                }
            });
        }
        return removed;
    }

    @Override
    public void updateBidItem(@NotNull BidItem bidItem, long oldExpiryTime) {
        super.updateBidItem(bidItem, oldExpiryTime);
        double curPrice = bidItem.getCurrentPrice();
        long exp = bidItem.getExpiryTime();
        String key = bidItem.getUniqueName().getKey();
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement("UPDATE bid_items SET current_price = ?, expiry_time = ? WHERE uuid = ?")) {
                ps.setDouble(1, curPrice);
                ps.setLong(2, exp);
                ps.setString(3, key);
                ps.executeUpdate();
            }
        });
    }

    @Override
    public void addBid(@NotNull Bid bid) {
        super.addBid(bid);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO bids (bid_item_uuid, bidder_uuid, bidder_name, price, timestamp) VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, bid.getBidItemKey());
                ps.setString(2, bid.getBidderUuid().toString());
                ps.setString(3, bid.getBidderName());
                ps.setDouble(4, bid.getPrice());
                ps.setLong(5, bid.getTimestamp());
                ps.executeUpdate();
            }
        });
    }

    @Override
    public void addHistoryItem(@NotNull HistoryItem item) {
        super.addHistoryItem(item);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO auction_history (id, seller_uuid, seller_name, buyer_uuid, buyer_name, item, compressed, amount, total_price, timestamp, displayed) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, item.getId());
                ps.setString(2, item.getSellerUuid().toString());
                ps.setString(3, item.getSellerName());
                ps.setString(4, item.getBuyerUuid().toString());
                ps.setString(5, item.getBuyerName());
                ps.setString(6, item.getItem());
                ps.setBoolean(7, item.isCompressed());
                ps.setInt(8, item.getAmount());
                ps.setDouble(9, item.getTotalPrice());
                ps.setLong(10, item.getTimestamp());
                ps.setBoolean(11, item.isDisplayed());
                ps.executeUpdate();
            }
        });
    }

    @Override
    public void markHistoryDisplayed(@NotNull String historyId) {
        super.markHistoryDisplayed(historyId);
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement("UPDATE auction_history SET displayed = TRUE WHERE id = ?")) {
                ps.setString(1, historyId);
                ps.executeUpdate();
            }
        });
    }

    @Override
    public void savePlayerPrefs(@NotNull PlayerPrefs prefs) {
        super.savePlayerPrefs(prefs);
        String uuidStr = prefs.getUuid().toString();
        boolean sound = prefs.isSoundEnabled();
        String mode = prefs.getMode() == null ? PlayerPrefs.MODE_MARKET : prefs.getMode();
        String cat = prefs.getCategoryKey() == null ? "any" : prefs.getCategoryKey();
        String mSort = prefs.getMarketSortingKey() == null ? "" : prefs.getMarketSortingKey();
        String bSort = prefs.getBidsSortingKey() == null ? "" : prefs.getBidsSortingKey();
        enqueueWrite(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO auction_prefs (uuid, sound_enabled, mode, category_key, market_sorting_key, bids_sorting_key) " +
                            "VALUES (?, ?, ?, ?, ?, ?) " +
                            "ON DUPLICATE KEY UPDATE sound_enabled = VALUES(sound_enabled), mode = VALUES(mode), " +
                            "category_key = VALUES(category_key), market_sorting_key = VALUES(market_sorting_key), bids_sorting_key = VALUES(bids_sorting_key)")) {
                ps.setString(1, uuidStr);
                ps.setBoolean(2, sound);
                ps.setString(3, mode);
                ps.setString(4, cat);
                ps.setString(5, mSort);
                ps.setString(6, bSort);
                ps.executeUpdate();
            }
        });
    }

    @Override
    public void load() {
        List<SellItem> items = new ArrayList<>();
        List<User> users = new ArrayList<>();
        List<UnsoldItem> unsoldItems = new ArrayList<>();
        List<BidItem> bidItems = new ArrayList<>();
        List<Bid> bids = new ArrayList<>();
        List<HistoryItem> history = new ArrayList<>();
        List<PlayerPrefs> prefs = new ArrayList<>();

        try {
            executeRead(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM sell_items");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) items.add(SellItem.fromResultSet(rs));
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM users");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) users.add(User.fromResultSet(rs));
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM unsold_items");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) unsoldItems.add(UnsoldItem.fromResultSet(rs));
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM bid_items");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) bidItems.add(BidItem.fromResultSet(rs));
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM bids ORDER BY timestamp ASC");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) bids.add(Bid.fromResultSet(rs));
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM auction_history ORDER BY timestamp DESC LIMIT 5000");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) history.add(HistoryItem.fromResultSet(rs));
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM auction_prefs");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) prefs.add(PlayerPrefs.fromResultSet(rs));
                }
                return null;
            });
        } catch (SQLException e) {
            Main.getMessage().error("Failed loading BAuction data via ConnectionSource", e);
        }

        writeLock(() -> {
            lastLogCheck = System.currentTimeMillis();
            if (!items.isEmpty() || !users.isEmpty() || !unsoldItems.isEmpty()) {
                load(items, users, unsoldItems);
            }
            if (!bidItems.isEmpty() || !bids.isEmpty() || !history.isEmpty() || !prefs.isEmpty()) {
                loadExtras(bidItems, bids, history, prefs);
            }
        });
    }

    private List<Action> parseLogs() {
        List<Action> actions = new ArrayList<>();
        long since = lastLogCheck;
        try {
            executeRead(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT type, owner, uuid FROM logs WHERE time > ? AND server != ?")) {
                    ps.setLong(1, since);
                    ps.setString(2, server.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            actions.add(Action.fromResultSet(rs));
                        }
                    }
                }
                return null;
            });
        } catch (SQLException e) {
            Main.getMessage().error("Failed polling logs via ConnectionSource", e);
        }
        lastLogCheck = System.currentTimeMillis();
        return actions;
    }

    private void applyLogs(List<Action> actions) {
        if (actions.isEmpty()) {
            return;
        }
        try {
            executeRead(conn -> {
                for (Action action : actions) {
                    try {
                        switch (action.getType()) {
                            case ADD_SELL_ITEM -> {
                                if (action.getItem() == null || hasSellItem(action.getItem())) break;
                                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM sell_items WHERE uuid = ?")) {
                                    ps.setString(1, action.getItem().getKey());
                                    try (ResultSet rs = ps.executeQuery()) {
                                        if (!rs.next()) break;
                                        SellItem sellItem = SellItem.fromResultSet(rs);
                                        writeLock(() -> addSellItem0(sellItem));
                                    }
                                }
                            }
                            case UPDATE_USER -> {
                                if (action.getOwner() == null) break;
                                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM users WHERE uuid = ?")) {
                                    ps.setString(1, action.getOwner().toString());
                                    try (ResultSet rs = ps.executeQuery()) {
                                        if (!rs.next()) break;
                                        User user = User.fromResultSet(rs);
                                        if (hasUser(user.uuid)) {
                                            writeLock(() -> super.replaceUser(user));
                                        } else {
                                            writeLock(() -> super.addUser(user));
                                        }
                                        boostCheck(user.uuid);
                                    }
                                }
                            }
                            case ADD_UNSOLD_ITEM -> {
                                if (action.getItem() == null || hasUnsoldItem(action.getItem())) break;
                                try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM unsold_items WHERE uuid = ?")) {
                                    ps.setString(1, action.getItem().getKey());
                                    try (ResultSet rs = ps.executeQuery()) {
                                        if (!rs.next()) break;
                                        UnsoldItem unsoldItem = UnsoldItem.fromResultSet(rs);
                                        writeLock(() -> addUnsoldItem0(unsoldItem));
                                    }
                                }
                            }
                            case REMOVE_SELL_ITEM -> {
                                if (action.getItem() == null || !hasSellItem(action.getItem())) break;
                                super.removeSellItem(action.getItem());
                                ActiveMenuTracker.broadcastSellItemRemoved(action.getItem());
                            }
                            case REMOVE_UNSOLD_ITEM -> {
                                if (action.getItem() == null || !hasUnsoldItem(action.getItem())) break;
                                super.removeUnsoldItem(action.getItem());
                            }
                        }
                    } catch (SQLException e) {
                        Main.getMessage().error("failed to apply log '%s'", e, action);
                    }
                }
                return null;
            });
        } catch (SQLException e) {
            Main.getMessage().error("Failed applying logs via ConnectionSource", e);
        }
    }

    @Override
    public void close() {
        super.close();
        if (logClearTask != null) {
            logClearTask.cancel();
        }
        updateTask.cancel();
        writeExecutor.shutdown();
        try {
            if (!writeExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                Main.getMessage().warning("Timed out waiting for ConnectionSource write queue to drain!");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // NOTE: Never close connectionProvider / connectionPool — ConnectionSource owns the shared pool.
        packetConnection.close();
        moneyGiver.close();
    }

    @Override
    public void save() {
        // Writes are committed asynchronously on writeExecutor; wait for drain on close().
    }

    @Override
    protected void update() {
        if ((System.currentTimeMillis() - lastLogCheck) > 1500) {
            applyLogs(parseLogs());
            applyGiveMoney();
        }
    }

    private void applyGiveMoney() {
        List<ActionGiveMoney> actions = new ArrayList<>();
        try {
            executeTransactionSync(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("SELECT uuid, count FROM give_money WHERE server = ?")) {
                    ps.setString(1, Main.getServerId());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            actions.add(ActionGiveMoney.fromResultSet(rs, false));
                        }
                    }
                }
                if (!actions.isEmpty()) {
                    try (PreparedStatement del = conn.prepareStatement("DELETE FROM give_money WHERE server = ?")) {
                        del.setString(1, Main.getServerId());
                        del.executeUpdate();
                    }
                }
            });
        } catch (SQLException e) {
            Main.getMessage().error("Failed applying give_money via ConnectionSource", e);
        }
        for (ActionGiveMoney action : actions) {
            OfflinePlayer player = Bukkit.getOfflinePlayer(action.getUuid());
            Main.getEcon().depositPlayer(player, action.getCount());
        }
    }

    @Override
    public void update(Packet packetIn) {
        int id = packetIn.getType().getId();
        if (id == PacketType.ADD_SELL_ITEM.getId()) {
            SellItem sellItem = ((PacketAddSellItem) packetIn).getSellItem();
            if (hasSellItem(sellItem.getUniqueName())) return;
            writeLock(() -> addSellItem0(sellItem));
        } else if (id == PacketType.UPDATE_USER.getId()) {
            User user = ((PacketUpdateUser) packetIn).getUser();
            if (hasUser(user.uuid)) {
                writeLock(() -> super.replaceUser(user));
            } else {
                writeLock(() -> super.addUser(user));
            }
            boostCheck(user.uuid);
        } else if (id == PacketType.ADD_UNSOLD_ITEM.getId()) {
            UnsoldItem unsoldItem = ((PacketAddUnsoldItem) packetIn).getUnsoldItem();
            if (hasUnsoldItem(unsoldItem.uniqueName)) return;
            writeLock(() -> addUnsoldItem0(unsoldItem));
        } else if (id == PacketType.REMOVE_SELL_ITEM.getId()) {
            UniqueName name = ((PacketRemoveSellItem) packetIn).getName();
            if (!hasSellItem(name)) return;
            super.removeSellItem(name);
            ActiveMenuTracker.broadcastSellItemRemoved(name);
        } else if (id == PacketType.REMOVE_UNSOLD_ITEM.getId()) {
            UniqueName name = ((PacketRemoveUnsoldItem) packetIn).getName();
            if (!hasUnsoldItem(name)) return;
            super.removeUnsoldItem(name);
        }
    }

    @Override
    public void connectionLost() {
    }

    @Override
    public void connectionRestored() {
        Bukkit.getScheduler().runTaskLaterAsynchronously(Main.getInstance(), () -> applyLogs(parseLogs()), 0);
    }

    public PacketConnection getPacketConnection() {
        return packetConnection;
    }

    public MoneyGiver getMoneyGiver() {
        return moneyGiver;
    }
}
