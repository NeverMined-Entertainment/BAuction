package org.by1337.bauction.command.impl;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.by1337.bauction.Main;
import org.by1337.bauction.lang.Lang;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.argument.ArgumentMap;
import org.by1337.blib.command.requires.RequiresPermission;

public class SoundCmd extends Command<CommandSender> {
    public SoundCmd(String command) {
        super(command);
        requires(new RequiresPermission<>("bauc.use"));
        requires(sender -> sender instanceof Player);
        executor(this::execute);
    }

    private void execute(CommandSender sender, ArgumentMap<String, Object> args) {
        Player player = (Player) sender;
        boolean enabled = Main.getStorage().toggleSound(player.getUniqueId());
        if (enabled) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault("sound_on", "&#00D5FB▶ &fЗвуки &#05F700включены&f."));
        } else {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault("sound_off", "&#00D5FB▶ &fЗвуки &#FB2222выключены&f."));
        }
    }
}
