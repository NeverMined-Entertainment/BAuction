package org.by1337.bauction.action;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.event.BuyItemCountEvent;
import org.by1337.bauction.db.kernel.MysqlDb;
import org.by1337.bauction.db.kernel.SellItem;
import org.by1337.bauction.db.kernel.User;
import org.by1337.bauction.event.Event;
import org.by1337.bauction.event.EventType;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.menu.ActiveMenuTracker;
import org.by1337.bauction.util.common.ItemHoverUtil;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.bauction.util.player.PlayerUtil;
import org.by1337.blib.chat.placeholder.MultiPlaceholder;
import org.by1337.blib.chat.placeholder.Placeholder;
import org.by1337.bmenu.menu.Menu;
import org.jetbrains.annotations.Nullable;

public class BuyItemCountProcess extends Placeholder {
    private final Menu menu;
    private final User buyer;
    @Nullable
    private final SellItem buyingItem;
    private final int count;

    public BuyItemCountProcess(Menu menu, @Nullable SellItem buyingItem, int count) {
        this.menu = menu;
        this.buyer = Main.getStorage().getUserOrCreate(menu.getPlayer());
        this.buyingItem = buyingItem;
        this.count = count;

        if (buyingItem != null) {
            registerPlaceholders(buyingItem);
            registerPlaceholder("{price}", () -> NumberUtil.format(buyingItem.getPriceForOne() * count));
        }
        registerPlaceholder("{amount}", () -> count);
        registerPlaceholder("{buyer_name}", buyer::getNickName);
    }

    public void run() {
        if (buyingItem == null) {
            Main.getMessage().sendMsg(menu.getViewer(), replace(Lang.getMessage("something_went_wrong")));
            return;
        }
        Player player = menu.getViewer();
        double price = buyingItem.getPriceForOne() * count;
        if (Main.getEcon().getBalance(player) < price) {
            Main.getMessage().sendMsg(player, Lang.getMessage("insufficient_balance"));
            ActiveMenuTracker.playSoundIfEnabled(player, Sound.ENTITY_VINDICATOR_AMBIENT);
            return;
        }
        BuyItemCountEvent event = new BuyItemCountEvent(buyer, buyingItem, count);
        Main.getStorage().validateAndRemoveItem(event);

        OfflinePlayer seller = Bukkit.getOfflinePlayer(buyingItem.getSellerUuid());

        if (event.isValid()) {
            Main.getEcon().withdrawPlayer(player, price);
            if (!buyingItem.getServer().equals(Main.getServerId()) && Main.getStorage() instanceof MysqlDb mysqlDb) {
                mysqlDb.getMoneyGiver().give(price, buyingItem.getSellerUuid(), buyingItem.getServer());
            } else {
                Main.getEcon().depositPlayer(seller, price);
            }

            ItemStack itemStack = buyingItem.getItemStack();
            itemStack.setAmount(count);
            String formattedPrice = NumberUtil.formatPrice(price);

            Main.getStorage().recordSaleHistory(
                    buyingItem.getSellerUuid(),
                    buyingItem.getSellerName(),
                    player.getUniqueId(),
                    player.getName(),
                    buyingItem.getItem(),
                    buyingItem.isCompressed(),
                    count,
                    price,
                    seller.isOnline()
            );

            String buyerMsg = Lang.getMessageOrDefault(
                    "hover_buy_item",
                    "&#FEA900▶ &fВы купили &#FEA900%item%&f &#FEA900x{amount} &fу &#FEA900{seller} &fза &#FEA900{price}"
            )
                    .replace("{amount}", String.valueOf(count))
                    .replace("{seller}", buyingItem.getSellerName())
                    .replace("{price}", formattedPrice);
            ItemHoverUtil.sendHoverItemMessage(player, buyerMsg, itemStack);
            ActiveMenuTracker.playSoundIfEnabled(player, Sound.ENTITY_WANDERING_TRADER_YES);

            if (seller.isOnline() && seller.getPlayer() != null) {
                Player sellerPlayer = seller.getPlayer();
                String sellerMsg = Lang.getMessageOrDefault(
                        "hover_sold_item",
                        "&#00D4FB▶ &#00D5FB{buyer} &fкупил у вас &#9AF5FB%item%&f &#9AF5FBx{amount} &fза &#FEA900{price}"
                )
                        .replace("{buyer}", player.getName())
                        .replace("{amount}", String.valueOf(count))
                        .replace("{price}", formattedPrice);
                ItemHoverUtil.sendHoverItemMessage(sellerPlayer, sellerMsg, itemStack);
                ActiveMenuTracker.playSoundIfEnabled(sellerPlayer, Sound.ENTITY_WANDERING_TRADER_YES);

                Event event1 = new Event(sellerPlayer, EventType.BUY_ITEM_COUNT_SELLER, new MultiPlaceholder(this, buyer, buyingItem));
                Main.getEventManager().onEvent(event1);
            }

            PlayerUtil.giveItems(player, itemStack);
            Event event1 = new Event(player, EventType.BUY_ITEM_COUNT, new MultiPlaceholder(this, buyer, buyingItem));
            Main.getEventManager().onEvent(event1);
        } else {
            Main.getMessage().sendMsg(player, String.valueOf(event.getReason()));
        }
    }
}
