package org.by1337.bauction.menu;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.event.PlaceBidResult;
import org.by1337.bauction.db.kernel.Bid;
import org.by1337.bauction.db.kernel.BidItem;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.util.common.ItemHoverUtil;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.blib.command.CommandException;
import org.by1337.blib.configuration.YamlContext;
import org.by1337.blib.util.NameKey;
import org.by1337.bmenu.menu.Menu;
import org.by1337.bmenu.menu.MenuLoader;
import org.by1337.bmenu.menu.MenuSetting;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * HolyWorld / LiteAuction snake-track ItemBids screen (54 slots):
 * - Slot 4: lot preview
 * - Light-blue glass border
 * - 21 snake-track slots: lime stained glass for placed bids, black stained glass for next available bids
 * - Slot 45: Back arrow
 * - Slot 53: Bidding rules book
 */
public class ItemBidsMenu extends Menu {
    private static final int[] BORDER_SLOTS = {
            0, 1, 2, 3, 5, 6, 7, 8,
            9, 10, 11, 12, 13, 14, 15, 16, 17,
            20, 24, 27, 29, 31, 33, 35, 36, 38, 40, 42, 44, 49
    };
    private static final List<Integer> SNAKE_SLOTS = List.of(
            18, 19, 28, 37, 46, 47, 48, 39, 30, 21, 22, 23, 32, 41, 50, 51, 52, 43, 34, 25, 26
    );

    private BidItem bidItem;
    private final Map<Integer, Double> availableBids = new LinkedHashMap<>();
    private final List<Integer> availableBidSlots = new ArrayList<>();

    public static void openFor(@NotNull Player viewer, @NotNull BidItem bidItem, @Nullable Menu previousMenu, @NotNull MenuLoader loader) {
        org.bukkit.configuration.file.YamlConfiguration raw = new org.bukkit.configuration.file.YamlConfiguration();
        raw.set("provider", "itemBids");
        MenuSetting synthetic = new MenuSetting(
                Collections.emptyList(),
                Lang.getMessageOrDefault("item_bids_title", "&0Просмотр лота"),
                54,
                null,
                InventoryType.CHEST,
                Collections.emptyList(),
                new YamlContext(raw),
                new NameKey("itemBids"),
                loader
        );
        ItemBidsMenu menu = new ItemBidsMenu(synthetic, viewer, previousMenu, loader, bidItem);
        menu.open();
    }

    public ItemBidsMenu(MenuSetting setting, Player player, @Nullable Menu previousMenu, MenuLoader menuLoader, @NotNull BidItem bidItem) {
        super(setting, player, previousMenu, menuLoader);
        this.bidItem = bidItem;
    }

    public BidItem getBidItem() {
        return bidItem;
    }

    @Override
    protected void generate() {
        availableBids.clear();
        availableBidSlots.clear();
        customItems.clear();

        if (inventory == null) {
            return;
        }

        // Refresh latest state from storage
        BidItem live = Main.getStorage().getBidItem(bidItem.getUniqueName());
        if (live != null) {
            this.bidItem = live;
        }

        // 1. Light-blue stained glass border
        ItemStack glass = buildSimpleItem(Material.LIGHT_BLUE_STAINED_GLASS_PANE, " ", Collections.emptyList());
        for (int s : BORDER_SLOTS) {
            inventory.setItem(s, glass);
        }

        // 2. Lot preview in slot 4
        if (live == null) {
            inventory.setItem(4, ActiveMenuTracker.createBoughtBarrier());
        } else {
            ItemStack preview = live.getItemStack();
            preview.setAmount(live.getAmount());
            preview.editMeta(meta -> {
                List<Component> lore = new ArrayList<>(Objects.requireNonNullElse(meta.lore(), Collections.emptyList()));
                List<String> extra = List.of(
                        "",
                        " &#00D8FF&l&n▍&#D5DBDC Категория:&#00D8FF " + live.replace("{item_categories}"),
                        " &#00D8FF&l&n▍&#D5DBDC Продавец:&#00D8FF " + live.getSellerName(),
                        " &#00D8FF&l&n▍&#D5DBDC Истекает через:&#00D8FF " + Main.getTimeUtil().getFormat(live.getExpiryTime()),
                        " &#00D8FF&l&n▍&#D5DBDC Текущая цена:&#00D8FF " + NumberUtil.formatPrice(live.getCurrentPrice()),
                        " &#00D8FF&l&n▍&#D5DBDC Начальная цена:&#00D8FF " + NumberUtil.formatPrice(live.getStartPrice()),
                        " &#00D8FF&l▍&#D5DBDC Цена шага:&#00D8FF " + NumberUtil.formatPrice(live.getStep()),
                        "",
                        " &#00D8FF● &#D5DBDCДанный товар можно",
                        " &0.&#D5DBDC  купить &#00D8FFтолько полностью&#D5DBDC.",
                        ""
                );
                for (String line : extra) {
                    lore.add(Main.getMessage().componentBuilder(line).decoration(TextDecoration.ITALIC, false));
                }
                meta.lore(lore);
            });
            inventory.setItem(4, preview);
        }

        // 3. Snake track: sliding window of 20 placed bids + remaining slots as available next bids
        List<Bid> allBids = live != null ? Main.getStorage().getBidsForItem(live.getUniqueName()) : Collections.emptyList();
        int windowSize = SNAKE_SLOTS.size() - 1; // 20
        int startIndex = allBids.size() > windowSize ? (windowSize * (allBids.size() / windowSize) - 1) : 0;
        if (startIndex < 0) startIndex = 0;

        int slotIdx = 0;
        for (int i = startIndex; i < allBids.size() && slotIdx < windowSize; i++) {
            Bid bid = allBids.get(i);
            int invSlot = SNAKE_SLOTS.get(slotIdx++);
            ItemStack placedPane = buildSimpleItem(
                    Material.LIME_STAINED_GLASS_PANE,
                    "&#05FB00 Установлена ставка",
                    List.of(
                            "",
                            " &#05FB00&n▍",
                            " &#05FB00&n▍&f Владелец ставки:&#05FB00 " + bid.getBidderName(),
                            " &#05FB00&n▍&f Сумма ставки:&#05FB00 " + NumberUtil.formatPrice(bid.getPrice()),
                            " &#05FB00▍",
                            " &#05FB00&n▍&f Текущая цена лота: &#05FB00" + NumberUtil.formatPrice(bidItem.getCurrentPrice()),
                            " &#05FB00▍",
                            ""
                    )
            );
            inventory.setItem(invSlot, placedPane);
        }

        double nextPrice = allBids.isEmpty()
                ? bidItem.getStartPrice()
                : allBids.get(allBids.size() - 1).getPrice() + bidItem.getStep();

        while (slotIdx < SNAKE_SLOTS.size()) {
            int invSlot = SNAKE_SLOTS.get(slotIdx++);
            availableBidSlots.add(invSlot);
            availableBids.put(invSlot, nextPrice);
            ItemStack availPane = buildSimpleItem(
                    Material.BLACK_STAINED_GLASS_PANE,
                    "&#00D8FF Доступна ставка",
                    List.of(
                            "",
                            " &#00D8FF▶&f Нажмите, чтобы сделать ставку в &#00D8FF" + NumberUtil.formatPrice(nextPrice),
                            ""
                    )
            );
            inventory.setItem(invSlot, availPane);
            nextPrice += bidItem.getStep();
        }

        // 4. Back button (45) and Help book (53)
        inventory.setItem(45, buildSimpleItem(Material.ARROW, "&#FF2222◀ &#D5DBDCНазад", Collections.emptyList()));
        inventory.setItem(53, buildSimpleItem(
                Material.BOOK,
                "&#00D8FF Информация про систему ставок",
                List.of(
                        "",
                        " &f&m                                                     &f ",
                        "",
                        " &#9CF9FF     Как купить данный предмет?",
                        "",
                        " &#D5DBDC Чтобы купить предмет, Вы должны",
                        " &#D5DBDC перебить самую большую ставку,",
                        " &#D5DBDC установленную за данный предмет.",
                        "",
                        " &#9CF9FF     Когда я получу свой предмет?",
                        "",
                        " &#D5DBDC Если Вы перебили последнюю ставку,",
                        " &#D5DBDC то по окончанию проведения аукциона,",
                        " &#D5DBDC вы получите предмет в просроченные.",
                        "",
                        " &f&m                                                     &f ",
                        ""
                )
        ));
    }

    @Override
    public void onClick(InventoryClickEvent e) {
        if (e.getCurrentItem() == null || !inventory.equals(e.getClickedInventory())) {
            return;
        }
        int slot = e.getSlot();
        if (slot == 45) {
            if (previousMenu != null) {
                previousMenu.reopen();
            } else {
                syncUtil(viewer::closeInventory);
            }
            return;
        }
        if (e.getCurrentItem().getType() == Material.BARRIER) {
            return;
        }
        if (!availableBids.containsKey(slot)) {
            return;
        }
        if (bidItem.getSellerUuid().equals(viewer.getUniqueId())) {
            Main.getMessage().sendMsg(viewer, Lang.getMessage("item_owner"));
            return;
        }

        double targetPrice = availableBids.get(slot);
        List<Double> stepPrices = new ArrayList<>();
        for (int s : availableBidSlots) {
            stepPrices.add(availableBids.get(s));
            if (s == slot) {
                break;
            }
        }

        PlaceBidResult result = Main.getStorage().placeBid(viewer, bidItem.getUniqueName(), stepPrices, targetPrice);
        switch (result.getStatus()) {
            case NOT_FOUND, EXPIRED -> {
                Main.getMessage().sendMsg(viewer, Lang.getMessage("item_already_sold_or_removed"));
                syncUtil(() -> inventory.setItem(4, ActiveMenuTracker.createBoughtBarrier()));
            }
            case IS_OWNER -> Main.getMessage().sendMsg(viewer, Lang.getMessage("item_owner"));
            case PRICE_TOO_LOW -> refresh();
            case NOT_ENOUGH_MONEY -> {
                Main.getMessage().sendMsg(viewer, Lang.getMessage("insufficient_balance"));
                ActiveMenuTracker.playSoundIfEnabled(viewer, Sound.ENTITY_VINDICATOR_AMBIENT);
                ActiveMenuTracker.showTemporaryNoMoneyBarrier(this, slot);
            }
            case ERROR -> Main.getMessage().sendMsg(viewer, Lang.getMessage("error_occurred"));
            case SUCCESS -> {
                Main.getMessage().sendMsg(viewer, Lang.getMessageOrDefault("bid_placed", "&#00D4FB▶ &fВы поставили ставку."));
                ActiveMenuTracker.playSoundIfEnabled(viewer, Sound.ENTITY_EXPERIENCE_ORB_PICKUP);

                Bid prev = result.getPreviousHighestBid();
                BidItem updated = result.getBidItem();
                if (prev != null && updated != null && !prev.getBidderUuid().equals(viewer.getUniqueId())) {
                    Player prevPlayer = Bukkit.getPlayer(prev.getBidderUuid());
                    if (prevPlayer != null && prevPlayer.isOnline()) {
                        ItemStack st = updated.getItemStack();
                        st.setAmount(updated.getAmount());
                        String outbidMsg = Lang.getMessageOrDefault(
                                "bid_outbid",
                                "&#00D4FB▶ &fВаша ставка на предмет &6%item%&6 x{amount} &fу &6{seller} &fбыла перебита игроком &6{bidder}!"
                        )
                                .replace("{amount}", String.valueOf(updated.getAmount()))
                                .replace("{seller}", updated.getSellerName())
                                .replace("{bidder}", viewer.getName());
                        syncUtil(() -> {
                            if (prevPlayer.isOnline()) {
                                ItemHoverUtil.sendHoverItemMessage(prevPlayer, outbidMsg, st);
                                ActiveMenuTracker.playSoundIfEnabled(prevPlayer, Sound.BLOCK_NOTE_BLOCK_PLING);
                            }
                        });
                    }
                }
            }
        }
    }

    @Override
    protected boolean runCommand(String[] cmd) throws CommandException {
        return false;
    }

    private ItemStack buildSimpleItem(Material mat, String displayName, List<String> loreLines) {
        ItemStack stack = new ItemStack(mat);
        stack.editMeta(meta -> {
            meta.displayName(Main.getMessage().componentBuilder(displayName).decoration(TextDecoration.ITALIC, false));
            if (!loreLines.isEmpty()) {
                List<Component> lore = new ArrayList<>(loreLines.size());
                for (String line : loreLines) {
                    lore.add(Main.getMessage().componentBuilder(line).decoration(TextDecoration.ITALIC, false));
                }
                meta.lore(lore);
            }
        });
        return stack;
    }
}
