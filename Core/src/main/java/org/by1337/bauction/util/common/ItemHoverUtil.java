package org.by1337.bauction.util.common;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.by1337.bauction.Main;
import org.by1337.bauction.search.ItemNameUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;

public final class ItemHoverUtil {
    private static volatile boolean nbtInitDone = false;
    private static MethodHandle asNmsCopyHandle;
    private static MethodHandle getTagHandle;

    private ItemHoverUtil() {
    }

    private static void initNbtHandles() {
        if (nbtInitDone) {
            return;
        }
        synchronized (ItemHoverUtil.class) {
            if (nbtInitDone) {
                return;
            }
            try {
                String serverPkg = Bukkit.getServer().getClass().getPackage().getName();
                Class<?> craftItemStack = Class.forName(serverPkg + ".inventory.CraftItemStack");
                Method asNmsCopy = craftItemStack.getMethod("asNMSCopy", ItemStack.class);
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                asNmsCopyHandle = lookup.unreflect(asNmsCopy);

                Class<?> nmsItemClass = asNmsCopy.getReturnType();
                Method getTag = nmsItemClass.getMethod("getTag");
                getTagHandle = lookup.unreflect(getTag);
            } catch (Throwable ignored) {
                asNmsCopyHandle = null;
                getTagHandle = null;
            } finally {
                nbtInitDone = true;
            }
        }
    }

    @NotNull
    public static String getNbtString(@Nullable ItemStack itemStack) {
        if (itemStack == null || itemStack.getType().isAir()) {
            return "{}";
        }
        initNbtHandles();
        if (asNmsCopyHandle == null || getTagHandle == null) {
            return "{}";
        }
        try {
            Object nmsItem = asNmsCopyHandle.invoke(itemStack);
            if (nmsItem == null) {
                return "{}";
            }
            Object tag = getTagHandle.invoke(nmsItem);
            return tag == null ? "{}" : tag.toString();
        } catch (Throwable ignored) {
            return "{}";
        }
    }

    @NotNull
    public static Component getItemDisplayComponent(@NotNull ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            Component comp = meta.displayName();
            if (comp != null) {
                return comp;
            }
            return LegacyComponentSerializer.legacySection().deserialize(meta.getDisplayName());
        }
        return Component.text("[" + ItemNameUtil.getLocalizedItemName(item.getType()) + "]");
    }

    @NotNull
    public static String getItemDisplayLegacy(@NotNull ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            return meta.getDisplayName();
        }
        return "[" + ItemNameUtil.getLocalizedItemName(item.getType()) + "]";
    }

    public static void sendHoverItemMessage(@NotNull Player player, @NotNull String template, @Nullable ItemStack hoverItem) {
        if (hoverItem == null || hoverItem.getType().isAir() || !template.contains("%item%")) {
            Main.getMessage().sendMsg(player, template);
            return;
        }
        String[] parts = template.split("%item%", 2);
        Component prefix = Main.getMessage().componentBuilder(parts[0]);
        Component suffix = parts.length > 1 ? Main.getMessage().componentBuilder(parts[1]) : Component.empty();

        String nbt = getNbtString(hoverItem);
        HoverEvent<HoverEvent.ShowItem> hoverEvent = HoverEvent.showItem(
                Key.key(hoverItem.getType().getKey().toString()),
                Math.max(1, hoverItem.getAmount()),
                BinaryTagHolder.of(nbt.isEmpty() ? "{}" : nbt)
        );

        Component itemComp = getItemDisplayComponent(hoverItem).hoverEvent(hoverEvent);
        Component full = Component.empty().append(prefix).append(itemComp).append(suffix);
        player.sendMessage(full);
    }
}
