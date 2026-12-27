package org.by1337.bauction.menu;

import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.by1337.bauction.Main;
import org.by1337.bauction.db.kernel.BidItem;
import org.by1337.bauction.db.kernel.User;
import org.by1337.blib.command.Command;
import org.by1337.blib.command.CommandException;
import org.by1337.bmenu.menu.*;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

public class BidsForSaleMenu extends Menu {
    private static final Command<BidsForSaleMenu> CMD;
    protected int currentPage = 0;
    protected int maxPage = 0;
    protected User user;
    private final Cache cache;
    private final List<BidItem> bidItems = new ArrayList<>();

    public BidsForSaleMenu(MenuSetting setting, Player player, @Nullable Menu previousMenu, MenuLoader menuLoader) {
        super(setting, player, previousMenu, menuLoader);
        if (setting.getCache() instanceof Cache c) {
            this.cache = c;
        } else {
            this.cache = new Cache();
            setting.setCache(this.cache);
        }
        user = Main.getStorage().getUserOrCreate(viewer);
        registerPlaceholder("{max_page}", () -> maxPage == 0 ? 1 : maxPage);
        registerPlaceholder("{current_page}", () -> currentPage + 1);
        registerPlaceholders(user);
    }

    @Override
    protected void generate() {
        bidItems.clear();
        Main.getStorage().forEachBidItemsByUser(bidItems::add, user.getUuid());
        bidItems.sort(Comparator.comparingLong(BidItem::getCreateTime).reversed());

        maxPage = (int) Math.ceil((double) bidItems.size() / cache.getSlots().size());
        if (currentPage >= maxPage) {
            currentPage = Math.max(0, maxPage - 1);
        }
        if (bidItems.isEmpty()) {
            maxPage = 0;
        }

        Iterator<Integer> slotsIterator = cache.getSlots().listIterator();
        customItems.clear();
        for (int x = currentPage * cache.getSlots().size(); x < bidItems.size(); x++) {
            BidItem item = bidItems.get(x);
            if (!slotsIterator.hasNext()) {
                break;
            }
            int slot = slotsIterator.next();
            MenuItem menuItem = cache.getItem().build(this, item.getItemStack(), item);
            menuItem.getItemStack().setAmount(item.getAmount());
            menuItem.setData(item);
            menuItem.setSlots(new int[]{slot});
            customItems.add(menuItem);
        }
    }

    @Override
    protected boolean runCommand(String[] cmd) throws CommandException {
        if (CMD.getSubcommands().containsKey(cmd[0])) {
            CMD.process(this, cmd);
            return true;
        }
        return false;
    }

    static {
        CMD = new Command<>("root");
        CMD.addSubCommand(new Command<BidsForSaleMenu>("[NEXT_PAGE]").executor((m, a) -> {
            if (m.currentPage < m.maxPage - 1) {
                m.currentPage++;
                ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.ENTITY_EGG_THROW);
                m.refresh();
            }
        }));
        CMD.addSubCommand(new Command<BidsForSaleMenu>("[PREVIOUS_PAGE]").executor((m, a) -> {
            if (m.currentPage > 0) {
                m.currentPage--;
                ActiveMenuTracker.playSoundIfEnabled(m.viewer, Sound.ENTITY_EGG_THROW);
                m.refresh();
            }
        }));
    }

    private class Cache {
        private List<Integer> slots;
        private MenuItemBuilder item;

        public List<Integer> getSlots() {
            if (slots == null) {
                slots = MenuFactory.getSlots(setting.getContext().getList("items-slots", String.class));
            }
            return slots;
        }

        public MenuItemBuilder getItem() {
            if (item == null) {
                item = setting.getContext().getAs("item", MenuItemBuilder.class);
            }
            return item;
        }
    }
}
