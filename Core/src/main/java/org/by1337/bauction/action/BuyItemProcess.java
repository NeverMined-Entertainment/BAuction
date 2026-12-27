package org.by1337.bauction.action;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.event.BuyItemEvent;
import org.by1337.bauction.db.kernel.MysqlDb;
import org.by1337.bauction.db.kernel.SellItem;
import org.by1337.bauction.db.kernel.User;
import org.by1337.bauction.event.Event;
import org.by1337.bauction.event.EventType;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.menu.ActiveMenuTracker;
import org.by1337.bauction.menu.HomeMenu;
import org.by1337.bauction.util.common.ItemHoverUtil;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.bauction.util.player.PlayerUtil;
import org.by1337.blib.chat.placeholder.BiPlaceholder;
import org.by1337.blib.chat.placeholder.MultiPlaceholder;
import org.by1337.blib.chat.placeholder.Placeholder;
import org.by1337.bmenu.menu.Menu;
import org.jetbrains.annotations.Nullable;

public class BuyItemProcess extends Placeholder {
    private final Menu menu;
    private final User buyer;
    @Nullable
    private final SellItem buyingItem;

    public BuyItemProcess(Menu menu, User buyer, @Nullable SellItem buyingItem) {
        this.menu = menu;
        this.buyer = buyer;
        this.buyingItem = buyingItem;
        if (buyingItem != null) {
            registerPlaceholder("{buyer_name}", buyer::getNickName);
            registerPlaceholders(buyingItem);
        }
    }

    public BuyItemProcess(Menu menu) {
        this.menu = menu;
        this.buyer = Main.getStorage().getUserOrCreate(menu.getPlayer());
        if (menu.getLastClickedItem() != null && menu.getLastClickedItem().getData() instanceof SellItem) {
            buyingItem = (SellItem) menu.getLastClickedItem().getData();
        } else {
            Main.getMessage().error("isn't sell item! Last clicked item='%s'", menu.getLastClickedItem());
            buyingItem = null;
        }
        registerPlaceholder("{buyer_name}", buyer::getNickName);
        if (buyingItem != null)
            registerPlaceholders(buyingItem);
    }

    public void run() {
        if (buyingItem != null) {
            Player player = menu.getPlayer();
            if (Main.getEcon().getBalance(player) < buyingItem.getPrice()) {
                Main.getMessage().sendMsg(player, Lang.getMessage("insufficient_balance"));
                ActiveMenuTracker.playSoundIfEnabled(player, Sound.ENTITY_VINDICATOR_AMBIENT);
                if (menu instanceof HomeMenu && menu.getLastClickedSlot() >= 0) {
                    ActiveMenuTracker.showTemporaryNoMoneyBarrier(menu, menu.getLastClickedSlot());
                    return;
                }
                return;
            }
            BuyItemEvent event = new BuyItemEvent(buyer, buyingItem);
            Main.getStorage().validateAndRemoveItem(event);

            OfflinePlayer seller = Bukkit.getOfflinePlayer(buyingItem.getSellerUuid());
            if (event.isValid()) {
                Main.getEcon().withdrawPlayer(player, buyingItem.getPrice());
                if (!buyingItem.getServer().equals(Main.getServerId()) && Main.getStorage() instanceof MysqlDb mysqlDb) {
                    mysqlDb.getMoneyGiver().give(buyingItem.getPrice(), buyingItem.getSellerUuid(), buyingItem.getServer());
                } else {
                    Main.getEcon().depositPlayer(seller, buyingItem.getPrice());
                }

                ItemStack boughtStack = buyingItem.getItemStack();
                boughtStack.setAmount(buyingItem.getAmount());
                String formattedPrice = NumberUtil.formatPrice(buyingItem.getPrice());

                // Record sale history (for /ah hist and offline notifications)
                Main.getStorage().recordSaleHistory(
                        buyingItem.getSellerUuid(),
                        buyingItem.getSellerName(),
                        player.getUniqueId(),
                        player.getName(),
                        buyingItem.getItem(),
                        buyingItem.isCompressed(),
                        buyingItem.getAmount(),
                        buyingItem.getPrice(),
                        seller.isOnline()
                );

                // Buyer hover message + sound
                String buyerMsg = Lang.getMessageOrDefault(
                        "hover_buy_item",
                        "&#FEA900▶ &fВы купили &#FEA900%item%&f &#FEA900x{amount} &fу &#FEA900{seller} &fза &#FEA900{price}"
                )
                        .replace("{amount}", String.valueOf(buyingItem.getAmount()))
                        .replace("{seller}", buyingItem.getSellerName())
                        .replace("{price}", formattedPrice);
                ItemHoverUtil.sendHoverItemMessage(player, buyerMsg, boughtStack);
                ActiveMenuTracker.playSoundIfEnabled(player, Sound.ENTITY_WANDERING_TRADER_YES);

                if (seller.isOnline() && seller.getPlayer() != null) {
                    Player sellerPlayer = seller.getPlayer();
                    String sellerMsg = Lang.getMessageOrDefault(
                            "hover_sold_item",
                            "&#00D4FB▶ &#00D5FB{buyer} &fкупил у вас &#9AF5FB%item%&f &#9AF5FBx{amount} &fза &#FEA900{price}"
                    )
                            .replace("{buyer}", player.getName())
                            .replace("{amount}", String.valueOf(buyingItem.getAmount()))
                            .replace("{price}", formattedPrice);
                    ItemHoverUtil.sendHoverItemMessage(sellerPlayer, sellerMsg, boughtStack);
                    ActiveMenuTracker.playSoundIfEnabled(sellerPlayer, Sound.ENTITY_WANDERING_TRADER_YES);

                    Event event1 = new Event(sellerPlayer, EventType.BUY_ITEM_TO_SELLER, new MultiPlaceholder(buyingItem, buyer, this));
                    Main.getEventManager().onEvent(event1);
                }

                PlayerUtil.giveItems(player, boughtStack);
                Event event1 = new Event(player, EventType.BUY_ITEM, new BiPlaceholder(buyingItem, buyer));
                Main.getEventManager().onEvent(event1);
            } else {
                Main.getMessage().sendMsg(player, String.valueOf(event.getReason()));
            }
        } else {
            Main.getMessage().sendMsg(menu.getViewer(), replace(Lang.getMessage("something_went_wrong")));
        }
        menu.refresh();
    }

    @Override
    public String toString() {
        return "BuyItemProcess{" +
                "menu=" + menu +
                ", buyer=" + buyer +
                ", buyingItem=" + buyingItem +
                '}';
    }
}
