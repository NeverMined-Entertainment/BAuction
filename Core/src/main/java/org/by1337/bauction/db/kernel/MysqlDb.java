package org.by1337.bauction.db.kernel;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.scheduler.BukkitRunnable;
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

import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

public class MysqlDb extends FileDataBase implements PacketListener {

    @FunctionalInterface
    private interface SqlWork {
        void run(Connection conn) throws SQLException;
    }

    private final Connection connection;
    private final PacketConnection packetConnection;
    private final UUID server = UUID.randomUUID();
    private final ConcurrentLinkedQueue<SqlWork> sqlQueue = new ConcurrentLinkedQueue<>();
    private final BukkitTask sqlExecuteTask;
    @Nullable
    private final BukkitTask logClearTask;
    private final BukkitTask updateTask;
    private final boolean isHead;
    private volatile long lastLogCheck;
    private final MoneyGiver moneyGiver;

    public MysqlDb(Map<NameKey, Category> categoryMap, Map<NameKey, Sorting> sortingMap, DbCfg dbCfg) throws SQLException {
        super(categoryMap, sortingMap);
        isHead = dbCfg.isHead();
        packetConnection = new PacketConnection(this);
        moneyGiver = new MoneyGiver(this);
        connection = DriverManager.getConnection(
                "jdbc:mysql://" + dbCfg.getHost() + ":" + dbCfg.getPort() + "/" + dbCfg.getDbName() + "?useUnicode=true&characterEncoding=utf8&autoReconnect=true",
                dbCfg.getUser(), dbCfg.getPassword()
        );

        String[] createTableStatements = {
                //<editor-fold desc="create tables sqls" defaultstate="collapsed">
                """
CREATE TABLE IF NOT EXISTS give_money (server VARBINARY(36) NOT NULL, uuid VARCHAR(36) NOT NULL, count DOUBLE NOT NULL)
""",
                """
CREATE TABLE IF NOT EXISTS unsold_items (
  uuid VARBINARY(36) NOT NULL PRIMARY KEY,
  seller_uuid VARCHAR(36) NOT NULL,
  item TEXT NOT NULL,
  delete_via BIGINT NOT NULL,
  expired BIGINT NOT NULL,
  compressed BOOLEAN NOT NULL
)
""",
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
)
""",
                """
CREATE TABLE IF NOT EXISTS users (
  uuid VARBINARY(36) NOT NULL PRIMARY KEY,
  name VARCHAR(50) NOT NULL,
  deal_count INT NOT NULL,
  deal_sum DOUBLE NOT NULL
)
""",
                """
CREATE TABLE IF NOT EXISTS logs (
  time BIGINT NOT NULL,
  type VARCHAR(20) NOT NULL,
  owner VARCHAR(36) NOT NULL,
  server VARCHAR(36) NOT NULL,
  uuid VARCHAR(36),
  INDEX idx_time (time)
)
""",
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
)
""",
                """
CREATE TABLE IF NOT EXISTS bids (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  bid_item_uuid VARCHAR(36) NOT NULL,
  bidder_uuid VARCHAR(36) NOT NULL,
  bidder_name VARCHAR(50) NOT NULL,
  price DOUBLE NOT NULL,
  timestamp BIGINT NOT NULL,
  INDEX idx_bid_item (bid_item_uuid)
)
""",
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
)
""",
                """
CREATE TABLE IF NOT EXISTS auction_prefs (
  uuid VARCHAR(36) NOT NULL PRIMARY KEY,
  sound_enabled BOOLEAN NOT NULL,
  mode VARCHAR(16) NOT NULL,
  category_key VARCHAR(64) NOT NULL,
  market_sorting_key VARCHAR(64) NOT NULL,
  bids_sorting_key VARCHAR(64) NOT NULL
)
"""
                //</editor-fold>
        };
        for (String sql : createTableStatements) {
            try (PreparedStatement statement = connection.prepareStatement(sql.replace("\n", " "))) {
                statement.execute();
            }
        }

        sqlExecuteTask = //<editor-fold desc="sql execute task" defaultstate="collapsed">
                new BukkitRunnable() {
                    @Override
                    public void run() {
                        SqlWork work = null;
                        for (int index = 0; index < 200; index++) {
                            work = sqlQueue.poll();
                            if (work == null) {
                                break;
                            }
                            try {
                                work.run(connection);
                            } catch (SQLException exception) {
                                Main.getMessage().error("Failed executing mysql write", exception);
                            }
                        }
                        if (work != null) {
                            Main.getMessage().warning("the number of sql requests is more than 200!");
                        }
                    }

                }.runTaskTimerAsynchronously(Main.getInstance(), 10, 1);
        //</editor-fold>

        if (isHead) {
            logClearTask = Bukkit.getScheduler().runTaskTimerAsynchronously(
                    Main.getInstance(),
                    () -> execute("DELETE FROM logs WHERE time < " + (System.currentTimeMillis() - 3600000L / 2)),
                    500, 3600000L / 2
            );
        } else {
            logClearTask = null;
        }
        updateTask = Bukkit.getScheduler().runTaskTimerAsynchronously(Main.getInstance(), () -> update(), 40, 40);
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
                } catch (Exception exception) {
                    Main.getMessage().error(exception);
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
        execute(sellItem.toSql("sell_items"));
        log(new Action(ActionType.ADD_SELL_ITEM, sellItem.getSellerUuid(), sellItem.getUniqueName(), server));
        packetConnection.saveSend(new PacketAddSellItem(sellItem));
    }

    @Override
    protected void replaceUser(User user) {
        super.replaceUser(user);
        execute(user.toSqlUpdate("users"));
        log(new Action(ActionType.UPDATE_USER, user.getUuid(), null, server));
        packetConnection.saveSend(new PacketUpdateUser(user));
    }

    @Override
    protected User addUser(User user) {
        super.addUser(user);
        execute(user.toSql("users"));
        log(new Action(ActionType.UPDATE_USER, user.getUuid(), null, server));
        packetConnection.saveSend(new PacketUpdateUser(user));
        return user;
    }

    private void updateUsers(UUID user, UUID user1) {
        User buyer = getUser(user);
        User owner = getUser(user1);

        if (buyer != null) {
            execute(buyer.toSqlUpdate("users"));
            log(new Action(ActionType.UPDATE_USER, buyer.getUuid(), null, server));
            packetConnection.saveSend(new PacketUpdateUser(buyer));
        }

        if (owner != null) {
            execute(owner.toSqlUpdate("users"));
            log(new Action(ActionType.UPDATE_USER, owner.getUuid(), null, server));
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
        execute("DELETE FROM unsold_items WHERE uuid = '%s';", name.getKey());
        log(new Action(ActionType.REMOVE_UNSOLD_ITEM, unsoldItem.getSellerUuid(), name, server));
        packetConnection.saveSend(new PacketRemoveUnsoldItem(name));
        return unsoldItem;
    }

    @Override
    public void addUnsoldItem(UnsoldItem unsoldItem) {
        super.addUnsoldItem(unsoldItem);
        execute(unsoldItem.toSql("unsold_items"));
        log(new Action(ActionType.ADD_UNSOLD_ITEM, unsoldItem.getSellerUuid(), unsoldItem.uniqueName, server));
        packetConnection.saveSend(new PacketAddUnsoldItem(unsoldItem));
    }

    @Override
    public SellItem removeSellItem(UniqueName name) {
        SellItem item = super.removeSellItem(name);
        execute("DELETE FROM sell_items WHERE uuid = '%s';", name.getKey());
        log(new Action(ActionType.REMOVE_SELL_ITEM, item.getSellerUuid(), item.getUniqueName(), server));
        packetConnection.saveSend(new PacketRemoveSellItem(name));
        return item;
    }

    @Override
    public void addBidItem(@NotNull BidItem bidItem) {
        super.addBidItem(bidItem);
        enqueueWork(conn -> {
            try (PreparedStatement statement = conn.prepareStatement(
                    "INSERT INTO bid_items (uuid, seller_uuid, seller_name, item, compressed, tags, material, amount, start_price, current_price, step, create_time, expiry_time, server) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, bidItem.getUniqueName().getKey());
                statement.setString(2, bidItem.getSellerUuid().toString());
                statement.setString(3, bidItem.getSellerName());
                statement.setString(4, bidItem.getItem());
                statement.setBoolean(5, bidItem.isCompressed());
                statement.setString(6, String.join(",", bidItem.getTags()));
                statement.setString(7, bidItem.getMaterial().name());
                statement.setInt(8, bidItem.getAmount());
                statement.setDouble(9, bidItem.getStartPrice());
                statement.setDouble(10, bidItem.getCurrentPrice());
                statement.setDouble(11, bidItem.getStep());
                statement.setLong(12, bidItem.getCreateTime());
                statement.setLong(13, bidItem.getExpiryTime());
                statement.setString(14, bidItem.getServer());
                statement.executeUpdate();
            }
        });
    }

    @Override
    public BidItem removeBidItem(@NotNull UniqueName name) {
        BidItem removed = super.removeBidItem(name);
        if (removed != null) {
            String key = name.getKey();
            enqueueWork(conn -> {
                try (PreparedStatement statement = conn.prepareStatement("DELETE FROM bid_items WHERE uuid = ?")) {
                    statement.setString(1, key);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = conn.prepareStatement("DELETE FROM bids WHERE bid_item_uuid = ?")) {
                    statement.setString(1, key);
                    statement.executeUpdate();
                }
            });
        }
        return removed;
    }

    @Override
    public void updateBidItem(@NotNull BidItem bidItem, long oldExpiryTime) {
        super.updateBidItem(bidItem, oldExpiryTime);
        double currentPrice = bidItem.getCurrentPrice();
        long expiryTime = bidItem.getExpiryTime();
        String key = bidItem.getUniqueName().getKey();
        enqueueWork(conn -> {
            try (PreparedStatement statement = conn.prepareStatement("UPDATE bid_items SET current_price = ?, expiry_time = ? WHERE uuid = ?")) {
                statement.setDouble(1, currentPrice);
                statement.setLong(2, expiryTime);
                statement.setString(3, key);
                statement.executeUpdate();
            }
        });
    }

    @Override
    public void addBid(@NotNull Bid bid) {
        super.addBid(bid);
        enqueueWork(conn -> {
            try (PreparedStatement statement = conn.prepareStatement(
                    "INSERT INTO bids (bid_item_uuid, bidder_uuid, bidder_name, price, timestamp) VALUES (?, ?, ?, ?, ?)")) {
                statement.setString(1, bid.getBidItemKey());
                statement.setString(2, bid.getBidderUuid().toString());
                statement.setString(3, bid.getBidderName());
                statement.setDouble(4, bid.getPrice());
                statement.setLong(5, bid.getTimestamp());
                statement.executeUpdate();
            }
        });
    }

    @Override
    public void addHistoryItem(@NotNull HistoryItem item) {
        super.addHistoryItem(item);
        enqueueWork(conn -> {
            try (PreparedStatement statement = conn.prepareStatement(
                    "INSERT INTO auction_history (id, seller_uuid, seller_name, buyer_uuid, buyer_name, item, compressed, amount, total_price, timestamp, displayed) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, item.getId());
                statement.setString(2, item.getSellerUuid().toString());
                statement.setString(3, item.getSellerName());
                statement.setString(4, item.getBuyerUuid().toString());
                statement.setString(5, item.getBuyerName());
                statement.setString(6, item.getItem());
                statement.setBoolean(7, item.isCompressed());
                statement.setInt(8, item.getAmount());
                statement.setDouble(9, item.getTotalPrice());
                statement.setLong(10, item.getTimestamp());
                statement.setBoolean(11, item.isDisplayed());
                statement.executeUpdate();
            }
        });
    }

    @Override
    public void markHistoryDisplayed(@NotNull String historyId) {
        super.markHistoryDisplayed(historyId);
        enqueueWork(conn -> {
            try (PreparedStatement statement = conn.prepareStatement("UPDATE auction_history SET displayed = TRUE WHERE id = ?")) {
                statement.setString(1, historyId);
                statement.executeUpdate();
            }
        });
    }

    @Override
    public void savePlayerPrefs(@NotNull PlayerPrefs prefs) {
        super.savePlayerPrefs(prefs);
        String uuidStr = prefs.getUuid().toString();
        boolean sound = prefs.isSoundEnabled();
        String mode = prefs.getMode() == null ? PlayerPrefs.MODE_MARKET : prefs.getMode();
        String category = prefs.getCategoryKey() == null ? "any" : prefs.getCategoryKey();
        String marketSort = prefs.getMarketSortingKey() == null ? "" : prefs.getMarketSortingKey();
        String bidsSort = prefs.getBidsSortingKey() == null ? "" : prefs.getBidsSortingKey();
        enqueueWork(conn -> {
            try (PreparedStatement statement = conn.prepareStatement(
                    "INSERT INTO auction_prefs (uuid, sound_enabled, mode, category_key, market_sorting_key, bids_sorting_key) " +
                            "VALUES (?, ?, ?, ?, ?, ?) " +
                            "ON DUPLICATE KEY UPDATE sound_enabled = VALUES(sound_enabled), mode = VALUES(mode), " +
                            "category_key = VALUES(category_key), market_sorting_key = VALUES(market_sorting_key), bids_sorting_key = VALUES(bids_sorting_key)")) {
                statement.setString(1, uuidStr);
                statement.setBoolean(2, sound);
                statement.setString(3, mode);
                statement.setString(4, category);
                statement.setString(5, marketSort);
                statement.setString(6, bidsSort);
                statement.executeUpdate();
            }
        });
    }

    private void enqueueWork(@NotNull SqlWork work) {
        sqlQueue.offer(work);
    }

    protected void execute(String sql) {
        sqlQueue.offer(conn -> {
            try (PreparedStatement statement = conn.prepareStatement(sql)) {
                statement.execute();
            }
        });
    }

    protected void execute(String sql, Object... objects) {
        execute(String.format(sql, objects));
    }

    public void addSqlToQueue(String sql) {
        execute(sql);
    }

    public void addSqlToQueue(String sql, Object... objects) {
        execute(sql, objects);
    }

    protected void log(Action action) {
        execute(action.toSql("logs"));
    }

    @Override
    public void load() {
        writeLock(() -> {
            List<SellItem> items = parseSellItems();
            List<User> users = parseUsers();
            List<UnsoldItem> unsoldItems = parseUnsoldItems();
            List<BidItem> bidItems = parseBidItems();
            List<Bid> bids = parseBids();
            List<HistoryItem> history = parseHistoryItems();
            List<PlayerPrefs> prefs = parsePlayerPrefs();
            lastLogCheck = System.currentTimeMillis();

            if (!items.isEmpty() || !users.isEmpty() || !unsoldItems.isEmpty()) {
                load(items, users, unsoldItems);
            }
            if (!bidItems.isEmpty() || !bids.isEmpty() || !history.isEmpty() || !prefs.isEmpty()) {
                loadExtras(bidItems, bids, history, prefs);
            }
        });
    }

    private List<SellItem> parseSellItems() {
        List<SellItem> sellItems = new ArrayList<>();

        String query = "SELECT * FROM sell_items";
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {
            while (resultSet.next()) {
                sellItems.add(SellItem.fromResultSet(resultSet));
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        return sellItems;
    }

    private List<User> parseUsers() {
        List<User> userList = new ArrayList<>();
        String query = "SELECT * FROM users";
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {

            while (resultSet.next()) {
                userList.add(User.fromResultSet(resultSet));
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        return userList;
    }

    private List<UnsoldItem> parseUnsoldItems() {
        List<UnsoldItem> unsoldList = new ArrayList<>();
        String query = "SELECT * FROM unsold_items";
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {

            while (resultSet.next()) {
                unsoldList.add(UnsoldItem.fromResultSet(resultSet));
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        return unsoldList;
    }

    private List<BidItem> parseBidItems() {
        List<BidItem> bidItems = new ArrayList<>();
        String query = "SELECT * FROM bid_items";
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {
            while (resultSet.next()) {
                bidItems.add(BidItem.fromResultSet(resultSet));
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        return bidItems;
    }

    private List<Bid> parseBids() {
        List<Bid> bids = new ArrayList<>();
        String query = "SELECT * FROM bids ORDER BY timestamp ASC";
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {
            while (resultSet.next()) {
                bids.add(Bid.fromResultSet(resultSet));
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        return bids;
    }

    private List<HistoryItem> parseHistoryItems() {
        List<HistoryItem> history = new ArrayList<>();
        String query = "SELECT * FROM auction_history ORDER BY timestamp DESC LIMIT 5000";
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {
            while (resultSet.next()) {
                history.add(HistoryItem.fromResultSet(resultSet));
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        return history;
    }

    private List<PlayerPrefs> parsePlayerPrefs() {
        List<PlayerPrefs> prefs = new ArrayList<>();
        String query = "SELECT * FROM auction_prefs";
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {
            while (resultSet.next()) {
                prefs.add(PlayerPrefs.fromResultSet(resultSet));
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        return prefs;
    }

    private List<Action> parseLogs() {
        List<Action> actions = new ArrayList<>();
        String query = String.format("SELECT type, owner, uuid FROM `logs` WHERE time > %s AND server != '%s'", lastLogCheck, server);
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {
            while (resultSet.next()) {
                actions.add(Action.fromResultSet(resultSet));
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        lastLogCheck = System.currentTimeMillis();
        return actions;
    }

    private void applyLogs(List<Action> actions) {
        for (Action action : actions) {
            try {
                switch (action.getType()) {
                    case ADD_SELL_ITEM -> {
                        if (action.getItem() == null || hasSellItem(action.getItem())) {
                            break;
                        }
                        try (PreparedStatement preparedStatement = connection.prepareStatement(String.format("SELECT * FROM sell_items WHERE uuid = '%s'", action.getItem().getKey()));
                             ResultSet resultSet = preparedStatement.executeQuery()) {
                            if (!resultSet.next()) break;
                            SellItem sellItem = SellItem.fromResultSet(resultSet);
                            writeLock(() -> addSellItem0(sellItem));
                        }
                    }
                    case UPDATE_USER -> {
                        if (action.getOwner() == null) break;
                        try (PreparedStatement preparedStatement = connection.prepareStatement(String.format("SELECT * FROM users WHERE uuid = '%s'", action.getOwner()));
                             ResultSet resultSet = preparedStatement.executeQuery()) {
                            if (!resultSet.next()) break;
                            User user = User.fromResultSet(resultSet);
                            if (hasUser(user.uuid)) {
                                writeLock(() -> super.replaceUser(user));
                            } else {
                                writeLock(() -> super.addUser(user));
                            }
                            boostCheck(user.uuid);
                        }
                    }
                    case ADD_UNSOLD_ITEM -> {
                        if (action.getItem() == null || hasUnsoldItem(action.getItem())) break;
                        try (PreparedStatement preparedStatement = connection.prepareStatement(String.format("SELECT * FROM unsold_items WHERE uuid = '%s'", action.getItem().getKey()));
                             ResultSet resultSet = preparedStatement.executeQuery()) {
                            if (!resultSet.next()) break;
                            UnsoldItem unsoldItem = UnsoldItem.fromResultSet(resultSet);
                            writeLock(() -> addUnsoldItem0(unsoldItem));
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
            } catch (SQLException exception) {
                Main.getMessage().error("failed to apply log '%s'", exception, action);
            }
        }
    }

    @Override
    public void close() {
        super.close();
        sqlExecuteTask.cancel();
        if (logClearTask != null) {
            logClearTask.cancel();
        }
        updateTask.cancel();
        SqlWork pending;
        while ((pending = sqlQueue.poll()) != null) {
            try {
                pending.run(connection);
            } catch (SQLException exception) {
                Main.getMessage().error("Failed executing pending mysql write on close", exception);
            }
        }
        try {
            connection.close();
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
        }
        packetConnection.close();
        moneyGiver.close();
    }

    @Override
    public void save() {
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
        String query = String.format("SELECT uuid, count FROM `give_money` WHERE server = '%s'", Main.getServerId());
        try (PreparedStatement preparedStatement = connection.prepareStatement(query);
             ResultSet resultSet = preparedStatement.executeQuery()) {
            while (resultSet.next()) {
                actions.add(ActionGiveMoney.fromResultSet(resultSet, false));
            }
            try (PreparedStatement deleteStatement = connection.prepareStatement(String.format("DELETE FROM give_money WHERE server = '%s'", Main.getServerId()))) {
                deleteStatement.execute();
            }
        } catch (SQLException exception) {
            Main.getMessage().error(exception);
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
