package org.by1337.bauction.command.impl;

import org.bukkit.command.CommandSender;
import org.by1337.bauction.Main;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.argument.ArgumentMap;
import org.by1337.blib.command.requires.RequiresPermission;

import java.util.List;

public class HelpCmd extends Command<CommandSender> {
    private static final List<String> DEFAULT_HELP = List.of(
            " &#00D4FBПомощь по системе аукциона:",
            "",
            " &#00D4FB&n▍&#00D4FB /ah &f— открыть меню аукциона",
            " &#00D4FB&n▍&#00D4FB /ah sell <цена> &f— выставить товар на Рынок",
            " &#00D4FB&n▍&#00D4FB /ah sell <цена> full &f— выставить товар (весь лот)",
            " &#00D4FB&n▍&#00D4FB /ah sell <цена> <шаг> [время] &f— выставить товар (Ставки)",
            " &#00D4FB&n▍&#00D4FB /ah sell auto &f— продать товар (рыночная цена, Premium)",
            " &#00D4FB&n▍&#00D4FB /ah search [название] &f— найти предметы на аукционе",
            " &#00D4FB&n▍&#00D4FB /ah player <никнейм> &f— все товары игрока",
            " &#00D4FB&n▍&#00D4FB /ah hist &f— история продаж",
            " &#00D4FB▍&#00D4FB /ah sound &f— переключить слышимость звуков аукциона",
            ""
    );

    public HelpCmd(String command) {
        super(command);
        requires(new RequiresPermission<>("bauc.use"));
        executor((sender, args) -> sendHelp(sender));
    }

    public static void sendHelp(CommandSender sender) {
        List<String> lines = Main.getCfg().getMessage().getList("usage-message", String.class, DEFAULT_HELP);
        if (lines.isEmpty()) {
            lines = DEFAULT_HELP;
        }
        for (String line : lines) {
            Main.getMessage().sendMsg(sender, line);
        }
    }
}
