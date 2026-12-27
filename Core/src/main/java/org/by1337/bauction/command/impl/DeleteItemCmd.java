package org.by1337.bauction.command.impl;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.kernel.Bid;
import org.by1337.bauction.db.kernel.BidItem;
import org.by1337.bauction.db.kernel.SellItem;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.menu.ActiveMenuTracker;
import org.by1337.bauction.util.id.CUniqueName;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.CommandException;
import org.by1337.blib.command.argument.ArgumentMap;
import org.by1337.blib.command.argument.ArgumentString;
import org.by1337.blib.command.requires.RequiresPermission;

public class DeleteItemCmd extends Command<CommandSender> {
    private final boolean bids;

    public DeleteItemCmd(String command, boolean bids) {
        super(command);
        this.bids = bids;
        requires(new RequiresPermission<>("bauc.admin"));
        argument(new ArgumentString<>("id"));
        executor(this::execute);
    }

    private void execute(CommandSender sender, ArgumentMap<String, Object> args) throws CommandException {
        String id = (String) args.getOrThrow("id", "&#FB2222▶ &fУкажите ID лота.");
        CUniqueName key = new CUniqueName(id);
        if (bids) {
            BidItem bidItem = Main.getStorage().getBidItem(key);
            if (bidItem == null) {
                Main.getMessage().sendMsg(sender, Lang.getMessage("item_not_found"));
                return;
            }
            // Refund highest bidder before deleting lot so no coins are lost
            Bid highest = Main.getStorage().getHighestBid(key);
            Main.getStorage().removeBidItem(key);
            ActiveMenuTracker.broadcastBidItemRemoved(key);
            if (highest != null) {
                Main.getEcon().depositPlayer(Bukkit.getOfflinePlayer(highest.getBidderUuid()), highest.getPrice());
            }
            Main.getMessage().sendMsg(sender, "&#00D4FB▶ &fЛот со ставок &#9AF5FB" + id + " &fуспешно удалён.");
        } else {
            SellItem sellItem = Main.getStorage().getSellItem(key);
            if (sellItem == null) {
                Main.getMessage().sendMsg(sender, Lang.getMessage("item_not_found"));
                return;
            }
            Main.getStorage().removeSellItem(key);
            ActiveMenuTracker.broadcastSellItemRemoved(key);
            Main.getMessage().sendMsg(sender, "&#00D4FB▶ &fЛот &#9AF5FB" + id + " &fуспешно удалён.");
        }
    }
}
