package org.by1337.bauction.db.kernel;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.by1337.bauction.Main;
import org.by1337.bauction.api.event.*;
import org.by1337.bauction.api.util.UniqueName;
import org.by1337.bauction.db.event.*;
import org.by1337.bauction.event.Event;
import org.by1337.bauction.event.EventType;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.menu.ActiveMenuTracker;
import org.by1337.bauction.serialize.FileUtil;
import org.by1337.bauction.util.auction.Category;
import org.by1337.bauction.util.auction.Sorting;
import org.by1337.bauction.util.common.ItemHoverUtil;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.bauction.util.time.TimeCounter;
import org.by1337.blib.BLib;
import org.by1337.blib.chat.placeholder.MultiPlaceholder;
import org.by1337.blib.util.NameKey;
import org.by1337.blib.util.Pair;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.*;

public class FileDataBase extends DataBaseCore implements Listener {
    private static final SimpleDateFormat DATE_FORMAT = new SimpleDateFormat("dd.MM HH:mm");

    protected final long removeTime;
    protected final boolean removeExpiredItems;

    private final BukkitTask boostTask;

    protected Runnable sellItemRemChecker;
    protected BukkitTask sellItemRemCheckerTask;
    protected Runnable unsoldItemRemChecker;
    protected BukkitTask unsoldItemRemCheckerTask;
    protected Runnable bidItemRemChecker;
    protected BukkitTask bidItemRemCheckerTask;

    public FileDataBase(Map<NameKey, Category> categoryMap, Map<NameKey, Sorting> sortingMap) {
        super(categoryMap, sortingMap);
        removeExpiredItems = Main.getCfg().getConfig().getAsBoolean("remove-expired-items.enable", true);
        removeTime = NumberUtil.getTime(Main.getCfg().getConfig().getAsString("remove-expired-items.time", "7d"));

        Bukkit.getPluginManager().registerEvents(this, Main.getInstance());
        boostTask = new BukkitRunnable() {
            @Override
            public void run() {
                Bukkit.getOnlinePlayers().forEach(player -> boostCheck(player.getUniqueId()));
            }
        }.runTaskTimerAsynchronously(Main.getInstance(), 20 * 5, 20 * 5);

        expiredChecker();
        unsoldItemRemover();
        bidExpiredChecker();
    }

    protected void expiredChecker() {
        sellItemRemChecker = () -> {
            long time = System.currentTimeMillis();
            try {
                long sleep = 50L * 5;
                int removed = 0;
                while (getSellItemsSize() > 0) {
                    SellItem sellItem = getFirstSellItem();
                    if (sellItem.getRemovalDate() < time) {
                        expiredItem(sellItem);
                        removed++;
                        if (removed >= 30)
                            break;
                    } else {
                        sleep = Math.min((sellItem.getRemovalDate() - time) + 50, 50L * 100);
                        break;
                    }
                }
                if (sellItemRemCheckerTask == null || sellItemRemCheckerTask.isCancelled()) return;
                sellItemRemCheckerTask = Bukkit.getScheduler().runTaskLaterAsynchronously(Main.getInstance(), sellItemRemChecker, Math.max(1L, sleep / 50));
            } catch (Exception e) {
                Main.getMessage().error(e);
            }
        };
        sellItemRemCheckerTask = Bukkit.getScheduler().runTaskLaterAsynchronously(Main.getInstance(), sellItemRemChecker, 20L);
    }

    protected void bidExpiredChecker() {
        bidItemRemChecker = () -> {
            long time = System.currentTimeMillis();
            try {
                long sleep = 50L * 10;
                int removed = 0;
                while (getBidItemsSize() > 0) {
                    BidItem bidItem = getFirstBidItem();
                    if (bidItem == null) break;
                    if (bidItem.getExpiryTime() <= time) {
                        expiredBidItem(bidItem);
                        removed++;
                        if (removed >= 30)
                            break;
                    } else {
                        sleep = Math.min((bidItem.getExpiryTime() - time) + 50, 50L * 40);
                        break;
                    }
                }
                if (bidItemRemCheckerTask == null || bidItemRemCheckerTask.isCancelled()) return;
                bidItemRemCheckerTask = Bukkit.getScheduler().runTaskLaterAsynchronously(Main.getInstance(), bidItemRemChecker, Math.max(1L, sleep / 50));
            } catch (Exception e) {
                Main.getMessage().error(e);
            }
        };
        bidItemRemCheckerTask = Bukkit.getScheduler().runTaskLaterAsynchronously(Main.getInstance(), bidItemRemChecker, 20L);
    }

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
                            removeUnsoldItem(unsoldItem.getUniqueName());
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

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        boostCheck(uuid);

        Bukkit.getScheduler().runTaskLaterAsynchronously(Main.getInstance(), () -> {
            if (!player.isOnline()) return;

            List<UnsoldItem> unsoldList = new ArrayList<>();
            forEachUnsoldItemsByUser(unsoldList::add, uuid);
            for (UnsoldItem unsold : unsoldList) {
                ItemStack st = unsold.getItemStack();
                String msg = Lang.getMessageOrDefault(
                        "join_unsold_item",
                        "&#00D4FB▶ &#9AF5FB%item%&f &#9AF5FBx{amount} &fоказался слишком дорогой или никому не нужен. Заберите предмет с Аукциона!"
                ).replace("{amount}", String.valueOf(st.getAmount()));
                Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
                    if (player.isOnline()) {
                        ItemHoverUtil.sendHoverItemMessage(player, msg, st);
                    }
                });
            }

            List<HistoryItem> unread = getPlayerHistory(uuid, true);
            if (!unread.isEmpty()) {
                String header = Lang.getMessageOrDefault(
                        "join_history_header",
                        "&#00D5FC▶ &#FCFCFCПока вас не было, у вас купили предметы:"
                );
                String lineTpl = Lang.getMessageOrDefault(
                        "history_entry",
                        "&7[{datetime}] &#00CDF2{buyer} &#FCFCFCкупил у вас &#9AF6FC%item% x{amount} &#FCFCFCза &#FCC700{price}"
                );
                Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
                    if (!player.isOnline()) return;
                    Main.getMessage().sendMsg(player, header);
                    for (HistoryItem h : unread) {
                        String dt;
                        synchronized (DATE_FORMAT) {
                            dt = DATE_FORMAT.format(new Date(h.getTimestamp()));
                        }
                        String line = lineTpl
                                .replace("{datetime}", dt)
                                .replace("{buyer}", h.getBuyerName())
                                .replace("{amount}", String.valueOf(h.getAmount()))
                                .replace("{price}", NumberUtil.formatPrice(h.getTotalPrice()));
                        ItemHoverUtil.sendHoverItemMessage(player, line, h.getItemStack());
                    }
                });
                for (HistoryItem h : unread) {
                    markHistoryDisplayed(h.getId());
                }
            }
        }, 25L);
    }

    @Override
    protected void expiredItem(SellItem item) {
        if (!hasSellItem(item.getUniqueName())) {
            return;
        }
        removeSellItem(item.getUniqueName());
        ActiveMenuTracker.broadcastSellItemRemoved(item.getUniqueName());
        UnsoldItem unsoldItem = new UnsoldItem(item.getItem(), item.getSellerUuid(), item.getRemovalDate(), item.getRemovalDate() + removeTime, item.isCompressed());
        addUnsoldItem(unsoldItem);
        Player player = Bukkit.getPlayer(item.getSellerUuid());
        if (player != null) {
            User user = getUserOrCreate(player);
            Event event1 = new Event(player, EventType.EXPIRED_ITEM, new MultiPlaceholder(user, item, unsoldItem));
            Main.getEventManager().onEvent(event1);

            ItemStack st = item.getItemStack();
            String msg = Lang.getMessageOrDefault(
                    "join_unsold_item",
                    "&#00D4FB▶ &#9AF5FB%item%&f &#9AF5FBx{amount} &fоказался слишком дорогой или никому не нужен. Заберите предмет с Аукциона!"
            ).replace("{amount}", String.valueOf(item.getAmount()));
            Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
                if (player.isOnline()) {
                    ItemHoverUtil.sendHoverItemMessage(player, msg, st);
                }
            });
        }
    }

    @Override
    protected void expiredBidItem(BidItem bidItem) {
        Bid lastBid;
        BidItem removed;
        lock.writeLock().lock();
        try {
            if (!hasBidItem(bidItem.getUniqueName())) {
                return;
            }
            lastBid = getHighestBid(bidItem.getUniqueName());
            removed = removeBidItem(bidItem.getUniqueName());
        } finally {
            lock.writeLock().unlock();
        }
        if (removed == null) {
            return;
        }

        ActiveMenuTracker.broadcastBidItemRemoved(removed.getUniqueName());
        long now = System.currentTimeMillis();
        ItemStack st = removed.getItemStack();

        if (lastBid == null) {
            UnsoldItem unsold = new UnsoldItem(removed.getItem(), removed.getSellerUuid(), now, now + removeTime, removed.isCompressed());
            addUnsoldItem(unsold);
            Player seller = Bukkit.getPlayer(removed.getSellerUuid());
            if (seller != null) {
                String msg = Lang.getMessageOrDefault(
                        "join_unsold_item",
                        "&#00D4FB▶ &#9AF5FB%item%&f &#9AF5FBx{amount} &fоказался слишком дорогой или никому не нужен. Заберите предмет с Аукциона!"
                ).replace("{amount}", String.valueOf(removed.getAmount()));
                Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
                    if (seller.isOnline()) {
                        ItemHoverUtil.sendHoverItemMessage(seller, msg, st);
                    }
                });
            }
        } else {
            double finalPrice = lastBid.getPrice();
            OfflinePlayer sellerOffline = Bukkit.getOfflinePlayer(removed.getSellerUuid());
            if (!removed.getServer().equals(Main.getServerId()) && this instanceof MysqlDb mysqlDb) {
                mysqlDb.getMoneyGiver().give(finalPrice, removed.getSellerUuid(), removed.getServer());
            } else {
                Main.getEcon().depositPlayer(sellerOffline, finalPrice);
            }

            User sellerUser = getUserOrCreate(removed.getSellerName(), removed.getSellerUuid());
            User winnerUser = getUserOrCreate(lastBid.getBidderName(), lastBid.getBidderUuid());
            writeLock(() -> {
                sellerUser.dealCount++;
                sellerUser.dealSum += finalPrice;
                winnerUser.dealCount++;
                winnerUser.dealSum += finalPrice;
            });

            UnsoldItem winnerItem = new UnsoldItem(removed.getItem(), lastBid.getBidderUuid(), now, now + removeTime, removed.isCompressed());
            addUnsoldItem(winnerItem);

            boolean sellerOnline = sellerOffline.isOnline();
            recordSaleHistory(
                    removed.getSellerUuid(), removed.getSellerName(),
                    lastBid.getBidderUuid(), lastBid.getBidderName(),
                    removed.getItem(), removed.isCompressed(),
                    removed.getAmount(), finalPrice, sellerOnline
            );

            Player winner = Bukkit.getPlayer(lastBid.getBidderUuid());
            if (winner != null) {
                String winMsg = Lang.getMessageOrDefault(
                        "bid_won",
                        "&#00D4FB▶ &fВы выкупили лот игрока &6{seller} &fза &#FEC800{price}&f. Заберите его из меню просроченных предметов."
                ).replace("{seller}", removed.getSellerName()).replace("{price}", NumberUtil.formatPrice(finalPrice));
                Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
                    if (winner.isOnline()) {
                        Main.getMessage().sendMsg(winner, winMsg);
                        ActiveMenuTracker.playSoundIfEnabled(winner, Sound.ENTITY_WANDERING_TRADER_YES);
                    }
                });
            }
            if (sellerOnline && sellerOffline.getPlayer() != null) {
                Player seller = sellerOffline.getPlayer();
                String soldMsg = Lang.getMessageOrDefault(
                        "bid_sold",
                        "&#00D4FB▶ &fВаш лот был продан игроку &#00D4FB{buyer} &fза &#FEC800{price}"
                ).replace("{buyer}", lastBid.getBidderName()).replace("{price}", NumberUtil.formatPrice(finalPrice));
                Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
                    if (seller.isOnline()) {
                        Main.getMessage().sendMsg(seller, soldMsg);
                        ActiveMenuTracker.playSoundIfEnabled(seller, Sound.ENTITY_WANDERING_TRADER_YES);
                    }
                });
            }
        }
    }

    public void recordSaleHistory(
            @NotNull UUID sellerUuid,
            @NotNull String sellerName,
            @NotNull UUID buyerUuid,
            @NotNull String buyerName,
            @NotNull String serializedItem,
            boolean compressed,
            int amount,
            double totalPrice,
            boolean displayed
    ) {
        HistoryItem h = new HistoryItem(
                UUID.randomUUID().toString(),
                sellerUuid,
                sellerName,
                buyerUuid,
                buyerName,
                serializedItem,
                compressed,
                amount,
                totalPrice,
                System.currentTimeMillis(),
                displayed
        );
        addHistoryItem(h);
    }

    @Nullable
    public String validateAndAddBidItem(@NotNull User user, @NotNull BidItem bidItem) {
        try {
            update();
            if (bidItem.getItem().getBytes().length > Main.getCfg().getItemMaxSize()) {
                return Lang.getMessage("item-size-limit");
            } else if (bidItem.isCompressed()) {
                int size = BLib.getApi().getItemStackSerialize().decompress(bidItem.getItem()).getBytes().length;
                if (size > Main.getCfg().getMaximumUncompressedItemSize()) {
                    return Lang.getMessage("item-size-limit");
                }
            }
            int limit = Main.getCfg().getMaxSlots() + user.getExternalSlots();
            if (totalItemsCountByUser(user.getUuid()) >= limit) {
                return Lang.getMessage("auction_item_limit_reached");
            }
            addBidItem(bidItem);
            return null;
        } catch (Exception e) {
            Main.getMessage().error(e);
            return Lang.getMessage("error_occurred");
        }
    }

    @Nullable
    public String validateAndRemoveBidItem(@NotNull User user, @NotNull UniqueName key) {
        lock.writeLock().lock();
        try {
            BidItem bidItem = getBidItem(key);
            if (bidItem == null) {
                return Lang.getMessage("item_already_sold_or_removed");
            }
            if (!user.getUuid().equals(bidItem.getSellerUuid())) {
                return Lang.getMessage("not_item_owner");
            }
            if (getBidsCountForItem(key) > 0) {
                return Lang.getMessageOrDefault("cannot_remove_due_to_bids", "&#FF2222▶ &fДанный предмет больше нельзя снять с продажи.");
            }
            removeBidItem(key);
        } catch (Exception e) {
            Main.getMessage().error(e);
            return Lang.getMessage("error_occurred");
        } finally {
            lock.writeLock().unlock();
        }
        ActiveMenuTracker.broadcastBidItemRemoved(key);
        return null;
    }

    /**
     * Atomically validates balance, charges bidder, refunds previous highest bidder exact lastBid.price,
     * applies anti-snipe (<threshold -> +extend), inserts bid steps, and updates BidItem.
     */
    @NotNull
    public PlaceBidResult placeBid(@NotNull Player bidder, @NotNull UniqueName bidItemKey, @NotNull List<Double> stepPrices, double finalPrice) {
        Bid previousHighest;
        BidItem bidItem;
        double toPay;

        lock.writeLock().lock();
        try {
            bidItem = getBidItem(bidItemKey);
            if (bidItem == null) {
                return PlaceBidResult.fail(PlaceBidResult.Status.NOT_FOUND);
            }
            long now = System.currentTimeMillis();
            if (bidItem.getExpiryTime() <= now) {
                return PlaceBidResult.fail(PlaceBidResult.Status.EXPIRED);
            }
            if (bidItem.getSellerUuid().equals(bidder.getUniqueId())) {
                return PlaceBidResult.fail(PlaceBidResult.Status.IS_OWNER);
            }

            previousHighest = getHighestBid(bidItemKey);
            if (previousHighest != null && finalPrice <= previousHighest.getPrice()) {
                return PlaceBidResult.fail(PlaceBidResult.Status.PRICE_TOO_LOW);
            }
            if (previousHighest == null && finalPrice < bidItem.getStartPrice()) {
                return PlaceBidResult.fail(PlaceBidResult.Status.PRICE_TOO_LOW);
            }

            double alreadyPaidByMe = (previousHighest != null && previousHighest.getBidderUuid().equals(bidder.getUniqueId()))
                    ? previousHighest.getPrice()
                    : 0.0;
            toPay = finalPrice - alreadyPaidByMe;
            if (toPay <= 0) {
                return PlaceBidResult.fail(PlaceBidResult.Status.PRICE_TOO_LOW);
            }

            double balance = Main.getEcon().getBalance(bidder);
            if (balance < toPay) {
                return PlaceBidResult.fail(PlaceBidResult.Status.NOT_ENOUGH_MONEY);
            }

            Main.getEcon().withdrawPlayer(bidder, toPay);

            // Refund previous highest bidder EXACTLY their bid amount (fixes LiteAuction money dupe bug!)
            if (previousHighest != null && !previousHighest.getBidderUuid().equals(bidder.getUniqueId())) {
                OfflinePlayer prevPlayer = Bukkit.getOfflinePlayer(previousHighest.getBidderUuid());
                Main.getEcon().depositPlayer(prevPlayer, previousHighest.getPrice());
            }

            long oldExpiry = bidItem.getExpiryTime();
            if (oldExpiry - now < Main.getCfg().getBidsAntiSnipeThresholdMs()) {
                bidItem.setExpiryTime(now + Main.getCfg().getBidsAntiSnipeExtendMs());
            }
            bidItem.setCurrentPrice(finalPrice);
            updateBidItem(bidItem, oldExpiry);

            long ts = System.currentTimeMillis();
            for (Double stepPrice : stepPrices) {
                addBid(new Bid(bidItemKey.getKey(), bidder.getUniqueId(), bidder.getName(), stepPrice, ts++));
            }
        } catch (Throwable t) {
            Main.getMessage().error("Failed to place bid on " + bidItemKey.getKey(), t);
            return PlaceBidResult.fail(PlaceBidResult.Status.ERROR);
        } finally {
            lock.writeLock().unlock();
        }

        ActiveMenuTracker.broadcastBidItemRefreshed(bidItemKey);
        return new PlaceBidResult(PlaceBidResult.Status.SUCCESS, bidItem, previousHighest, toPay);
    }

    public void validateAndAddItem(SellItemEvent event) {
        try {
            update();
            SellItem sellItem = event.getSellItem();
            if (!hasUser(event.getUser().getUuid())) {
                throw new IllegalStateException("user non-exist: " + event.getUser());
            }
            if (hasSellItem(sellItem.getUniqueName())) {
                throw new IllegalStateException("sell item already exist: " + event.getSellItem());
            }
            User user = getUser(event.getUser().getUuid());

            SellItemProcess sellItemProcess = new SellItemProcess(!Bukkit.isPrimaryThread(), user, sellItem);
            Bukkit.getPluginManager().callEvent(sellItemProcess);
            if (sellItemProcess.isCancelled()) {
                event.setValid(false);
                event.setReason(sellItemProcess.getReason());
                return;
            }

            if (sellItem.getItem().getBytes().length > Main.getCfg().getItemMaxSize()) {
                event.setValid(false);
                event.setReason(Lang.getMessage("item-size-limit"));
                return;
            } else if (sellItem.isCompressed()) {
                int size = BLib.getApi().getItemStackSerialize().decompress(sellItem.getItem()).getBytes().length;
                if (size > Main.getCfg().getMaximumUncompressedItemSize()) {
                    event.setValid(false);
                    event.setReason(Lang.getMessage("item-size-limit"));
                    return;
                }
            }

            if (Main.getCfg().getMaxSlots() <= (totalItemsCountByUser(user.uuid) - user.getExternalSlots())) {
                event.setValid(false);
                event.setReason(Lang.getMessage("auction_item_limit_reached"));
                return;
            }
            addSellItem(sellItem);
            event.setValid(true);
            Bukkit.getPluginManager().callEvent(new EventSellItem(!Bukkit.isPrimaryThread(), user, sellItem));
        } catch (Exception e) {
            Main.getMessage().error(e);
            event.setValid(false);
            event.setReason(Lang.getMessage("error_occurred"));
        }
    }

    public void validateAndRemoveItem(TakeItemEvent event) {
        update();
        if (!hasUser(event.getUser().getUuid())) {
            throw new IllegalStateException("user non-exist: " + event.getUser());
        }
        if (!hasSellItem(event.getSellItem().getUniqueName())) {
            event.setValid(false);
            event.setReason(Lang.getMessage("item_already_sold_or_removed"));
            return;
        }
        User user = getUser(event.getUser().getUuid());
        SellItem sellItem = getSellItem(event.getSellItem().getUniqueName());

        if (!user.getUuid().equals(sellItem.getSellerUuid())) {
            event.setValid(false);
            event.setReason(Lang.getMessage("not_item_owner"));
            return;
        }

        TakeItemProcess event1 = new TakeItemProcess(!Bukkit.isPrimaryThread(), user, sellItem);
        Bukkit.getPluginManager().callEvent(event1);

        if (event1.isCancelled()) {
            event.setValid(false);
            event.setReason(event1.getReason());
            return;
        }
        try {
            removeSellItem(sellItem.getUniqueName());
            ActiveMenuTracker.broadcastSellItemRemoved(sellItem.getUniqueName());
            Bukkit.getPluginManager().callEvent(new EventTakeItem(!Bukkit.isPrimaryThread(), user, sellItem));
        } catch (Exception e) {
            Main.getMessage().error(e);
            event.setValid(false);
            event.setReason(Lang.getMessage("error_occurred"));
            return;
        }
        event.setValid(true);
    }

    public void validateAndRemoveItem(TakeUnsoldItemEvent event) {
        update();
        try {
            if (!hasUser(event.getUser().getUuid())) {
                throw new IllegalStateException("user non-exist");
            }
            if (!hasUnsoldItem(event.getUnsoldItem().getUniqueName())) {
                event.setValid(false);
                event.setReason(Lang.getMessage("item_not_found"));
                return;
            }
            User user = getUser(event.getUser().getUuid());
            UnsoldItem unsoldItem = getUnsoldItem(event.getUnsoldItem().getUniqueName());

            TakeUnsoldItemProcess event1 = new TakeUnsoldItemProcess(!Bukkit.isPrimaryThread(), user, unsoldItem);
            Bukkit.getPluginManager().callEvent(event1);

            if (event1.isCancelled()) {
                event.setValid(false);
                event.setReason(event1.getReason());
                return;
            }

            if (!user.getUuid().equals(unsoldItem.getSellerUuid())) {
                event.setValid(false);
                event.setReason(Lang.getMessage("not_item_owner"));
                return;
            } else if (!hasUnsoldItem(unsoldItem.getUniqueName())) {
                event.setValid(false);
                event.setReason(Lang.getMessage("item_not_found"));
                return;
            }

            removeUnsoldItem(unsoldItem.getUniqueName());
            event.setValid(true);
            Bukkit.getPluginManager().callEvent(new EventTakeUnsoldItem(!Bukkit.isPrimaryThread(), user, unsoldItem));
        } catch (Exception e) {
            Main.getMessage().error(e);
            event.setValid(false);
            event.setReason(Lang.getMessage("error_occurred"));
        }
    }

    public void validateAndRemoveItem(BuyItemEvent event) {
        update();
        if (!hasUser(event.getUser().getUuid())) {
            event.setValid(false);
            event.setReason(Lang.getMessage("error_occurred"));
            return;
        }
        User user = getUser(event.getUser().getUuid());
        SellItem sellItem = getSellItem(event.getSellItem().getUniqueName());

        if (sellItem == null) {
            event.setValid(false);
            event.setReason(Lang.getMessage("item_no_longer_exists"));
            return;
        }

        if (user.getUuid().equals(sellItem.getSellerUuid())) {
            event.setValid(false);
            event.setReason(Lang.getMessage("item_owner"));
            return;
        }
        BuyItemProcess event1 = new BuyItemProcess(!Bukkit.isPrimaryThread(), user, sellItem);
        Bukkit.getPluginManager().callEvent(event1);

        if (event1.isCancelled()) {
            event.setValid(false);
            event.setReason(event1.getReason());
            return;
        }
        try {
            removeSellItem(sellItem.getUniqueName());
            ActiveMenuTracker.broadcastSellItemRemoved(sellItem.getUniqueName());
            if (hasUser(sellItem.getSellerUuid())) {
                User owner = getUser(sellItem.getSellerUuid());
                owner.dealSum += sellItem.getPrice();
                owner.dealCount++;
            }
            user.dealCount++;
            user.dealSum += sellItem.getPrice();
            Bukkit.getPluginManager().callEvent(new EventBuyItem(!Bukkit.isPrimaryThread(), user, sellItem));
        } catch (Exception e) {
            Main.getMessage().error(e);
            event.setValid(false);
            event.setReason(Lang.getMessage("error_occurred"));
            return;
        }
        event.setValid(true);
    }

    public void validateAndRemoveItem(BuyItemCountEvent event) {
        try {
            update();
            if (!hasUser(event.getUser().getUuid())) {
                throw new IllegalStateException("user non-exist: " + event.getUser());
            }
            User buyer = getUser(event.getUser().getUuid());
            SellItem sellItem = getSellItem(event.getSellItem().getUniqueName());

            if (sellItem == null) {
                event.setValid(false);
                event.setReason(Lang.getMessage("item_already_sold_or_removed"));
                return;
            }

            if (buyer.getUuid().equals(sellItem.getSellerUuid())) {
                event.setValid(false);
                event.setReason(Lang.getMessage("item_owner"));
                return;
            }

            if (!hasSellItem(sellItem.getUniqueName())) {
                event.setValid(false);
                event.setReason(Lang.getMessage("item_already_sold_or_removed"));
                return;
            }
            SellItem updated = getSellItem(sellItem.getUniqueName());

            if (updated.getAmount() < event.getCount()) {
                event.setValid(false);
                event.setReason(Lang.getMessage("quantity_limit_exceeded"));
                return;
            }
            BuyItemCountProcess event1 = new BuyItemCountProcess(!Bukkit.isPrimaryThread(), buyer, sellItem, event.getCount());
            Bukkit.getPluginManager().callEvent(event1);
            if (event1.isCancelled()) {
                event.setValid(false);
                event.setReason(event1.getReason());
                return;
            }

            removeSellItem(sellItem.getUniqueName());
            buyer.dealCount++;
            buyer.dealSum += updated.priceForOne * event.getCount();
            User owner = getUser(updated.sellerUuid);
            if (owner != null) {
                owner.dealCount++;
                owner.dealSum += updated.priceForOne * event.getCount();
            }
            int newCount = updated.getAmount() - event.getCount();
            ItemStack itemStack = updated.getItemStack();
            itemStack.setAmount(newCount);

            if (newCount != 0) {
                Pair<String, Boolean> item = SellItem.serializeItemStack(itemStack);
                SellItem newItem = SellItem.builder()
                        .item(item.getLeft())
                        .sellerName(updated.sellerName)
                        .sellerUuid(updated.sellerUuid)
                        .price(updated.priceForOne * newCount)
                        .saleByThePiece(updated.saleByThePiece)
                        .tags(updated.tags)
                        .timeListedForSale(updated.timeListedForSale)
                        .removalDate(updated.removalDate)
                        .uniqueName(Main.getUniqueNameGenerator().getNextCombination())
                        .material(updated.material)
                        .amount(newCount)
                        .priceForOne(updated.priceForOne)
                        .sellFor(updated.sellFor)
                        .itemStack(itemStack)
                        .server(updated.server)
                        .compressed(item.getRight())
                        .build();

                addSellItem(newItem);
            } else {
                ActiveMenuTracker.broadcastSellItemRemoved(sellItem.getUniqueName());
            }
            Bukkit.getPluginManager().callEvent(new EventBuyItemCount(!Bukkit.isPrimaryThread(), buyer, sellItem, event.getCount()));
        } catch (Exception e) {
            Main.getMessage().error(e);
            event.setValid(false);
            event.setReason(Lang.getMessage("error_occurred"));
            return;
        }
        event.setValid(true);
    }

    public void load() throws IOException {
        File home = new File(Main.getInstance().getDataFolder() + "/data");
        if (!home.exists()) {
            home.mkdir();
        }
        List<SellItem> items;
        List<User> users;
        List<UnsoldItem> unsoldItems;

        File fItems = new File(home + "/items.bauc");
        File fUsers = new File(home + "/users.bauc");
        File fUnsoldItems = new File(home + "/unsoldItems.bauc");

        items = fItems.exists() ? FileUtil.read(fItems, SellItem::fromBytes) : new ArrayList<>();
        users = fUsers.exists() ? FileUtil.read(fUsers, User::fromBytes) : new ArrayList<>();
        unsoldItems = fUnsoldItems.exists() ? FileUtil.read(fUnsoldItems, UnsoldItem::fromBytes) : new ArrayList<>();

        if (!items.isEmpty() || !users.isEmpty() || !unsoldItems.isEmpty()) {
            load(items, users, unsoldItems);
        }

        File fBidsItems = new File(home + "/bidItems.bauc");
        File fBids = new File(home + "/bids.bauc");
        File fHistory = new File(home + "/history.bauc");
        File fPrefs = new File(home + "/prefs.bauc");

        List<BidItem> bidItems = fBidsItems.exists() ? FileUtil.read(fBidsItems, BidItem::fromBytes) : new ArrayList<>();
        List<Bid> bids = fBids.exists() ? FileUtil.read(fBids, Bid::fromBytes) : new ArrayList<>();
        List<HistoryItem> history = fHistory.exists() ? FileUtil.read(fHistory, HistoryItem::fromBytes) : new ArrayList<>();
        List<PlayerPrefs> prefs = fPrefs.exists() ? FileUtil.read(fPrefs, PlayerPrefs::fromBytes) : new ArrayList<>();

        if (!bidItems.isEmpty() || !bids.isEmpty() || !history.isEmpty() || !prefs.isEmpty()) {
            loadExtras(bidItems, bids, history, prefs);
        }
    }

    public void save() throws IOException {
        TimeCounter timeCounter = new TimeCounter();
        File home = new File(Main.getInstance().getDataFolder() + "/data");
        if (!home.exists()) {
            home.mkdir();
        }
        writeFile(new File(home + "/items.bauc"), getAllSellItems());
        writeFile(new File(home + "/users.bauc"), getAllUsers());
        writeFile(new File(home + "/unsoldItems.bauc"), getAllUnsoldItems());
        writeFile(new File(home + "/bidItems.bauc"), getAllBidItems());
        writeFile(new File(home + "/bids.bauc"), getAllBids());
        writeFile(new File(home + "/history.bauc"), getAllHistoryItems());
        writeFile(new File(home + "/prefs.bauc"), getAllPlayerPrefs());

        Main.getMessage().logger(
                "saved %s items, %s bids, %s users and %s unsold items in %s ms",
                getSellItemsSize(),
                getBidItemsSize(),
                getAllUsers().size(),
                getUnsoldItemsSize(),
                timeCounter.getTime()
        );
    }

    private <T extends org.by1337.bauction.api.serialize.SerializableToByteArray> void writeFile(File file, Collection<T> col) throws IOException {
        if (file.exists()) {
            file.delete();
        }
        file.createNewFile();
        if (!col.isEmpty()) {
            FileUtil.write(file, col);
        }
    }

    @Override
    public void close() {
        boostTask.cancel();
        if (sellItemRemCheckerTask != null) sellItemRemCheckerTask.cancel();
        if (unsoldItemRemCheckerTask != null) unsoldItemRemCheckerTask.cancel();
        if (bidItemRemCheckerTask != null) bidItemRemCheckerTask.cancel();
        HandlerList.unregisterAll(this);
    }

    protected void update() {
    }
}
