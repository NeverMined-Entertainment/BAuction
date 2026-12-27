package org.by1337.bauction.command.impl;

import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.event.SellItemEvent;
import org.by1337.bauction.db.kernel.BidItem;
import org.by1337.bauction.db.kernel.SellItem;
import org.by1337.bauction.db.kernel.User;
import org.by1337.bauction.event.Event;
import org.by1337.bauction.event.EventType;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.menu.ActiveMenuTracker;
import org.by1337.bauction.util.auction.TagUtil;
import org.by1337.bauction.util.common.ItemHoverUtil;
import org.by1337.bauction.util.common.ItemUtil;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.blib.chat.placeholder.BiPlaceholder;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.CommandException;
import org.by1337.blib.command.argument.ArgumentMap;
import org.by1337.blib.command.argument.ArgumentStrings;
import org.by1337.blib.command.requires.RequiresPermission;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class SellCmd extends Command<CommandSender> {

    private static final Map<UUID, AutoSellPending> PENDING_AUTO_SELLS = new ConcurrentHashMap<>();

    private record AutoSellPending(double priceForOne, ItemStack itemSnapshot, boolean onlyFull, long expiresAt) {
    }

    public SellCmd(String command) {
        super(command);
        requires(new RequiresPermission<>("bauc.sell"));
        requires(sender -> sender instanceof Player);
        argument(new ArgumentStrings<>("raw"));
        executor(this::execute);
    }

    private void execute(CommandSender sender, ArgumentMap<String, Object> args) throws CommandException {
        Player player = (Player) sender;
        String raw = (String) args.get("raw");
        if (raw == null || raw.isBlank()) {
            HelpCmd.sendHelp(player);
            return;
        }
        String[] parts = raw.trim().split("\\s+");
        if (parts.length == 0) {
            HelpCmd.sendHelp(player);
            return;
        }

        // /ah sell auto [full | confirm]
        if (parts[0].equalsIgnoreCase("auto")) {
            handleAutoSell(player, parts);
            return;
        }

        long price = NumberUtil.parsePrice(parts[0]);
        if (price <= 0) {
            HelpCmd.sendHelp(player);
            return;
        }

        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault("cannot_trade_air", "&#FB2222▶ &fДля продажи товара &#FB2222возьмите предмет &fв главную руку."));
            return;
        }
        ItemStack itemStack = hand.clone();
        if (!validateCommonItemRules(player, itemStack)) {
            return;
        }

        boolean isFullFlag = parts.length >= 2 && parts[1].equalsIgnoreCase("full");

        // /ah sell <startPrice> <stepPrice> [time]  -> BIDS MODE
        if (!isFullFlag && parts.length >= 2) {
            if (!Main.getCfg().isEnableBids()) {
                HelpCmd.sendHelp(player);
                return;
            }
            long step = NumberUtil.parsePrice(parts[1]);
            if (step <= 0) {
                HelpCmd.sendHelp(player);
                return;
            }
            handleBidsSell(player, itemStack, price, step, parts.length >= 3 ? parts[2] : null);
            return;
        }

        // /ah sell <price> [full] -> MARKET MODE
        handleMarketSell(player, itemStack, price, isFullFlag);
    }

    private void handleAutoSell(Player player, String[] parts) {
        if (!Main.getCfg().isAutoSellEnabled()) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault("auto_sell_disabled", "&#FB2222▶ &fАвтовыставление отключено."));
            return;
        }
        if (!hasAutoSellPermission(player)) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault(
                    "auto_sell_no_permission",
                    "&#FB2222▶ &fКоманда &#00D4FB/ah sell auto &fдоступна только с подпиской &#FEA900Premium&f!"
            ));
            ActiveMenuTracker.playSoundIfEnabled(player, Sound.ENTITY_VINDICATOR_AMBIENT);
            return;
        }

        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault("cannot_trade_air", "&#FB2222▶ &fДля продажи товара &#FB2222возьмите предмет &fв главную руку."));
            return;
        }
        ItemStack itemStack = hand.clone();
        if (!validateCommonItemRules(player, itemStack)) {
            return;
        }

        boolean isConfirm = parts.length >= 2 && parts[1].equalsIgnoreCase("confirm");
        boolean isFull = parts.length >= 2 && parts[1].equalsIgnoreCase("full");

        double cheapestUnit = Main.getStorage().findCheapestUnitPrice(itemStack, Main.getCfg().getAutoSellDefaultPrice());
        long unitPrice = Math.max(1L, Math.round(cheapestUnit));
        int amount = itemStack.getAmount();
        long fullPrice = unitPrice * amount;

        if (isConfirm) {
            AutoSellPending pending = PENDING_AUTO_SELLS.get(player.getUniqueId());
            if (pending == null || System.currentTimeMillis() > pending.expiresAt()) {
                PENDING_AUTO_SELLS.remove(player.getUniqueId());
                sendAutoSellPrompt(player, itemStack, unitPrice, fullPrice, false);
                return;
            }
            if (!pending.itemSnapshot().isSimilar(itemStack)) {
                PENDING_AUTO_SELLS.remove(player.getUniqueId());
                sendAutoSellPrompt(player, itemStack, unitPrice, fullPrice, pending.onlyFull());
                return;
            }
            PENDING_AUTO_SELLS.remove(player.getUniqueId());
            long confirmUnit = Math.max(1L, Math.round(pending.priceForOne()));
            long confirmFull = confirmUnit * amount;
            handleMarketSell(player, itemStack, confirmFull, pending.onlyFull());
            return;
        }

        sendAutoSellPrompt(player, itemStack, unitPrice, fullPrice, isFull);
    }

    private void sendAutoSellPrompt(Player player, ItemStack itemStack, long unitPrice, long fullPrice, boolean onlyFull) {
        PENDING_AUTO_SELLS.put(
                player.getUniqueId(),
                new AutoSellPending(unitPrice, itemStack.clone(), onlyFull, System.currentTimeMillis() + Main.getCfg().getAutoSellConfirmTimeoutMs())
        );
        String msg = Lang.getMessageOrDefault(
                "auto_sell_confirm",
                "&#00D4FB▶ &fВведите &#00D4FB/ah sell auto confirm&f, чтобы подтвердить продажу %item% &#9AF5FBx{amount}&f. Полная цена: &#FBA800{full_price}&f, за 1 шт.: &#FBA800{unit_price}"
        )
                .replace("{amount}", String.valueOf(itemStack.getAmount()))
                .replace("{full_price}", NumberUtil.formatPrice(fullPrice))
                .replace("{unit_price}", NumberUtil.formatPrice(unitPrice));
        ItemHoverUtil.sendHoverItemMessage(player, msg, itemStack);
    }

    private void handleMarketSell(Player player, ItemStack itemStack, long price, boolean onlyFull) {
        if (price < Main.getCfg().getOfferMinPrice() || price > Main.getCfg().getOfferMaxPrice()) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault(
                    "price_out_of_bounds",
                    "&#FB2222▶ &fЦена должна быть от &#FB2222{min} &fдо &#FB2222{max}&f."
            )
                    .replace("{min}", NumberUtil.formatPrice(Main.getCfg().getOfferMinPrice()))
                    .replace("{max}", NumberUtil.formatPrice(Main.getCfg().getOfferMaxPrice())));
            return;
        }

        boolean saleByThePiece = !onlyFull && Main.getCfg().isAllowBuyCount();
        User user = Main.getStorage().getUserOrCreate(player);
        SellItem sellItem = new SellItem(player, itemStack, price, Main.getCfg().getDefaultSellTime() + user.getExternalSellTime(), saleByThePiece);

        SellItemEvent event = new SellItemEvent(user, sellItem);
        Main.getStorage().validateAndAddItem(event);
        if (event.isValid()) {
            player.getInventory().setItemInMainHand(null);
            String msg = Lang.getMessageOrDefault(
                    "hover_sell_market",
                    "&#00D4FB▶ &fВы успешно выставили на продажу &#9AF5FB%item%&f &#9AF5FBx{amount}"
            )
                    .replace("{amount}", String.valueOf(itemStack.getAmount()))
                    .replace("{price}", NumberUtil.formatPrice(sellItem.getPriceForOne()))
                    .replace("{full_price}", NumberUtil.formatPrice(sellItem.getPrice()));
            ItemHoverUtil.sendHoverItemMessage(player, msg, itemStack);

            Event event1 = new Event(player, EventType.SELL_ITEM, new BiPlaceholder(sellItem, user));
            Main.getEventManager().onEvent(event1);
        } else {
            Main.getMessage().sendMsg(player, String.valueOf(event.getReason()));
        }
    }

    private void handleBidsSell(Player player, ItemStack itemStack, long startPrice, long step, @Nullable String rawTime) {
        if (startPrice < Main.getCfg().getOfferMinPrice() || startPrice > Main.getCfg().getOfferMaxPrice()) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault(
                    "price_out_of_bounds",
                    "&#FB2222▶ &fЦена должна быть от &#FB2222{min} &fдо &#FB2222{max}&f."
            )
                    .replace("{min}", NumberUtil.formatPrice(Main.getCfg().getOfferMinPrice()))
                    .replace("{max}", NumberUtil.formatPrice(Main.getCfg().getOfferMaxPrice())));
            return;
        }

        double maxAllowedStep = startPrice * Main.getCfg().getBidsStepPercent();
        if (step > maxAllowedStep) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault(
                    "bids_step_limit",
                    "&#FB2222▶ &fЦена шага не должна превышать 10% от начальной суммы"
            ));
            return;
        }

        long durationSeconds = rawTime != null ? NumberUtil.parseTimeToSeconds(rawTime) : Main.getCfg().getBidsDefaultTimeSeconds();
        if (durationSeconds <= 0) {
            HelpCmd.sendHelp(player);
            return;
        }
        if (durationSeconds < Main.getCfg().getBidsMinTimeSeconds() || durationSeconds > Main.getCfg().getBidsMaxTimeSeconds()) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault(
                    "bids_time_limit",
                    "&#FB2222▶ &fВремя продажи предмета должно находиться в пределах &#FB22225мин...1д.&f."
            ));
            return;
        }

        User user = Main.getStorage().getUserOrCreate(player);
        BidItem bidItem = new BidItem(player, itemStack, startPrice, step, durationSeconds * 1000L);
        String error = Main.getStorage().validateAndAddBidItem(user, bidItem);
        if (error != null) {
            Main.getMessage().sendMsg(player, error);
            return;
        }

        player.getInventory().setItemInMainHand(null);
        String msg = Lang.getMessageOrDefault(
                "hover_sell_bids",
                "&#00D4FB▶ &fВы успешно выставили на ставки &#9AF5FB%item%&f &#9AF5FBx{amount}"
        ).replace("{amount}", String.valueOf(itemStack.getAmount()));
        ItemHoverUtil.sendHoverItemMessage(player, msg, itemStack);
        ActiveMenuTracker.playSoundIfEnabled(player, Sound.UI_BUTTON_CLICK);
    }

    private boolean validateCommonItemRules(Player player, ItemStack itemStack) {
        if (Main.getCfg().isSellOnlyEmptyShulkers() && ItemUtil.hasStoredItems(itemStack)) {
            Main.getMessage().sendMsg(player, Lang.getMessageOrDefault(
                    "not_empty_shulker",
                    "&#00D5FB▶ &#D2D7D8Нельзя продавать шалкер или рюкзак с предметами."
            ));
            return false;
        }
        Set<String> tags = TagUtil.getTags(itemStack);
        for (String tag : tags) {
            if (Main.getBlackList().contains(tag)) {
                String msg = Lang.getMessage("item-in-black-list")
                        .replace("{item_name}", ItemHoverUtil.getItemDisplayLegacy(itemStack));
                Main.getMessage().sendMsg(player, msg);
                return false;
            }
        }
        return true;
    }

    public static boolean hasAutoSellPermission(Player player) {
        if (player.isOp() || player.hasPermission("bauc.*") || player.hasPermission("bauc.admin")) {
            return true;
        }
        for (String perm : Main.getCfg().getAutoSellPermissions()) {
            if (player.hasPermission(perm)) {
                return true;
            }
        }
        return false;
    }

    public static List<String> getTabCompletions(CommandSender sender, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 2) {
            String cur = args[1].toLowerCase(Locale.ROOT);
            if ("auto".startsWith(cur)) {
                out.add("auto");
            }
            if (cur.matches("\\d+(?:\\.\\d+)?")) {
                out.add(cur + "k");
                out.add(cur + "kk");
                out.add(cur + "m");
            }
        } else if (args.length == 3) {
            if (args[1].equalsIgnoreCase("auto")) {
                String cur = args[2].toLowerCase(Locale.ROOT);
                if ("full".startsWith(cur)) out.add("full");
                if (sender instanceof Player p && PENDING_AUTO_SELLS.containsKey(p.getUniqueId())) {
                    if ("confirm".startsWith(cur)) out.add("confirm");
                }
            } else {
                String cur = args[2].toLowerCase(Locale.ROOT);
                if ("full".startsWith(cur)) out.add("full");
                if (cur.matches("\\d+(?:\\.\\d+)?")) {
                    out.add(cur + "k");
                    out.add(cur + "kk");
                    out.add(cur + "m");
                }
            }
        } else if (args.length == 4 && !args[1].equalsIgnoreCase("auto") && !args[2].equalsIgnoreCase("full")) {
            String cur = args[3].toLowerCase(Locale.ROOT);
            for (String opt : List.of("5m", "30m", "1h", "6h", "12h", "1d")) {
                if (opt.startsWith(cur)) out.add(opt);
            }
        }
        return out;
    }
}
