package org.by1337.bauction.util.common;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.ShulkerBox;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.util.EnumSet;

public class ItemUtil {
    private static final EnumSet<Material> SHULKERS;
    private static final NamespacedKey BACKPACK_CONTENTS_KEY = new NamespacedKey("hotminecustomitems", "storage-contents");

    public static boolean isShulker(@Nullable ItemStack itemStack) {
        return itemStack != null && isShulker(itemStack.getType());
    }

    public static boolean isShulker(@Nullable Material material) {
        return material != null && SHULKERS.contains(material);
    }

    public static boolean isNonEmptyShulker(@Nullable ItemStack itemStack) {
        if (!isShulker(itemStack)) {
            return false;
        }
        ItemMeta meta = itemStack.getItemMeta();
        if (meta instanceof BlockStateMeta blockStateMeta) {
            BlockState state = blockStateMeta.getBlockState();
            if (state instanceof ShulkerBox shulkerBox) {
                for (ItemStack content : shulkerBox.getInventory().getContents()) {
                    if (content != null && !content.getType().isAir()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean isNonEmptyBackpack(@Nullable ItemStack itemStack) {
        if (itemStack == null || itemStack.getType().isAir()) {
            return false;
        }
        ItemMeta meta = itemStack.getItemMeta();
        if (meta == null) {
            return false;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (!pdc.has(BACKPACK_CONTENTS_KEY, PersistentDataType.BYTE_ARRAY)) {
            return false;
        }
        byte[] bytes = pdc.get(BACKPACK_CONTENTS_KEY, PersistentDataType.BYTE_ARRAY);
        if (bytes == null || bytes.length == 0) {
            return false;
        }
        try (BukkitObjectInputStream ois = new BukkitObjectInputStream(new ByteArrayInputStream(bytes))) {
            int size = ois.readInt();
            for (int i = 0; i < size; i++) {
                Object obj = ois.readObject();
                if (obj instanceof ItemStack content && !content.getType().isAir()) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // If backpack PDC cannot be parsed safely, treat as non-empty to prevent item loss/dupes
            return true;
        }
        return false;
    }

    public static boolean hasStoredItems(@Nullable ItemStack itemStack) {
        return isNonEmptyShulker(itemStack) || isNonEmptyBackpack(itemStack);
    }

    static {
        SHULKERS = EnumSet.noneOf(Material.class);
        for (Material value : Material.values()) {
            if (value.isBlock() && value.name().endsWith("SHULKER_BOX")) {
                SHULKERS.add(value);
            }
        }
    }
}
