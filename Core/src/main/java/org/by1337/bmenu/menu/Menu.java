package org.by1337.bmenu.menu;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.action.BuyItemCountProcess;
import org.by1337.bauction.action.BuyItemProcess;
import org.by1337.bauction.action.TakeItemProcess;
import org.by1337.bauction.action.TakeUnsoldItemProcess;
import org.by1337.bauction.db.kernel.BidItem;
import org.by1337.bauction.db.kernel.PlayerPrefs;
import org.by1337.bauction.db.kernel.SellItem;
import org.by1337.bauction.db.kernel.User;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.menu.*;
import org.by1337.bauction.util.common.ItemHoverUtil;
import org.by1337.bauction.util.id.CUniqueName;
import org.by1337.bauction.util.player.PlayerUtil;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.CommandException;
import org.by1337.blib.command.argument.ArgumentEnumValue;
import org.by1337.blib.command.argument.ArgumentFloat;
import org.by1337.blib.command.argument.ArgumentString;
import org.by1337.blib.command.argument.ArgumentStrings;
import org.by1337.blib.nbt.NBT;
import org.by1337.blib.nbt.NBTParser;
import org.by1337.blib.nbt.impl.ListNBT;
import org.by1337.blib.nbt.impl.StringNBT;
import org.by1337.bmenu.BMenuApi;
import org.by1337.bmenu.menu.requirement.Requirements;
import org.jetbrains.annotations.Nullable;

import java.util.*;

public abstract class Menu extends AsyncClickListener {

    protected final List<MenuItemBuilder> items;
    protected List<MenuItem> customItems = new ArrayList<>();
    private List<MenuItem> currentItems = new ArrayList<>();
    protected final String title;
    protected final int size;
    protected Requirements openRequirements;
    @Nullable
    protected final Menu previousMenu;
    protected static final Command<Menu> commands;
    protected List<String> openCommands = new ArrayList<>();
    protected final MenuSetting setting;
    protected final MenuLoader menuLoader;
    @Nullable
    protected MenuItem lastClickedItem;
    protected int lastClickedSlot = -1;
    protected final Map<Integer, MenuItem> matrix = new HashMap<>();

    public Menu(MenuSetting setting, Player player, @Nullable Menu previousMenu, MenuLoader menuLoader) {
        this(setting, player, previousMenu, true, menuLoader);
    }

    public Menu(MenuSetting setting, Player player, @Nullable Menu previousMenu, boolean async, MenuLoader menuLoader) {
        super(player, async);
        this.setting = setting;
        openCommands = setting.getOpenCommands();
        openRequirements = setting.getViewRequirement();
        this.items = setting.getItems();
        this.title = setting.getTitle();
        this.size = setting.getSize();
        this.previousMenu = previousMenu;
        this.menuLoader = menuLoader;
        registerPlaceholder("{has-back-menu}", () -> String.valueOf(previousMenu != null));
    }

    public void open() {
        if (inventory == null) {
            createInventory(size, BMenuApi.getMessage().componentBuilder(replace(title)), setting.getType());
        }
        syncUtil(() -> {
            if (openRequirements != null && !openRequirements.check(Menu.this, viewer)) {
                List<String> list = new ArrayList<>(openRequirements.getDenyCommands());
                list.replaceAll(this::replace);
                runCommands(list);
            } else {
                if (!openCommands.isEmpty()) runCommands(openCommands);
                ActiveMenuTracker.register(Menu.this);
                viewer.openInventory(inventory);
                generate0();
            }
        });
    }

    protected abstract void generate();

    private void generate0() {
        inventory.clear();
        currentItems.clear();
        matrix.clear();
        generate();
        currentItems = new ArrayList<>(items.stream().map(m -> m.build(this)).filter(Objects::nonNull).toList());
        setItems(currentItems);
        setItems(customItems);
        sendFakeTitle(replace(title));
    }

    public void refresh() {
        if (Bukkit.isPrimaryThread()) {
            generate0();
        } else {
            syncUtil(this::generate0);
        }
    }

    protected void setItems(List<MenuItem> list) {
        for (MenuItem menuItem : list) {
            for (int slot : menuItem.getSlots()) {
                ItemStack item = menuItem.getItemStack();
                inventory.setItem(slot, item);
                matrix.put(slot, menuItem);
            }
        }
    }

    protected abstract boolean runCommand(String[] cmd) throws CommandException;

    public void runCommands(List<String> commands) {
        for (String command : commands) {
            String[] args = replace(command).split(" ");
            args[0] = args[0].toUpperCase(Locale.ENGLISH);
            try {
                if (!runCommand(args)) {
                    Menu.commands.process(this, args);
                }
            } catch (CommandException e) {
                BMenuApi.getMessage().error(e);
            }
        }
    }

    @Override
    protected void onClick(InventoryDragEvent e) {
    }

    @Override
    public void onClick(InventoryClickEvent e) {
        if (e.getCurrentItem() == null || e.getCurrentItem().getItemMeta() == null) {
            return;
        }
        if (!inventory.equals(e.getClickedInventory())) return;

        int slot = e.getSlot();
        MenuItem menuItem = matrix.get(slot);
        lastClickedItem = menuItem;
        lastClickedSlot = slot;
        if (menuItem == null) {
            inventory.clear();
            generate0();
            return;
        }
        // Ignore clicks on temporary "no money" / "already bought" barrier items placed over listings
        if (e.getCurrentItem().getType() == Material.BARRIER
                && (menuItem.getData() instanceof SellItem || menuItem.getData() instanceof BidItem)) {
            return;
        }
        runCommands(menuItem.getCommands(e, viewer));
    }

    public void onClose(InventoryCloseEvent e) {
    }

    @Override
    public void close() {
        ActiveMenuTracker.unregister(this);
        super.close();
    }

    public Map<Integer, MenuItem> getMatrixView() {
        return Collections.unmodifiableMap(matrix);
    }

    public int getLastClickedSlot() {
        return lastClickedSlot;
    }

    public MenuLoader getMenuLoader() {
        return menuLoader;
    }

    @Nullable
    protected MenuItem findItemInSlot(int slot) {
        var item = findItemInSlot(slot, customItems);
        return item == null ? findItemInSlot(slot, currentItems) : item;
    }

    @Nullable
    protected MenuItem findItemInSlot(int slot, List<MenuItem> list) {
        for (MenuItem item : list) {
            for (int itemSlot : item.getSlots()) {
                if (itemSlot == slot) return item;
            }
        }
        return null;
    }

    public Inventory getInventory() {
        return inventory;
    }

    public Player getPlayer() {
        return viewer;
    }

    public void reopen() {
        if (getPlayer() == null || !getPlayer().isOnline()) {
            return;
        }
        syncUtil(() -> {
            reRegister();
            ActiveMenuTracker.register(Menu.this);
            if (!viewer.getOpenInventory().getTopInventory().equals(inventory))
                viewer.openInventory(getInventory());
            generate0();
        });
    }

    @Nullable
    public Menu getPreviousMenu() {
        return previousMenu;
    }

    @Override
    public String replace(String string) {
        return super.replace(BMenuApi.getMessage().setPlaceholders(viewer, string));
    }

    public void back() {
        getPreviousMenu().reopen();
    }

    protected List<MenuItem> getCurrentItems() {
        return currentItems;
    }

    public @Nullable MenuItem getLastClickedItem() {
        return lastClickedItem;
    }

    private static void runIn(String rawNBT, Menu menu) {
        if (rawNBT != null) {
            try {
                ListNBT listNBT = (ListNBT) NBTParser.parseList(rawNBT);
                List<String> list = new ArrayList<>();
                for (NBT nbt : listNBT) {
                    if (nbt instanceof StringNBT stringNBT) {
                        list.add(stringNBT.getValue());
                    } else {
                        throw new IllegalArgumentException(String.format("Input: '%s' expected StringNBT", nbt));
                    }
                }
                menu.runCommands(list);
            } catch (Throwable t) {
                BMenuApi.getMessage().error("Failed to parse commands \"%s\"", t, commands);
            }
        }
    }

    static {
        commands = new Command<>("cmd");
        commands.addSubCommand(new Command<Menu>("[CONSOLE]")
                .argument(new ArgumentStrings<>("cmd"))
                .executor((v, args) -> {
                            String cmd = (String) args.getOrThrow("cmd");
                            AsyncClickListener.syncUtil(() -> Bukkit.getServer().dispatchCommand(Bukkit.getConsoleSender(), cmd));
                        }
                )
        );
        commands.addSubCommand(new Command<Menu>("[PLAYER]")
                .argument(new ArgumentStrings<>("cmd"))
                .executor((v, args) -> {
                            String cmd = (String) args.getOrThrow("cmd");
                            AsyncClickListener.syncUtil(() -> Objects.requireNonNull(v.viewer, "player is null!").performCommand(cmd));
                        }
                )
        );
        commands.addSubCommand(new Command<Menu>("[SOUND]")
                .argument(new ArgumentEnumValue<>("sound", Sound.class))
                .argument(new ArgumentFloat<>("volume"))
                .argument(new ArgumentFloat<>("pitch"))
                .executor((v, args) -> {
                            float volume = (float) args.getOrDefault("volume", 1F);
                            float pitch = (float) args.getOrDefault("pitch", 1F);
                            Sound sound = (Sound) args.getOrThrow("sound");
                            ActiveMenuTracker.playSoundIfEnabled(Objects.requireNonNull(v.viewer, "player is null!"), sound, volume, pitch);
                        }
                )
        );
        commands.addSubCommand(new Command<Menu>("[CLOSE]")
                .executor((v, args) -> AsyncClickListener.syncUtil(() -> Objects.requireNonNull(v.viewer, "player is null!").closeInventory()))
        );
        commands.addSubCommand(new Command<Menu>("[BACK_OR_CLOSE]")
                .argument(new ArgumentStrings<>("commands"))
                .executor((v, args) -> AsyncClickListener.syncUtil(() -> {
                    if (v.previousMenu != null) {
                        v.previousMenu.reopen();
                        runIn((String) args.get("commands"), v.previousMenu);
                    } else {
                        Objects.requireNonNull(v.viewer, "player is null!").closeInventory();
                    }
                }))
        );
        commands.addSubCommand(new Command<Menu>("[BACK_TO_OR_CLOSE]")
                .argument(new ArgumentString<>("id"))
                .argument(new ArgumentStrings<>("commands"))
                .executor((v, args) -> {
                    String id = (String) args.getOrThrow("id", "Use: [BACK_TO_OR_CLOSE] <id>");
                    AsyncClickListener.syncUtil(() -> {
                        Menu m = v.previousMenu;
                        while (m != null) {
                            if (m.setting.getId().getName().equals(id)) break;
                            m = m.previousMenu;
                        }
                        if (m != null) {
                            m.reopen();
                            runIn((String) args.get("commands"), m);
                        } else {
                            Objects.requireNonNull(v.viewer, "player is null!").closeInventory();
                        }
                    });
                })
        );
        commands.addSubCommand(new Command<Menu>("[BACK]")
                .argument(new ArgumentStrings<>("commands"))
                .executor((v, args) -> {
                    var m = Objects.requireNonNull(v.previousMenu, "does not have a previous menu!");
                    m.reopen();
                    runIn((String) args.get("commands"), m);
                })
        );
        commands.addSubCommand(new Command<Menu>("[REFRESH]")
                .executor((v, args) -> v.refresh())
        );
        commands.addSubCommand(new Command<Menu>("[REFRESH_AUCTION]")
                .executor((v, args) -> {
                    Main.getMessage().sendMsg(v.viewer, Lang.getMessageOrDefault("auction_updated", "&#00D4FB▶ &fАукцион обновлен."));
                    ActiveMenuTracker.playSoundIfEnabled(v.viewer, Sound.ENTITY_ENDER_EYE_LAUNCH);
                    v.refresh();
                })
        );
        commands.addSubCommand(new Command<Menu>("[MESSAGE]")
                .argument(new ArgumentStrings<>("msg"))
                .executor((v, args) -> {
                            String cmd = (String) args.getOrThrow("msg");
                            BMenuApi.getMessage().sendMsg(v.viewer, cmd);
                        }
                )
        );
        commands.addSubCommand(new Command<Menu>("[OPEN_MENU]")
                .argument(new ArgumentString<>("menu"))
                .argument(new ArgumentStrings<>("commands"))
                .executor((v, args) -> {
                            String menu = (String) args.getOrThrow("menu", "User [OPEN_MENU] <menu id>");
                            var settings = v.menuLoader.getMenu(menu);
                            if (settings == null) {
                                throw new CommandException("Unknown menu %s", menu);
                            }
                            var m = settings.create(v.viewer, v);
                            m.open();
                            runIn((String) args.get("commands"), m);
                        }
                )
        );
        commands.addSubCommand(new Command<Menu>("[OPEN_CONFIRM_OR_BARRIER]")
                .executor((v, args) -> {
                    if (v.lastClickedItem == null || !(v.lastClickedItem.getData() instanceof SellItem sellItem)) {
                        return;
                    }
                    if (!Main.getStorage().hasSellItem(sellItem.getUniqueName())) {
                        Main.getMessage().sendMsg(v.viewer, Lang.getMessage("item_already_sold_or_removed"));
                        if (v.lastClickedSlot >= 0 && v.inventory != null) {
                            AsyncClickListener.syncUtil(() -> v.inventory.setItem(v.lastClickedSlot, ActiveMenuTracker.createBoughtBarrier()));
                        }
                        return;
                    }
                    if (Main.getEcon().getBalance(v.viewer) < sellItem.getPrice()) {
                        Main.getMessage().sendMsg(v.viewer, Lang.getMessage("insufficient_balance"));
                        ActiveMenuTracker.playSoundIfEnabled(v.viewer, Sound.ENTITY_VINDICATOR_AMBIENT);
                        if (v.lastClickedSlot >= 0) {
                            ActiveMenuTracker.showTemporaryNoMoneyBarrier(v, v.lastClickedSlot);
                        }
                        return;
                    }
                    var settings = v.menuLoader.getMenu("confirmBuyItem");
                    if (settings != null) {
                        settings.create(v.viewer, v).open();
                    }
                })
        );
        commands.addSubCommand(new Command<Menu>("[OPEN_COUNT_OR_BARRIER]")
                .executor((v, args) -> {
                    if (v.lastClickedItem == null || !(v.lastClickedItem.getData() instanceof SellItem sellItem)) {
                        return;
                    }
                    if (!Main.getStorage().hasSellItem(sellItem.getUniqueName())) {
                        Main.getMessage().sendMsg(v.viewer, Lang.getMessage("item_already_sold_or_removed"));
                        if (v.lastClickedSlot >= 0 && v.inventory != null) {
                            AsyncClickListener.syncUtil(() -> v.inventory.setItem(v.lastClickedSlot, ActiveMenuTracker.createBoughtBarrier()));
                        }
                        return;
                    }
                    if (Main.getEcon().getBalance(v.viewer) < sellItem.getPriceForOne()) {
                        Main.getMessage().sendMsg(v.viewer, Lang.getMessage("insufficient_balance"));
                        ActiveMenuTracker.playSoundIfEnabled(v.viewer, Sound.ENTITY_VINDICATOR_AMBIENT);
                        if (v.lastClickedSlot >= 0) {
                            ActiveMenuTracker.showTemporaryNoMoneyBarrier(v, v.lastClickedSlot);
                        }
                        return;
                    }
                    var settings = v.menuLoader.getMenu("buyCount");
                    if (settings != null) {
                        settings.create(v.viewer, v).open();
                    }
                })
        );
        commands.addSubCommand(new Command<Menu>("[OPEN_REMOVE_OR_TAKE]")
                .executor((v, args) -> {
                    if (v.lastClickedItem == null || !(v.lastClickedItem.getData() instanceof SellItem sellItem)) {
                        return;
                    }
                    if (!Main.getStorage().hasSellItem(sellItem.getUniqueName())) {
                        Main.getMessage().sendMsg(v.viewer, Lang.getMessage("item_already_sold_or_removed"));
                        v.refresh();
                        return;
                    }
                    var removeSetting = v.menuLoader.getMenu(Main.getCfg().getRemoveItemMenu());
                    if (removeSetting != null) {
                        removeSetting.create(v.viewer, v).open();
                    } else {
                        new TakeItemProcess(v).run();
                    }
                })
        );
        commands.addSubCommand(new Command<Menu>("[OPEN_ITEM_BIDS]")
                .executor((v, args) -> {
                    if (v.lastClickedItem == null || !(v.lastClickedItem.getData() instanceof BidItem bidItem)) {
                        return;
                    }
                    BidItem live = Main.getStorage().getBidItem(bidItem.getUniqueName());
                    if (live == null) {
                        Main.getMessage().sendMsg(v.viewer, Lang.getMessage("item_already_sold_or_removed"));
                        if (v.lastClickedSlot >= 0 && v.inventory != null) {
                            AsyncClickListener.syncUtil(() -> v.inventory.setItem(v.lastClickedSlot, ActiveMenuTracker.createBoughtBarrier()));
                        }
                        return;
                    }
                    if (live.getSellerUuid().equals(v.viewer.getUniqueId())) {
                        int bidsCount = Main.getStorage().getBidsCountForItem(live.getUniqueName());
                        if (bidsCount == 0) {
                            var removeSetting = v.menuLoader.getMenu(Main.getCfg().getRemoveBidItemMenu());
                            if (removeSetting != null) {
                                removeSetting.create(v.viewer, v).open();
                                return;
                            }
                        } else {
                            Main.getMessage().sendMsg(v.viewer, Lang.getMessageOrDefault(
                                    "cannot_remove_due_to_bids",
                                    "&#FF2222▶ &fДанный предмет больше нельзя снять с продажи."
                            ));
                        }
                    }
                    ItemBidsMenu.openFor(v.viewer, live, v, v.menuLoader);
                })
        );
        commands.addSubCommand(new Command<Menu>("[TAKE_BID_ITEM]")
                .argument(new ArgumentString<>("id"))
                .executor((v, args) -> {
                    BidItem bidItem = null;
                    if (args.containsKey("id")) {
                        bidItem = Main.getStorage().getBidItem(new CUniqueName((String) args.get("id")));
                    } else if (v.lastClickedItem != null && v.lastClickedItem.getData() instanceof BidItem b) {
                        bidItem = b;
                    } else if (v.previousMenu != null && v.previousMenu.getLastClickedItem() != null
                            && v.previousMenu.getLastClickedItem().getData() instanceof BidItem b) {
                        bidItem = b;
                    }
                    if (bidItem == null) {
                        Main.getMessage().sendMsg(v.viewer, Lang.getMessage("item_already_sold_or_removed"));
                        return;
                    }
                    User user = Main.getStorage().getUserOrCreate(v.viewer);
                    String err = Main.getStorage().validateAndRemoveBidItem(user, bidItem.getUniqueName());
                    if (err != null) {
                        Main.getMessage().sendMsg(v.viewer, err);
                    } else {
                        ItemStack st = bidItem.getItemStack();
                        st.setAmount(bidItem.getAmount());
                        String msg = Lang.getMessageOrDefault(
                                "hover_take_item",
                                "&#00D4FB▶ &#9AF5FB%item%&f &#9AF5FBx{amount} &fбыл снят с продажи."
                        ).replace("{amount}", String.valueOf(bidItem.getAmount()));
                        ItemHoverUtil.sendHoverItemMessage(v.viewer, msg, st);
                        PlayerUtil.giveItems(v.viewer, st);
                    }
                })
        );
        commands.addSubCommand(new Command<Menu>("[SWITCH_TO_BIDS]")
                .executor((v, args) -> {
                    if (!Main.getCfg().isEnableBids()) {
                        return;
                    }
                    var bidsSetting = v.menuLoader.getMenu(Main.getCfg().getBidsMenu());
                    if (bidsSetting == null) {
                        Main.getMessage().error("Bids menu '%s' not found!", Main.getCfg().getBidsMenu());
                        return;
                    }
                    PlayerPrefs prefs = Main.getStorage().getOrCreatePlayerPrefs(v.viewer.getUniqueId());
                    prefs.setMode(PlayerPrefs.MODE_BIDS);
                    Main.getStorage().savePlayerPrefs(prefs);

                    var created = bidsSetting.create(v.viewer, null);
                    if (created instanceof BidsMenu bidsMenu && v instanceof HomeMenu homeMenu) {
                        bidsMenu.copyContextFrom(homeMenu);
                    }
                    Main.getMessage().sendMsg(v.viewer, Lang.getMessageOrDefault(
                            "switched_to_bids",
                            "&#00D4FB▶ &fРежим торговли был обновлен на: &#E7E7E7Ставки&f."
                    ));
                    created.open();
                })
        );
        commands.addSubCommand(new Command<Menu>("[SWITCH_TO_MARKET]")
                .executor((v, args) -> {
                    var marketSetting = v.menuLoader.getMenu(Main.getCfg().getHomeMenu());
                    if (marketSetting == null) {
                        Main.getMessage().error("Home menu '%s' not found!", Main.getCfg().getHomeMenu());
                        return;
                    }
                    PlayerPrefs prefs = Main.getStorage().getOrCreatePlayerPrefs(v.viewer.getUniqueId());
                    prefs.setMode(PlayerPrefs.MODE_MARKET);
                    Main.getStorage().savePlayerPrefs(prefs);

                    var created = marketSetting.create(v.viewer, null);
                    if (created instanceof HomeMenu homeMenu && v instanceof BidsMenu bidsMenu) {
                        homeMenu.copyContextFrom(bidsMenu);
                    }
                    Main.getMessage().sendMsg(v.viewer, Lang.getMessageOrDefault(
                            "switched_to_market",
                            "&#00D4FB▶ &fРежим торговли был обновлен на: &#E7E7E7Торги&f."
                    ));
                    created.open();
                })
        );
        commands.addSubCommand(new Command<Menu>("[ADMIN_DELETE_PROMPT]")
                .executor((v, args) -> {
                    if (!v.viewer.hasPermission("bauc.admin") || v.lastClickedItem == null) {
                        return;
                    }
                    Object data = v.lastClickedItem.getData();
                    String deleteCmd;
                    if (data instanceof SellItem sellItem) {
                        deleteCmd = "/ah admin deleteItem " + sellItem.getUniqueName().getKey();
                    } else if (data instanceof BidItem bidItem) {
                        deleteCmd = "/ah admin deleteBid " + bidItem.getUniqueName().getKey();
                    } else {
                        return;
                    }
                    AsyncClickListener.syncUtil(() -> {
                        v.viewer.closeInventory();
                        v.viewer.sendMessage("");
                        Main.getMessage().sendMsg(v.viewer, "&fВы нажали 'F' - означает удаление предмета.");
                        Main.getMessage().sendMsg(v.viewer, "&fДля подтверждения удаления предмета напишите команду:");
                        Main.getMessage().sendMsg(v.viewer, "&#00D4FB" + deleteCmd);
                        v.viewer.sendMessage("");
                        v.viewer.updateInventory();
                    });
                })
        );
        commands.addSubCommand(new Command<Menu>("[BUY_ITEM_FULL]")
                .argument(new ArgumentString<>("id"))
                .executor((v, args) -> {
                            BuyItemProcess buyItemProcess;
                            if (args.containsKey("id")) {
                                CUniqueName uniqueName = new CUniqueName((String) args.get("id"));
                                buyItemProcess = new BuyItemProcess(
                                        v,
                                        Main.getStorage().getUserOrCreate(v.viewer),
                                        Main.getStorage().getSellItem(uniqueName)
                                );
                            } else {
                                buyItemProcess = new BuyItemProcess(v);
                            }
                            buyItemProcess.run();
                        }
                )
        );
        commands.addSubCommand(new Command<Menu>("[TAKE_ITEM]")
                .argument(new ArgumentString<>("id"))
                .executor((v, args) -> {
                            TakeItemProcess takeItemProcess;
                            if (args.containsKey("id")) {
                                CUniqueName uniqueName = new CUniqueName((String) args.get("id"));
                                takeItemProcess = new TakeItemProcess(
                                        v,
                                        Main.getStorage().getUserOrCreate(v.viewer),
                                        Main.getStorage().getSellItem(uniqueName)
                                );
                            } else {
                                takeItemProcess = new TakeItemProcess(v);
                            }
                            takeItemProcess.run();
                        }
                )
        );
        commands.addSubCommand(new Command<Menu>("[TAKE_UNSOLD_ITEM]")
                .argument(new ArgumentString<>("id"))
                .executor((v, args) -> {
                            TakeUnsoldItemProcess takeUnsoldItemProcess;
                            if (args.containsKey("id")) {
                                CUniqueName uniqueName = new CUniqueName((String) args.get("id"));
                                takeUnsoldItemProcess = new TakeUnsoldItemProcess(
                                        v,
                                        Main.getStorage().getUserOrCreate(v.viewer),
                                        Main.getStorage().getUnsoldItem(uniqueName)
                                );
                            } else {
                                takeUnsoldItemProcess = new TakeUnsoldItemProcess(v);
                            }
                            takeUnsoldItemProcess.run();
                        }
                )
        );

        commands.addSubCommand(new Command<Menu>("[REMOVE_SELL_ITEM]")
                .argument(new ArgumentString<>("id"))
                .executor((v, args) -> {
                            SellItem sellItem;
                            if (args.containsKey("id")) {
                                CUniqueName uniqueName = new CUniqueName((String) args.get("id"));
                                sellItem = Main.getStorage().getSellItem(uniqueName);
                                if (sellItem == null) {
                                    Main.getMessage().error("Unknown sell item %s!", args.get("id"));
                                    return;
                                }
                            } else if (v.lastClickedItem != null && v.lastClickedItem.getData() instanceof SellItem s) {
                                sellItem = s;
                            } else {
                                Main.getMessage().error("[REMOVE_SELL_ITEM] Expected SellItem! Last click %s", v.lastClickedItem);
                                return;
                            }
                            Main.getStorage().removeSellItem(sellItem.getUniqueName());
                            ActiveMenuTracker.broadcastSellItemRemoved(sellItem.getUniqueName());
                            v.refresh();
                        }
                )
        );
        commands.addSubCommand(new Command<Menu>("[BUY_COUNT]")
                .executor((v, args) -> {
                            Menu menu = v;
                            while (!(menu instanceof SelectCountMenu) && menu != null) {
                                menu = menu.previousMenu;
                            }
                            if (menu instanceof SelectCountMenu selectCountMenu) {
                                int count = selectCountMenu.getCount();
                                SellItem sellItem = selectCountMenu.getSellItem();
                                BuyItemCountProcess buyItemCount = new BuyItemCountProcess(selectCountMenu, sellItem, count);
                                buyItemCount.run();
                            } else {
                                Main.getMessage().error("The [BUY_COUNT] command can only be called from selectCount!");
                            }
                        }
                )
        );
    }
}
