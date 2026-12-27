package org.by1337.bauction.command.impl;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.kernel.HistoryItem;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.util.common.ItemHoverUtil;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.argument.ArgumentMap;
import org.by1337.blib.command.requires.RequiresPermission;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

public class HistoryCmd extends Command<CommandSender> {
    private static final SimpleDateFormat DATE_FORMAT = new SimpleDateFormat("dd.MM HH:mm");

    public HistoryCmd(String command) {
        super(command);
        requires(new RequiresPermission<>("bauc.use"));
        requires(sender -> sender instanceof Player);
        executor(this::execute);
    }

    private void execute(CommandSender sender, ArgumentMap<String, Object> args) {
        Player player = (Player) sender;
        List<HistoryItem> list = Main.getStorage().getPlayerHistory(player.getUniqueId(), false);
        if (list.isEmpty()) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault("history_empty", "&#00D4FB▶ &fИстория ваших продаж пока пуста."));
            return;
        }
        String tpl = Lang.getMessageOrDefault(
                "history_entry",
                "&7[{datetime}] &#00CDF2{buyer} &#FCFCFCкупил у вас &#9AF6FC%item% x{amount} &#FCFCFCза &#FCC700{price}"
        );
        int limit = Math.min(20, list.size());
        for (int i = 0; i < limit; i++) {
            HistoryItem h = list.get(i);
            String dt;
            synchronized (DATE_FORMAT) {
                dt = DATE_FORMAT.format(new Date(h.getTimestamp()));
            }
            String line = tpl
                    .replace("{datetime}", dt)
                    .replace("{buyer}", h.getBuyerName())
                    .replace("{amount}", String.valueOf(h.getAmount()))
                    .replace("{price}", NumberUtil.formatPrice(h.getTotalPrice()));
            ItemHoverUtil.sendHoverItemMessage(player, line, h.getItemStack());
        }
    }
}
