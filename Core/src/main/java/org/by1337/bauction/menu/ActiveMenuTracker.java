package org.by1337.bauction.menu;

import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.api.util.UniqueName;
import org.by1337.bauction.db.kernel.BidItem;
import org.by1337.bauction.db.kernel.SellItem;
import org.by1337.bmenu.menu.Menu;
import org.by1337.bmenu.menu.MenuItem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ActiveMenuTracker {
    private static final Set<Menu> ACTIVE_MENUS = ConcurrentHashMap.newKeySet();

    private ActiveMenuTracker() {
    }

    public static void register(@NotNull Menu menu) {
        ACTIVE_MENUS.add(menu);
    }

    public static void unregister(@NotNull Menu menu) {
        ACTIVE_MENUS.remove(menu);
    }

    public static void closeAll() {
        for (Menu menu : ACTIVE_MENUS.toArray(new Menu[0])) {
            try {
                Player viewer = menu.getViewer();
                if (viewer != null && viewer.isOnline()) {
                    Inventory top = viewer.getOpenInventory().getTopInventory();
                    if (top.equals(menu.getInventory())) {
                        viewer.closeInventory();
                    }
                }
                menu.close();
            } catch (Throwable ignored) {
            }
        }
        ACTIVE_MENUS.clear();
    }

    @NotNull
    public static ItemStack createBoughtBarrier() {
        ItemStack barrier = new ItemStack(Material.BARRIER);
        barrier.editMeta(meta -> meta.displayName(
                Main.getMessage().componentBuilder(Main.getCfg().getBoughtBarrierName())
                        .decoration(TextDecoration.ITALIC, false)
        ));
        return barrier;
    }

    @NotNull
    public static ItemStack createNoMoneyBarrier() {
        ItemStack barrier = new ItemStack(Material.BARRIER);
        barrier.editMeta(meta -> meta.displayName(
                Main.getMessage().componentBuilder(Main.getCfg().getNoMoneyBarrierName())
                        .decoration(TextDecoration.ITALIC, false)
        ));
        return barrier;
    }

    public static void playSoundIfEnabled(@Nullable Player player, @NotNull Sound sound) {
        playSoundIfEnabled(player, sound, 1.0f, 1.0f);
    }

    public static void playSoundIfEnabled(@Nullable Player player, @NotNull Sound sound, float volume, float pitch) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (Main.getStorage() != null && !Main.getStorage().isSoundEnabled(player.getUniqueId())) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            player.playSound(player.getLocation(), sound, volume, pitch);
        } else {
            Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
                if (player.isOnline()) {
                    player.playSound(player.getLocation(), sound, volume, pitch);
                }
            });
        }
    }

    public static void showTemporaryNoMoneyBarrier(@NotNull Menu menu, int slot) {
        if (!Main.getCfg().isNoMoneyBarrierEnabled()) {
            return;
        }
        Inventory inv = menu.getInventory();
        if (inv == null || slot < 0 || slot >= inv.getSize()) {
            return;
        }
        Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
            if (inv.getViewers().isEmpty()) {
                return;
            }
            ItemStack current = inv.getItem(slot);
            if (current == null || current.getType() == Material.BARRIER || current.getType().isAir()) {
                return;
            }
            ItemStack original = current.clone();
            inv.setItem(slot, createNoMoneyBarrier());
            Bukkit.getScheduler().runTaskLater(Main.getInstance(), () -> {
                if (!inv.getViewers().isEmpty()) {
                    ItemStack now = inv.getItem(slot);
                    if (now != null && now.getType() == Material.BARRIER) {
                        inv.setItem(slot, original);
                    }
                }
            }, 20L);
        });
    }

    public static void broadcastSellItemRemoved(@NotNull UniqueName uniqueName) {
        if (Main.getInstance() == null || !Main.getInstance().isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
            ItemStack barrier = createBoughtBarrier();
            for (Menu menu : ACTIVE_MENUS.toArray(new Menu[0])) {
                Inventory inv = menu.getInventory();
                if (inv == null || inv.getViewers().isEmpty()) {
                    continue;
                }
                if (menu instanceof HomeMenu) {
                    for (Map.Entry<Integer, MenuItem> entry : menu.getMatrixView().entrySet()) {
                        if (entry.getValue().getData() instanceof SellItem s && uniqueName.equals(s.getUniqueName())) {
                            inv.setItem(entry.getKey(), barrier.clone());
                        }
                    }
                } else if (menu instanceof ItemsForSaleMenu) {
                    boolean matches = menu.getMatrixView().values().stream()
                            .anyMatch(mi -> mi.getData() instanceof SellItem s && uniqueName.equals(s.getUniqueName()));
                    if (matches) {
                        menu.refresh();
                    }
                }
            }
        });
    }

    public static void broadcastBidItemRemoved(@NotNull UniqueName uniqueName) {
        if (Main.getInstance() == null || !Main.getInstance().isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
            ItemStack barrier = createBoughtBarrier();
            for (Menu menu : ACTIVE_MENUS.toArray(new Menu[0])) {
                Inventory inv = menu.getInventory();
                if (inv == null || inv.getViewers().isEmpty()) {
                    continue;
                }
                if (menu instanceof BidsMenu) {
                    for (Map.Entry<Integer, MenuItem> entry : menu.getMatrixView().entrySet()) {
                        if (entry.getValue().getData() instanceof BidItem b && uniqueName.equals(b.getUniqueName())) {
                            inv.setItem(entry.getKey(), barrier.clone());
                        }
                    }
                } else if (menu instanceof ItemBidsMenu itemBidsMenu) {
                    if (itemBidsMenu.getBidItem() != null && uniqueName.equals(itemBidsMenu.getBidItem().getUniqueName())) {
                        inv.setItem(4, barrier.clone());
                    }
                } else if (menu instanceof BidsForSaleMenu) {
                    boolean matches = menu.getMatrixView().values().stream()
                            .anyMatch(mi -> mi.getData() instanceof BidItem b && uniqueName.equals(b.getUniqueName()));
                    if (matches) {
                        menu.refresh();
                    }
                }
            }
        });
    }

    public static void broadcastBidItemRefreshed(@NotNull UniqueName uniqueName) {
        if (Main.getInstance() == null || !Main.getInstance().isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(Main.getInstance(), () -> {
            for (Menu menu : ACTIVE_MENUS.toArray(new Menu[0])) {
                Inventory inv = menu.getInventory();
                if (inv == null || inv.getViewers().isEmpty()) {
                    continue;
                }
                if (menu instanceof ItemBidsMenu itemBidsMenu) {
                    if (itemBidsMenu.getBidItem() != null && uniqueName.equals(itemBidsMenu.getBidItem().getUniqueName())) {
                        itemBidsMenu.refresh();
                    }
                } else if (menu instanceof BidsMenu) {
                    boolean matches = menu.getMatrixView().values().stream()
                            .anyMatch(mi -> mi.getData() instanceof BidItem b && uniqueName.equals(b.getUniqueName()));
                    if (matches) {
                        menu.refresh();
                    }
                }
            }
        });
    }
}
