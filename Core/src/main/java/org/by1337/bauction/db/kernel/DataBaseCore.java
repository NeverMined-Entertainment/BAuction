package org.by1337.bauction.db.kernel;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.api.util.UniqueName;
import org.by1337.bauction.db.SortingItems;
import org.by1337.bauction.util.auction.Category;
import org.by1337.bauction.util.auction.Sorting;
import org.by1337.bauction.util.auction.TagUtil;
import org.by1337.blib.chat.util.Message;
import org.by1337.blib.util.NameKey;
import org.by1337.blib.util.Pair;
import org.by1337.blib.util.SupplerPair;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.annotation.concurrent.ThreadSafe;
import java.util.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

@ThreadSafe
public abstract class DataBaseCore {

    private final Map<UUID, User> users = new HashMap<>(); // main
    private final TreeSet<SellItem> sortedSellItems; // main
    private final TreeSet<UnsoldItem> sortedUnsoldItems; // main
    private final TreeSet<BidItem> sortedBidItems; // bids

    private final Map<UniqueName, SellItem> sellItemsMap = new HashMap<>();
    private final Map<UniqueName, UnsoldItem> unsoldItemsMap = new HashMap<>();
    private final Map<UniqueName, BidItem> bidItemsMap = new HashMap<>();
    private final Map<UniqueName, List<Bid>> bidsByItem = new HashMap<>();
    private final Map<UUID, Pair<HashSet<SellItem>, HashSet<UnsoldItem>>> itemsByOwner = new HashMap<>();
    private final Map<UUID, HashSet<BidItem>> bidItemsByOwner = new HashMap<>();

    private final List<HistoryItem> historyItems = new ArrayList<>();
    private final Map<UUID, List<HistoryItem>> historyBySeller = new HashMap<>();
    private final Map<UUID, PlayerPrefs> playerPrefsMap = new HashMap<>();

    private final Map<NameKey, Map<NameKey, SortingItems>> sortedItems = new HashMap<>();

    protected final Map<NameKey, Category> categoryMap;
    protected final Map<NameKey, Sorting> sortingMap;

    protected final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    protected DataBaseCore(Map<NameKey, Category> categoryMap, Map<NameKey, Sorting> sortingMap) {
        this.categoryMap = categoryMap;
        this.sortingMap = sortingMap;

        sortedSellItems = new TreeSet<>((o, o1) -> {
            int res = Long.compare(o.removalDate, o1.removalDate);
            if (res == 0) {
                return Integer.compare(o.hashCode(), o1.hashCode());
            }
            return res;
        });
        sortedUnsoldItems = new TreeSet<>((o, o1) -> {
            int res = Long.compare(o.deleteVia, o1.deleteVia);
            if (res == 0) {
                return Integer.compare(o.hashCode(), o1.hashCode());
            }
            return res;
        });
        sortedBidItems = new TreeSet<>((o, o1) -> {
            int res = Long.compare(o.getExpiryTime(), o1.getExpiryTime());
            if (res == 0) {
                return o.getUniqueName().getKey().compareTo(o1.getUniqueName().getKey());
            }
            return res;
        });

        writeLock(() -> {
            for (Category category : categoryMap.values()) {
                Map<NameKey, SortingItems> map = new HashMap<>();
                for (Sorting sorting : sortingMap.values()) {
                    map.put(sorting.nameKey(), new SortingItems(sorting));
                }
                sortedItems.put(category.nameKey(), map);
            }
        });
    }

    protected void boostCheck(UUID uuid) {
        if (hasUser(uuid)) {
            writeLock(() -> {
                Main.getCfg().getBoostManager().userUpdate((User) getUser(uuid));
            });
        }
    }

    protected void addSellItem0(SellItem sellItem) {
        isWriteLock();
        if (hasSellItem(sellItem.uniqueName)) {
            throw new IllegalStateException("item already exist");
        }
        sellItemsMap.put(sellItem.uniqueName, sellItem);
        sortedSellItems.add(sellItem);

        Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, sellItem.sellerUuid, () -> new Pair<>(new HashSet<>(), new HashSet<>()));
        pair.getLeft().add(sellItem);
        itemsByOwner.put(sellItem.sellerUuid, pair);

        sortedItems.forEach((key, value) -> {
            Category category = categoryMap.get(key);
            if (category == null) throw new IllegalStateException("unknown category: " + key);
            if (category.matches(sellItem)) {
                value.values().forEach(sort -> sort.addItem(sellItem));
            }
        });
    }

    protected void removeSellItem0(SellItem sellItem) {
        isWriteLock();
        if (!hasSellItem(sellItem.uniqueName)) {
            throw new IllegalStateException("item " + sellItem.uniqueName + " non-exist");
        }
        sellItemsMap.remove(sellItem.uniqueName);
        sortedSellItems.remove(sellItem);
        Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, sellItem.sellerUuid, () -> new Pair<>(new HashSet<>(), new HashSet<>()));
        pair.getLeft().remove(sellItem);
        itemsByOwner.put(sellItem.sellerUuid, pair);
        removeIf(sellItem);
    }

    protected void addUnsoldItem0(UnsoldItem unsoldItem) {
        isWriteLock();
        if (hasUnsoldItem(unsoldItem.uniqueName)) {
            throw new IllegalStateException("item already exist");
        }
        unsoldItemsMap.put(unsoldItem.uniqueName, unsoldItem);
        sortedUnsoldItems.add(unsoldItem);

        Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, unsoldItem.sellerUuid, () -> new Pair<>(new HashSet<>(), new HashSet<>()));
        pair.getRight().add(unsoldItem);
        itemsByOwner.put(unsoldItem.sellerUuid, pair);
    }

    protected void removeUnsoldItem0(UnsoldItem unsoldItem) {
        isWriteLock();
        if (!hasUnsoldItem(unsoldItem.uniqueName)) {
            throw new IllegalStateException("unsold item " + unsoldItem.getUniqueName() + " non-exist");
        }
        unsoldItemsMap.remove(unsoldItem.uniqueName);
        sortedUnsoldItems.remove(unsoldItem);

        Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, unsoldItem.sellerUuid, () -> new Pair<>(new HashSet<>(), new HashSet<>()));
        pair.getRight().remove(unsoldItem);
        itemsByOwner.put(unsoldItem.sellerUuid, pair);
    }

    protected void addBidItem0(BidItem bidItem) {
        isWriteLock();
        if (bidItemsMap.containsKey(bidItem.getUniqueName())) {
            throw new IllegalStateException("bid item already exist");
        }
        bidItemsMap.put(bidItem.getUniqueName(), bidItem);
        sortedBidItems.add(bidItem);
        bidsByItem.computeIfAbsent(bidItem.getUniqueName(), k -> new ArrayList<>());
        bidItemsByOwner.computeIfAbsent(bidItem.getSellerUuid(), k -> new HashSet<>()).add(bidItem);
    }

    protected void removeBidItem0(BidItem bidItem) {
        isWriteLock();
        bidItemsMap.remove(bidItem.getUniqueName());
        sortedBidItems.remove(bidItem);
        bidsByItem.remove(bidItem.getUniqueName());
        HashSet<BidItem> set = bidItemsByOwner.get(bidItem.getSellerUuid());
        if (set != null) {
            set.remove(bidItem);
        }
    }

    protected void addBid0(Bid bid) {
        isWriteLock();
        UniqueName key = new org.by1337.bauction.util.id.CUniqueName(bid.getBidItemKey());
        bidsByItem.computeIfAbsent(key, k -> new ArrayList<>()).add(bid);
    }

    protected void addHistoryItem0(HistoryItem item) {
        isWriteLock();
        historyItems.add(item);
        historyBySeller.computeIfAbsent(item.getSellerUuid(), k -> new ArrayList<>()).add(item);
    }

    protected User addUser(User user) {
        isWriteLock();
        if (hasUser(user.uuid)) {
            throw new IllegalStateException("user already exist!");
        }
        users.put(user.uuid, user);
        return user;
    }

    protected void replaceUser(User user) {
        isWriteLock();
        if (!hasUser(user.uuid)) {
            throw new IllegalStateException("user non-exist!");
        }
        users.replace(user.uuid, user);
    }

    public void addSellItem(@NotNull SellItem sellItem) {
        writeLock(() -> {
            if (hasSellItem(sellItem.getUniqueName())) {
                throw new IllegalStateException("sell item already exist!");
            }
            addSellItem0(sellItem);
        });
    }

    public UnsoldItem removeUnsoldItem(UniqueName name) {
        return writeLock(() -> {
            UnsoldItem item1 = getUnsoldItem(name);
            if (item1 == null) throw new IllegalStateException("unsold " + name + " non-exist");
            removeUnsoldItem0(item1);
            return item1;
        });
    }

    public void addUnsoldItem(UnsoldItem unsoldItem) {
        writeLock(() -> {
            if (hasUnsoldItem(unsoldItem.getUniqueName())) {
                throw new IllegalStateException("unsold item " + unsoldItem.getUniqueName() + " already exist!");
            }
            addUnsoldItem0(unsoldItem);
        });
    }

    public SellItem removeSellItem(UniqueName name) {
        return writeLock(() -> {
            SellItem item1 = getSellItem(name);
            if (item1 == null) throw new IllegalStateException("sell item " + name + " non-exist");
            removeSellItem0(item1);
            return item1;
        });
    }

    public void addBidItem(@NotNull BidItem bidItem) {
        writeLock(() -> addBidItem0(bidItem));
    }

    public BidItem removeBidItem(@NotNull UniqueName name) {
        return writeLock(() -> {
            BidItem item = bidItemsMap.get(name);
            if (item == null) {
                return null;
            }
            removeBidItem0(item);
            return item;
        });
    }

    public void updateBidItem(@NotNull BidItem bidItem, long oldExpiryTime) {
        writeLock(() -> {
            // Re-insert into sortedBidItems when expiryTime changes (e.g. anti-snipe)
            if (oldExpiryTime != bidItem.getExpiryTime()) {
                long newExpiry = bidItem.getExpiryTime();
                bidItem.setExpiryTime(oldExpiryTime);
                sortedBidItems.remove(bidItem);
                bidItem.setExpiryTime(newExpiry);
                sortedBidItems.add(bidItem);
            }
        });
    }

    public void addBid(@NotNull Bid bid) {
        writeLock(() -> addBid0(bid));
    }

    public void addHistoryItem(@NotNull HistoryItem item) {
        writeLock(() -> addHistoryItem0(item));
    }

    public void markHistoryDisplayed(@NotNull String historyId) {
        writeLock(() -> {
            for (HistoryItem item : historyItems) {
                if (item.getId().equals(historyId)) {
                    item.setDisplayed(true);
                    break;
                }
            }
        });
    }

    @NotNull
    public List<HistoryItem> getPlayerHistory(@NotNull UUID sellerUuid, boolean onlyUndisplayed) {
        return readLock(() -> {
            List<HistoryItem> list = historyBySeller.get(sellerUuid);
            if (list == null || list.isEmpty()) {
                return Collections.emptyList();
            }
            List<HistoryItem> result = new ArrayList<>();
            for (HistoryItem h : list) {
                if (!onlyUndisplayed || !h.isDisplayed()) {
                    result.add(h);
                }
            }
            result.sort(Comparator.comparingLong(HistoryItem::getTimestamp).reversed());
            return result;
        });
    }

    @NotNull
    public PlayerPrefs getOrCreatePlayerPrefs(@NotNull UUID uuid) {
        PlayerPrefs existing = readLock(() -> playerPrefsMap.get(uuid));
        if (existing != null) {
            return existing;
        }
        return writeLock(() -> playerPrefsMap.computeIfAbsent(uuid, PlayerPrefs::new));
    }

    public void savePlayerPrefs(@NotNull PlayerPrefs prefs) {
        writeLock(() -> playerPrefsMap.put(prefs.getUuid(), prefs));
    }

    public boolean isSoundEnabled(@NotNull UUID uuid) {
        return readLock(() -> {
            PlayerPrefs prefs = playerPrefsMap.get(uuid);
            return prefs == null || prefs.isSoundEnabled();
        });
    }

    public boolean toggleSound(@NotNull UUID uuid) {
        PlayerPrefs prefs = getOrCreatePlayerPrefs(uuid);
        boolean next = !prefs.isSoundEnabled();
        prefs.setSoundEnabled(next);
        savePlayerPrefs(prefs);
        return next;
    }

    @Nullable
    public BidItem getBidItem(@NotNull UniqueName name) {
        return readLock(() -> bidItemsMap.get(name));
    }

    public boolean hasBidItem(@NotNull UniqueName name) {
        return readLock(() -> bidItemsMap.containsKey(name));
    }

    public int getBidItemsSize() {
        return readLock(sortedBidItems::size);
    }

    @Nullable
    public BidItem getFirstBidItem() {
        return readLock(() -> sortedBidItems.isEmpty() ? null : sortedBidItems.first());
    }

    @NotNull
    protected Collection<BidItem> getAllBidItems() {
        return readLock(() -> new ArrayList<>(sortedBidItems));
    }

    @NotNull
    protected List<Bid> getAllBids() {
        return readLock(() -> {
            List<Bid> out = new ArrayList<>();
            for (List<Bid> list : bidsByItem.values()) {
                out.addAll(list);
            }
            return out;
        });
    }

    @NotNull
    protected List<HistoryItem> getAllHistoryItems() {
        return readLock(() -> new ArrayList<>(historyItems));
    }

    @NotNull
    protected Collection<PlayerPrefs> getAllPlayerPrefs() {
        return readLock(() -> new ArrayList<>(playerPrefsMap.values()));
    }

    public void forEachBidItems(Consumer<? super BidItem> action) {
        readLock(() -> sortedBidItems.forEach(action));
    }

    public void forEachBidItemsByUser(Consumer<? super BidItem> action, @NotNull UUID uuid) {
        readLock(() -> {
            HashSet<BidItem> set = bidItemsByOwner.get(uuid);
            if (set != null) {
                set.forEach(action);
            }
        });
    }

    public int bidItemsCountByUser(@NotNull UUID uuid) {
        return readLock(() -> {
            HashSet<BidItem> set = bidItemsByOwner.get(uuid);
            return set == null ? 0 : set.size();
        });
    }

    public int totalItemsCountByUser(@NotNull UUID uuid) {
        return readLock(() -> sellItemsCountByUser(uuid) + bidItemsCountByUser(uuid));
    }

    @NotNull
    public List<Bid> getBidsForItem(@NotNull UniqueName key) {
        return readLock(() -> {
            List<Bid> list = bidsByItem.get(key);
            if (list == null || list.isEmpty()) {
                return Collections.emptyList();
            }
            List<Bid> copy = new ArrayList<>(list);
            copy.sort(Comparator.comparingDouble(Bid::getPrice).thenComparingLong(Bid::getTimestamp));
            return copy;
        });
    }

    public int getBidsCountForItem(@NotNull UniqueName key) {
        return readLock(() -> {
            List<Bid> list = bidsByItem.get(key);
            return list == null ? 0 : list.size();
        });
    }

    @Nullable
    public Bid getHighestBid(@NotNull UniqueName key) {
        return readLock(() -> {
            List<Bid> list = bidsByItem.get(key);
            if (list == null || list.isEmpty()) {
                return null;
            }
            Bid best = null;
            for (Bid b : list) {
                if (best == null || b.getPrice() > best.getPrice()
                        || (Double.compare(b.getPrice(), best.getPrice()) == 0 && b.getTimestamp() > best.getTimestamp())) {
                    best = b;
                }
            }
            return best;
        });
    }

    /**
     * Finds the cheapest unit price among active market listings matching the given item's partial tags.
     * Used by /ah sell auto. Returns fallbackPrice if no similar listing exists.
     */
    public double findCheapestUnitPrice(@NotNull ItemStack itemStack, double fallbackPrice) {
        Set<String> requiredTags = TagUtil.getPartialTags(itemStack);
        if (requiredTags.isEmpty()) {
            return fallbackPrice;
        }
        return readLock(() -> {
            double best = Double.MAX_VALUE;
            for (SellItem item : sortedSellItems) {
                if (item.getMaterial() != itemStack.getType()) {
                    continue;
                }
                if (item.getTags().containsAll(requiredTags)) {
                    if (item.getPriceForOne() > 0 && item.getPriceForOne() < best) {
                        best = item.getPriceForOne();
                    }
                }
            }
            return best == Double.MAX_VALUE ? fallbackPrice : best;
        });
    }

    private void removeIf(SellItem item) {
        isWriteLock();
        sortedItems.values().forEach(map -> map.values().forEach(sortingItems -> sortingItems.remove(item)));
    }

    @Nullable
    public User getUser(UUID uuid) {
        return readLock(() -> users.get(uuid));
    }

    @Nullable
    public User getUserByName(String nickName) {
        if (nickName == null) return null;
        return readLock(() -> {
            for (User u : users.values()) {
                if (u.nickName.equalsIgnoreCase(nickName)) {
                    return u;
                }
            }
            return null;
        });
    }

    @NotNull
    public Collection<? extends User> getAllUsers() {
        return readLock(users::values);
    }

    @NotNull
    protected Collection<? extends UnsoldItem> getAllUnsoldItems() {
        return readLock(() -> sortedUnsoldItems);
    }

    public int getUnsoldItemsSize() {
        return readLock(sortedUnsoldItems::size);
    }

    public void forEachUnsoldItems(Consumer<? super UnsoldItem> action) {
        readLock(() -> sortedUnsoldItems.forEach(action));
    }

    @Nullable
    public UnsoldItem getUnsoldItem(UniqueName name) {
        return readLock(() -> unsoldItemsMap.get(name));
    }

    public boolean hasUnsoldItem(UniqueName name) {
        return readLock(() -> unsoldItemsMap.containsKey(name));
    }

    public boolean hasSellItem(UniqueName name) {
        return readLock(() -> sellItemsMap.containsKey(name));
    }

    @Nullable
    public SellItem getSellItem(UniqueName name) {
        return readLock(() -> sellItemsMap.get(name));
    }

    public void forEachSellItemsBy(Consumer<? super SellItem> action, NameKey category, NameKey sorting) {
        readLock(() -> {
            Category cat = categoryMap.get(category);
            if (cat != null && cat.hasLiveLootPool()) {
                // Live evaluation for LootPool-backed categories so runtime /lootpool edits apply immediately
                Sorting sortObj = sortingMap.get(sorting);
                List<SellItem> matched = new ArrayList<>();
                for (SellItem item : sortedSellItems) {
                    if (cat.matches(item)) {
                        matched.add(item);
                    }
                }
                if (sortObj != null) {
                    matched.sort(sortObj.getComparator());
                }
                matched.forEach(action);
                return;
            }
            Map<NameKey, SortingItems> map = sortedItems.get(category);
            if (map == null) {
                throw new IllegalStateException("unknown category: " + category.getName());
            }
            SortingItems sortingItems = map.get(sorting);
            if (sortingItems == null) {
                throw new IllegalStateException("unknown sorting: " + sorting.getName());
            }
            sortingItems.getItems().forEach(action);
        });
    }

    public int getCountItemsByCategory(@NotNull NameKey category) {
        return readLock(() -> {
            Category cat = categoryMap.get(category);
            if (cat != null && cat.hasLiveLootPool()) {
                int count = 0;
                for (SellItem item : sortedSellItems) {
                    if (cat.matches(item)) {
                        count++;
                    }
                }
                return count;
            }
            Map<NameKey, SortingItems> map = sortedItems.get(category);
            if (map == null) {
                return 0;
            }
            for (SortingItems value : map.values()) {
                return value.size();
            }
            return 0;
        });
    }

    public boolean hasUser(UUID uuid) {
        return readLock(() -> users.containsKey(uuid));
    }

    public int getSellItemsSize() {
        return readLock(sortedSellItems::size);
    }

    @NotNull
    protected Collection<? extends SellItem> getAllSellItems() {
        return readLock(() -> new ArrayList<>(sortedSellItems));
    }

    public void forEachSellItems(Consumer<? super SellItem> action) {
        readLock(() -> sortedSellItems.forEach(action));
    }

    public void forEachSellItemsByUser(Consumer<? super SellItem> action, @NotNull UUID uuid) {
        readLock(() -> {
            Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, uuid, () -> new SupplerPair<>(HashSet::new, HashSet::new));
            pair.getKey().forEach(action);
        });
    }

    public void forEachUnsoldItemsByUser(Consumer<? super UnsoldItem> action, @NotNull UUID uuid) {
        readLock(() -> {
            Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, uuid, () -> new SupplerPair<>(HashSet::new, HashSet::new));
            pair.getRight().forEach(action);
        });
    }

    public int sellItemsCountByUser(@NotNull UUID uuid) {
        return readLock(() -> {
            Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, uuid, () -> new SupplerPair<>(HashSet::new, HashSet::new));
            return pair.getKey().size();
        });
    }

    public int unsoldItemsCountByUser(@NotNull UUID uuid) {
        return readLock(() -> {
            Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, uuid, () -> new SupplerPair<>(HashSet::new, HashSet::new));
            return pair.getRight().size();
        });
    }

    @NotNull
    public User getUserOrCreate(String nickName, UUID uuid) {
        if (hasUser(uuid)) {
            return getUser(uuid);
        } else {
            return writeLock(() -> addUser(new User(nickName, uuid)));
        }
    }

    public SellItem getFirstSellItem() {
        return readLock(sortedSellItems::first);
    }

    public UnsoldItem getFirstUnsoldItem() {
        return readLock(sortedUnsoldItems::first);
    }

    @NotNull
    public User getUserOrCreate(Player player) {
        return getUserOrCreate(player.getName(), player.getUniqueId());
    }

    protected abstract void expiredItem(SellItem sellItem);

    protected abstract void expiredBidItem(BidItem bidItem);

    protected void load(List<SellItem> items, List<User> users, List<UnsoldItem> unsoldItems) {
        writeLock(() -> {
            Message message = Main.getMessage();
            users.removeIf(user -> {
                if (user == null || !user.isValid()) {
                    message.error("cannot be load user %s", String.valueOf(user));
                    return true;
                }
                return false;
            });
            items.removeIf(item -> {
                if (item == null || !item.isValid()) {
                    message.error("cannot be load item %s", String.valueOf(item));
                    return true;
                }
                return false;
            });
            unsoldItems.removeIf(item -> {
                if (item == null || !item.isValid()) {
                    message.error("cannot be load item %s", String.valueOf(item));
                    return true;
                }
                return false;
            });
            users.forEach(user -> this.users.put(user.uuid, user));

            items.forEach(sellItem -> {
                sellItemsMap.put(sellItem.uniqueName, sellItem);
                sortedSellItems.add(sellItem);
                Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, sellItem.sellerUuid, () -> new Pair<>(new HashSet<>(), new HashSet<>()));
                pair.getLeft().add(sellItem);
                itemsByOwner.put(sellItem.sellerUuid, pair);
                sortedItems.forEach((key, value) -> {
                    Category category = categoryMap.get(key);
                    if (category == null) throw new IllegalStateException("unknown category: " + key);
                    if (category.matches(sellItem)) {
                        value.values().forEach(sort -> sort.addItem(sellItem));
                    }
                });
            });
            unsoldItems.forEach(unsoldItem -> {
                unsoldItemsMap.put(unsoldItem.uniqueName, unsoldItem);
                sortedUnsoldItems.add(unsoldItem);

                Pair<HashSet<SellItem>, HashSet<UnsoldItem>> pair = getValue(itemsByOwner, unsoldItem.sellerUuid, () -> new Pair<>(new HashSet<>(), new HashSet<>()));
                pair.getRight().add(unsoldItem);
                itemsByOwner.put(unsoldItem.sellerUuid, pair);
            });
        });
    }

    protected void loadExtras(List<BidItem> bidItems, List<Bid> bids, List<HistoryItem> history, List<PlayerPrefs> prefs) {
        writeLock(() -> {
            for (BidItem b : bidItems) {
                if (b != null && b.isValid()) {
                    addBidItem0(b);
                }
            }
            for (Bid b : bids) {
                if (b != null) {
                    addBid0(b);
                }
            }
            for (HistoryItem h : history) {
                if (h != null) {
                    addHistoryItem0(h);
                }
            }
            for (PlayerPrefs p : prefs) {
                if (p != null) {
                    playerPrefsMap.put(p.getUuid(), p);
                }
            }
        });
    }

    public abstract void close();

    protected <K, V> V getValue(Map<K, V> map, @NotNull K key, Supplier<V> supplier) {
        V val = map.get(key);
        if (val == null) {
            return supplier.get();
        }
        return val;
    }

    protected void isWriteLock() {
        if (!lock.isWriteLockedByCurrentThread()) {
            throw new IllegalStateException("Current thread does not hold the write lock");
        }
    }

    protected <T> T writeLock(Supplier<T> task) {
        lock.writeLock().lock();
        try {
            return task.get();
        } finally {
            lock.writeLock().unlock();
        }
    }

    protected void writeLock(Runnable task) {
        lock.writeLock().lock();
        try {
            task.run();
        } finally {
            lock.writeLock().unlock();
        }
    }

    protected <T> T readLock(Supplier<T> task) {
        lock.readLock().lock();
        try {
            return task.get();
        } finally {
            lock.readLock().unlock();
        }
    }

    protected void readLock(Runnable task) {
        lock.readLock().lock();
        try {
            task.run();
        } finally {
            lock.readLock().unlock();
        }
    }

    public void clear() {
        writeLock(() -> {
            users.clear();
            itemsByOwner.clear();
            bidItemsByOwner.clear();
            sortedSellItems.clear();
            sortedUnsoldItems.clear();
            sortedBidItems.clear();
            sellItemsMap.clear();
            unsoldItemsMap.clear();
            bidItemsMap.clear();
            bidsByItem.clear();
            historyItems.clear();
            historyBySeller.clear();
            playerPrefsMap.clear();
            sortedItems.values().forEach(map -> map.values().forEach(SortingItems::clear));
        });
    }
}
