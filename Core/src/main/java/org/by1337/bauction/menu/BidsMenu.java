package org.by1337.bauction.menu;

import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.kernel.BidItem;
import org.by1337.bauction.db.kernel.PlayerPrefs;
import org.by1337.bauction.db.kernel.User;
import org.by1337.bauction.hook.lootpool.LootPoolCategoryBridge;
import org.by1337.bauction.util.auction.Category;
import org.by1337.bauction.util.auction.TagUtil;
import org.by1337.bauction.util.common.ItemUtil;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.CommandException;
import org.by1337.blib.util.CyclicList;
import org.by1337.bmenu.menu.*;
import org.by1337.bmenu.menu.click.ClickType;
import org.jetbrains.annotations.Nullable;

import java.util.*;

public class BidsMenu extends Menu {
    public enum BidsSort {
        CHEAPEST("cheapest", "Сначала дешевые", Comparator.comparingDouble(BidItem::getCurrentPrice)),
        EXPENSIVE("expensive", "Сначала дорогие", (a, b) -> Double.compare(b.getCurrentPrice(), a.getCurrentPrice())),
        NEWEST("newest", "Сначала новые", (a, b) -> Long.compare(b.getCreateTime(), a.getCreateTime())),
        OLDEST("oldest", "Сначала старые", Comparator.comparingLong(BidItem::getCreateTime));

        private final String key;
        private final String displayName;
        private final Comparator<BidItem> comparator;

        BidsSort(String key, String displayName, Comparator<BidItem> comparator) {
            this.key = key;
            this.displayName = displayName;
            this.comparator = comparator;
        }

        public String getKey() {
            return key;
        }

        public String getDisplayName() {
            return displayName;
        }

        public Comparator<BidItem> getComparator() {
            return comparator;
        }
    }

    private static final Command<BidsMenu> BIDS_MENU_COMMAND;
    protected int currentPage = 0;
    protected int maxPage = 0;
    protected final CyclicList<BidsSort> sortings = new CyclicList<>();
    protected final CyclicList<Category> categories = new CyclicList<>();
    protected Category custom;
    protected UUID targetUuid;
    protected ArrayList<BidItem> bidItems = new ArrayList<>();
    protected User user;
    protected final Cache cache;

    public BidsMenu(MenuSetting setting, Player player, @Nullable Menu previousMenu, MenuLoader menuLoader) {
        super(setting, player, previousMenu, menuLoader);
        if (setting.getCache() instanceof Cache c) {
            this.cache = c;
        } else {
            this.cache = new Cache();
            setting.setCache(this.cache);
        }
        init();
    }

    private void init() {
        sortings.addAll(Arrays.asList(BidsSort.values()));
        categories.addAll(Main.getCfg().getCategoryMap().values());
        categories.addAll(LootPoolCategoryBridge.getDynamicCategories());
        user = Main.getStorage().getUserOrCreate(viewer);

        PlayerPrefs prefs = Main.getStorage().getOrCreatePlayerPrefs(viewer.getUniqueId());
        selectCategoryByKey(prefs.getCategoryKey());
        selectSortByKey(prefs.getBidsSortingKey());

        registerPlaceholder("{max_page}", () -> maxPage == 0 ? 1 : maxPage);
        registerPlaceholder("{current_page}", () -> currentPage + 1);
        registerPlaceholder("{categories}", this::getCategoriesNames);
        registerPlaceholder("{sorting}", this::getSortingNames);
        registerPlaceholders(user);
    }

    public void selectCategoryByKey(@Nullable String key) {
        if (key == null || key.isEmpty()) return;
        for (int i = 0; i < categories.size(); i++) {
            if (categories.get(i).nameKey().getName().equalsIgnoreCase(key)) {
                categories.current = i;
                return;
            }
        }
    }

    public void selectSortByKey(@Nullable String key) {
        if (key == null || key.isEmpty()) return;
        for (int i = 0; i < sortings.size(); i++) {
            if (sortings.get(i).getKey().equalsIgnoreCase(key)) {
                sortings.current = i;
                return;
            }
        }
    }

    public void copyContextFrom(HomeMenu homeMenu) {
        if (homeMenu.getCustom() != null) {
            this.custom = homeMenu.getCustom();
            this.categories.add(this.custom);
            Collections.sort(this.categories);
            this.categories.current = this.categories.indexOf(this.custom);
        } else if (homeMenu.getCategories().getCurrent() != null) {
            selectCategoryByKey(homeMenu.getCategories().getCurrent().nameKey().getName());
        }
    }

    @Override
    public void onClose(InventoryCloseEvent e) {
        super.onClose(e);
        if (Main.getStorage() != null) {
            PlayerPrefs prefs = Main.getStorage().getOrCreatePlayerPrefs(viewer.getUniqueId());
            prefs.setMode(PlayerPrefs.MODE_BIDS);
            Category curCat = categories.getCurrent();
            if (curCat != null && curCat != custom) {
                prefs.setCategoryKey(curCat.nameKey().getName());
            }
            BidsSort curSort = sortings.getCurrent();
            if (curSort != null) {
                prefs.setBidsSortingKey(curSort.getKey());
            }
            Main.getStorage().savePlayerPrefs(prefs);
        }
    }

    @Override
    protected void generate() {
        refreshBidItems();
        Iterator<Integer> slotsIterator = cache.getSlots().listIterator();
        customItems.clear();
        for (int x = currentPage * cache.getSlots().size(); x < bidItems.size(); x++) {
            BidItem item = bidItems.get(x);
            if (!slotsIterator.hasNext()) {
                break;
            }
            int slot = slotsIterator.next();
            MenuItemBuilder builder = item.getSellerUuid().equals(user.getUuid())
                    ? cache.getSellerItem()
                    : cache.getBuyerItem();
            MenuItem menuItem = builder.build(this, item.getItemStack(), item);

            if (ItemUtil.isShulker(item.getMaterial()) && cache.getIfShulker() != null) {
                var toAdd = cache.getIfShulker();
                menuItem.getItemStack().editMeta(m -> {
                    var lore = new ArrayList<>(Objects.requireNonNullElse(m.lore(), Collections.emptyList()));
                    lore.addAll(toAdd.getLore().stream().map(s ->
                            Main.getMessage().componentBuilder(item.replace(s)).decoration(TextDecoration.ITALIC, false)).toList());
                    m.lore(lore);
                });
                if (!toAdd.getClicks().isEmpty()) {
                    menuItem.setClicks(new HashMap<>(menuItem.getClicks()));
                    for (ClickType ct : toAdd.getClicks().keySet()) {
                        menuItem.getClicks().put(ct, toAdd.getClicks().get(ct));
                    }
                }
            }
            if (viewer.hasPermission("bauc.admin") && !item.getSellerUuid().equals(user.getUuid()) && cache.getIfAdmin() != null) {
                var toAdd = cache.getIfAdmin();
                menuItem.getItemStack().editMeta(m -> {
                    var lore = new ArrayList<>(Objects.requireNonNullElse(m.lore(), Collections.emptyList()));
                    lore.addAll(toAdd.getLore().stream().map(s ->
                            Main.getMessage().componentBuilder(item.replace(s)).decoration(TextDecoration.ITALIC, false)).toList());
                    m.lore(lore);
                });
                if (!toAdd.getClicks().isEmpty()) {
                    menuItem.setClicks(new HashMap<>(menuItem.getClicks()));
                    for (ClickType ct : toAdd.getClicks().keySet()) {
                        menuItem.getClicks().put(ct, toAdd.getClicks().get(ct));
                    }
                }
            }

            menuItem.getItemStack().setAmount(item.getAmount());
            menuItem.setData(item);
            menuItem.setSlots(new int[]{slot});
            customItems.add(menuItem);
        }
    }

    private void refreshBidItems() {
        Category cat = categories.getCurrent();
        BidsSort sort = sortings.getCurrent();
        bidItems = new ArrayList<>();
        long now = System.currentTimeMillis();

        Main.getStorage().forEachBidItems(item -> {
            if (item.getExpiryTime() <= now) {
                return;
            }
            if (targetUuid != null && !targetUuid.equals(item.getSellerUuid())) {
                return;
            }
            if (cat == null || cat.matches(item.getItemStack(), item.getTags())) {
                bidItems.add(item);
            }
        });

        if (sort != null) {
            bidItems.sort(sort.getComparator());
        }

        maxPage = (int) Math.ceil((double) bidItems.size() / cache.getSlots().size());
        if (currentPage >= maxPage) {
            currentPage = Math.max(0, maxPage - 1);
        }
        if (bidItems.isEmpty()) {
            maxPage = 0;
        }
    }

    private String getCategoriesNames() {
        StringBuilder sb = new StringBuilder();
        Category c = categories.getCurrent();
        for (Category category : categories) {
            if (Objects.equals(c, category)) {
                sb.append(replace(category.selectedName())).append("\n");
            } else {
                sb.append(replace(category.unselectedName())).append("\n");
            }
        }
        return sb.toString();
    }

    private String getSortingNames() {
        StringBuilder sb = new StringBuilder();
        BidsSort cur = sortings.getCurrent();
        for (BidsSort s : sortings) {
            if (s == cur) {
                sb.append("&r&6✔ ").append(s.getDisplayName()).append("\n");
            } else {
                sb.append("<#9cf9ff>● <#d5dbdc>").append(s.getDisplayName()).append("\n");
            }
        }
        return sb.toString();
    }

    @Override
    protected boolean runCommand(String[] cmd) throws CommandException {
        if (BIDS_MENU_COMMAND.getSubcommands().containsKey(cmd[0])) {
            BIDS_MENU_COMMAND.process(this, cmd);
            return true;
        }
        return false;
    }

    public CyclicList<Category> getCategories() {
        return categories;
    }

    public Category getCustom() {
        return custom;
    }

    public void setCustom(Category custom) {
        this.custom = custom;
    }

    public void setTargetUuid(@Nullable UUID targetUuid) {
        this.targetUuid = targetUuid;
    }

    static {
        BIDS_MENU_COMMAND = new Command<>("root");
        BIDS_MENU_COMMAND.addSubCommand(new Command<BidsMenu>("[NEXT_PAGE]").executor((m, a) -> {
            if (m.currentPage < m.maxPage - 1) {
                m.currentPage++;
                ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.ENTITY_EGG_THROW);
                m.refresh();
            }
        }));
        BIDS_MENU_COMMAND.addSubCommand(new Command<BidsMenu>("[PREVIOUS_PAGE]").executor((m, a) -> {
            if (m.currentPage > 0) {
                m.currentPage--;
                ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.ENTITY_EGG_THROW);
                m.refresh();
            }
        }));
        BIDS_MENU_COMMAND.addSubCommand(new Command<BidsMenu>("[CATEGORIES_NEXT]").executor((m, a) -> {
            m.categories.getNext();
            m.currentPage = 0;
            ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.ENTITY_EXPERIENCE_ORB_PICKUP);
            m.refresh();
        }));
        BIDS_MENU_COMMAND.addSubCommand(new Command<BidsMenu>("[CATEGORIES_PREVIOUS]").executor((m, a) -> {
            m.categories.getPrevious();
            m.currentPage = 0;
            ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.ENTITY_EXPERIENCE_ORB_PICKUP);
            m.refresh();
        }));
        BIDS_MENU_COMMAND.addSubCommand(new Command<BidsMenu>("[SORTING_NEXT]").executor((m, a) -> {
            m.sortings.getNext();
            ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.ENTITY_EXPERIENCE_ORB_PICKUP);
            m.refresh();
        }));
        BIDS_MENU_COMMAND.addSubCommand(new Command<BidsMenu>("[SORTING_PREVIOUS]").executor((m, a) -> {
            m.sortings.getPrevious();
            ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.ENTITY_EXPERIENCE_ORB_PICKUP);
            m.refresh();
        }));
        BIDS_MENU_COMMAND.addSubCommand(new Command<BidsMenu>("[FIND_ANALOGS]").executor((m, a) -> {
            if (m.getLastClickedItem() == null || !(m.getLastClickedItem().getData() instanceof BidItem bidItem)) {
                return;
            }
            HashSet<String> partial = TagUtil.getPartialTags(bidItem.getItemStack());
            Category custom = Main.getCfg().getSorting().getAs("special.search", Category.class);
            custom.setSoft(false);
            custom.setTags(partial);
            custom.setSearchFilterGroups(List.of(partial));
            if (m.custom != null) {
                m.categories.remove(m.custom);
            }
            m.custom = custom;
            m.categories.add(custom);
            Collections.sort(m.categories);
            m.categories.current = m.categories.indexOf(custom);
            m.currentPage = 0;
            ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.BLOCK_NOTE_BLOCK_BELL);
            m.refresh();
        }));
    }

    protected class Cache {
        private List<Integer> slots;
        private MenuItemBuilder sellerItem;
        private MenuItemBuilder buyerItem;
        private MenuItemBuilder ifShulker;
        private MenuItemBuilder ifAdmin;

        public List<Integer> getSlots() {
            if (slots == null) {
                slots = MenuFactory.getSlots(setting.getContext().getList("items-slots", String.class));
            }
            return slots;
        }

        public MenuItemBuilder getSellerItem() {
            if (sellerItem == null) {
                sellerItem = setting.getContext().getAs("seller-item", MenuItemBuilder.class);
            }
            return sellerItem;
        }

        public MenuItemBuilder getBuyerItem() {
            if (buyerItem == null) {
                buyerItem = setting.getContext().getAs("buyer-item", MenuItemBuilder.class);
            }
            return buyerItem;
        }

        public MenuItemBuilder getIfShulker() {
            if (ifShulker == null && setting.getContext().getHandle().contains("if-shulker")) {
                ifShulker = setting.getContext().getAs("if-shulker", MenuItemBuilder.class);
            }
            return ifShulker;
        }

        public MenuItemBuilder getIfAdmin() {
            if (ifAdmin == null && setting.getContext().getHandle().contains("if-admin")) {
                ifAdmin = setting.getContext().getAs("if-admin", MenuItemBuilder.class);
            }
            return ifAdmin;
        }
    }
}
