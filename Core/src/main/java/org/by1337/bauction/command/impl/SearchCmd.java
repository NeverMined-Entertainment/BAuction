package org.by1337.bauction.command.impl;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.kernel.PlayerPrefs;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.menu.BidsMenu;
import org.by1337.bauction.menu.HomeMenu;
import org.by1337.bauction.search.ItemNameUtil;
import org.by1337.bauction.util.auction.Category;
import org.by1337.bauction.util.auction.TagUtil;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.CommandException;
import org.by1337.blib.command.argument.ArgumentMap;
import org.by1337.blib.command.argument.ArgumentStrings;
import org.by1337.blib.command.requires.RequiresPermission;
import org.by1337.bmenu.menu.MenuLoader;

import java.util.*;

public class SearchCmd extends Command<CommandSender> {
    private final MenuLoader menuLoader;
    private final String homeMenuId;

    public SearchCmd(String command, MenuLoader menuLoader, String homeMenuId) {
        super(command);
        this.menuLoader = menuLoader;
        this.homeMenuId = homeMenuId;
        requires(new RequiresPermission<>("bauc.search"));
        requires(sender -> sender instanceof Player);
        argument(new ArgumentStrings<>("tags"));
        executor(this::execute);
    }

    private void execute(CommandSender sender, ArgumentMap<String, Object> args) throws CommandException {
        Player player = (Player) sender;
        String rawQuery = (String) args.get("tags");

        List<Set<String>> filterGroups;
        if (rawQuery == null || rawQuery.isBlank()) {
            // Search by item in main hand (or off hand), matching HolyWorld / LiteAuction
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand.getType().isAir()) {
                hand = player.getInventory().getItemInOffHand();
            }
            if (hand.getType().isAir()) {
                Main.getMessage().sendMsg(player, Lang.getMessageOrDefault(
                        "air_search",
                        "&#FB2222▶ &fПо вашему запросу не найдено ни одного фильтра."
                ));
                return;
            }
            filterGroups = List.of(TagUtil.getPartialTags(hand));
        } else {
            filterGroups = ItemNameUtil.resolveSearchFilterGroups(rawQuery);
            if (filterGroups.isEmpty()) {
                Main.getMessage().sendMsg(player, Lang.getMessageOrDefault(
                        "air_search",
                        "&#FB2222▶ &fПо вашему запросу не найдено ни одного фильтра."
                ));
                return;
            }
        }

        Category custom = Main.getCfg().getSorting().getAs("special.search", Category.class);
        custom.setSoft(true);
        custom.setSearchFilterGroups(filterGroups);

        PlayerPrefs prefs = Main.getStorage().getOrCreatePlayerPrefs(player.getUniqueId());
        if (Main.getCfg().isEnableBids() && PlayerPrefs.MODE_BIDS.equalsIgnoreCase(prefs.getMode())) {
            var bidsSetting = menuLoader.getMenu(Main.getCfg().getBidsMenu());
            if (bidsSetting != null) {
                var m = bidsSetting.create(player, null);
                if (m instanceof BidsMenu bidsMenu) {
                    bidsMenu.setCustom(custom);
                    bidsMenu.getCategories().add(custom);
                    Collections.sort(bidsMenu.getCategories());
                    bidsMenu.getCategories().current = bidsMenu.getCategories().indexOf(custom);
                }
                m.open();
                return;
            }
        }

        var menu = menuLoader.getMenu(homeMenuId);
        Objects.requireNonNull(menu, "Menu " + homeMenuId + " not found!");
        var m = menu.create(player, null);

        if (m instanceof HomeMenu homeMenu) {
            homeMenu.setCustom(custom);
            homeMenu.getCategories().add(custom);
            Collections.sort(homeMenu.getCategories());
            homeMenu.getCategories().current = homeMenu.getCategories().indexOf(custom);
        }
        m.open();
    }
}
