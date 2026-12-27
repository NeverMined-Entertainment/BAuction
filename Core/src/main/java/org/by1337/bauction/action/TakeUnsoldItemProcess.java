package org.by1337.bauction.action;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.event.TakeUnsoldItemEvent;
import org.by1337.bauction.db.kernel.UnsoldItem;
import org.by1337.bauction.db.kernel.User;
import org.by1337.bauction.event.Event;
import org.by1337.bauction.event.EventType;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.util.common.ItemHoverUtil;
import org.by1337.bauction.util.player.PlayerUtil;
import org.by1337.blib.chat.placeholder.BiPlaceholder;
import org.by1337.blib.chat.placeholder.Placeholder;
import org.by1337.bmenu.menu.Menu;
import org.jetbrains.annotations.Nullable;

public class TakeUnsoldItemProcess extends Placeholder {
    private final Menu menu;
    private final User taker;
    @Nullable
    private final UnsoldItem takingItem;

    public TakeUnsoldItemProcess(Menu menu, User taker, @Nullable UnsoldItem takingItem) {
        this.menu = menu;
        this.taker = taker;
        this.takingItem = takingItem;
        if (takingItem != null) {
            registerPlaceholders(takingItem);
        }
    }

    public TakeUnsoldItemProcess(Menu menu) {
        this.menu = menu;
        this.taker = Main.getStorage().getUserOrCreate(menu.getPlayer());
        if (menu.getLastClickedItem() != null && menu.getLastClickedItem().getData() instanceof UnsoldItem) {
            takingItem = (UnsoldItem) menu.getLastClickedItem().getData();
        } else {
            Main.getMessage().error("isn't unsold item! Last clicked item='%s'", menu.getLastClickedItem());
            takingItem = null;
        }
        if (takingItem != null)
            registerPlaceholders(takingItem);
    }

    public void run() {
        if (takingItem != null) {
            Player player = menu.getViewer();

            TakeUnsoldItemEvent event = new TakeUnsoldItemEvent(taker, takingItem);
            Main.getStorage().validateAndRemoveItem(event);

            if (event.isValid()) {
                ItemStack stack = takingItem.getItemStack();
                String msg = Lang.getMessageOrDefault(
                        "hover_take_unsold",
                        "&#00D4FB▶ &fВы забрали &#9AF5FB%item%&f &#9AF5FBx{amount}&f."
                ).replace("{amount}", String.valueOf(stack.getAmount()));
                ItemHoverUtil.sendHoverItemMessage(player, msg, stack);

                PlayerUtil.giveItems(player, stack);
                Event event1 = new Event(player, EventType.TAKE_UNSOLD_ITEM, new BiPlaceholder(taker, takingItem));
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
        return "TakeUnsoldItemProcess{" +
                "menu=" + menu +
                ", taker=" + taker +
                ", takingItem=" + takingItem +
                '}';
    }
}
