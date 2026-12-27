package org.by1337.bauction.util.auction;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.by1337.bauction.db.kernel.SellItem;
import org.by1337.bauction.search.ItemNameUtil;
import org.by1337.blib.BLib;
import org.by1337.blib.configuration.YamlContext;
import org.by1337.blib.nbt.impl.CompoundTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.lang.reflect.Field;
import java.util.*;
import java.util.regex.Pattern;

public class TagUtil {
    private static final Map<String, List<String>> tagAliases = new HashMap<>();
    private static final Pattern COLOR_STRIP_PATTERN = Pattern.compile("(?i)(?:§x(?:§[0-9a-f]){6}|§[0-9a-fk-orx]|&#[0-9a-f]{6}|&[0-9a-fk-orx])");
    private static final NamespacedKey CI_KEY = new NamespacedKey("customitems", "ci-key");
    private static final NamespacedKey TNT_KEY = new NamespacedKey("customtnt", "tnt-key");

    public static void loadAliases(Plugin plugin) {
        tagAliases.clear();

        File file = new File(plugin.getDataFolder().getPath() + "/tagUtil.yml");
        if (!file.exists()) {
            plugin.saveResource("tagUtil.yml", true);
        }
        YamlContext context = new YamlContext(YamlConfiguration.loadConfiguration(file));
        ConfigurationSection tagsSection = context.getHandle().getConfigurationSection("tags");
        if (tagsSection != null) {
            for (String tag : tagsSection.getKeys(false)) {
                List<String> list = context.getList("tags." + tag, String.class);
                String lowerTag = tag.toLowerCase(Locale.ENGLISH);
                list.forEach(str -> tagAliases
                        .computeIfAbsent(str.toLowerCase(Locale.ENGLISH), k -> new ArrayList<>())
                        .add(lowerTag));
            }
        }
    }

    public static String stripColor(@Nullable String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        return COLOR_STRIP_PATTERN.matcher(input).replaceAll("").trim();
    }

    @Nullable
    public static String getHeadTexture(@Nullable SkullMeta skullMeta) {
        if (skullMeta == null) {
            return null;
        }
        // Prefer Paper API (no reflection)
        try {
            PlayerProfile profile = skullMeta.getPlayerProfile();
            if (profile != null) {
                for (ProfileProperty property : profile.getProperties()) {
                    if ("textures".equals(property.getName()) && property.getValue() != null && !property.getValue().isEmpty()) {
                        return property.getValue();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        // Fallback for non-Paper or custom profile fields
        try {
            Field profileField = skullMeta.getClass().getDeclaredField("profile");
            profileField.setAccessible(true);
            Object raw = profileField.get(skullMeta);
            if (raw instanceof GameProfile profile) {
                for (Property property : profile.getProperties().get("textures")) {
                    if ("textures".equals(property.getName()) && property.getValue() != null && !property.getValue().isEmpty()) {
                        return property.getValue();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static HashSet<String> getTags(@NotNull ItemStack itemStack) {
        List<String> list = new ArrayList<>();

        Material material = itemStack.getType();
        list.add(material.name());
        ItemMeta im = itemStack.getItemMeta();
        if (im != null && im.hasCustomModelData()) {
            list.add("custommodeldata:" + im.getCustomModelData());
        }
        itemStack.getEnchantments().forEach((e, i) -> {
            String key = e.getKey().getKey();
            list.add(key);
            list.add(key + ":" + i);
            list.add("enchantment:" + key);
            list.add("enchantment:" + key + ":" + i);
        });
        list.addAll(getTags(material));

        if (im != null) {
            if (im.hasDisplayName()) {
                String cleanName = stripColor(im.getDisplayName());
                if (!cleanName.isEmpty()) {
                    list.add("name:" + cleanName);
                }
            }
            if (im instanceof PotionMeta potionMeta) {
                potionMeta.getCustomEffects().forEach(potionEffect -> {
                    String eff = potionEffect.getType().getName();
                    list.add(eff);
                    list.add(eff + ":" + potionEffect.getAmplifier());
                    list.add("potion:" + eff);
                });
                String baseName = potionMeta.getBasePotionData().getType().name();
                list.add(baseName);
                list.add("basepotion:" + baseName);
                if (potionMeta.getBasePotionData().getType().getEffectType() != null) {
                    String effName = potionMeta.getBasePotionData().getType().getEffectType().getName();
                    list.add(effName);
                    list.add("potion:" + effName);
                    list.add("basepotion:" + effName);
                }
                if (potionMeta.getBasePotionData().isUpgraded()) {
                    list.add(baseName + ":1");
                }
            }
            List<String> pdcTags = parseTags(im.getPersistentDataContainer());
            list.addAll(pdcTags);
            for (String pdcTag : pdcTags) {
                list.add("pdc:" + pdcTag);
            }
            if (im instanceof EnchantmentStorageMeta enchantmentStorageMeta) {
                enchantmentStorageMeta.getStoredEnchants().forEach((e, lvl) -> {
                    String key = e.getKey().getKey();
                    list.add(key);
                    list.add(key + ":" + lvl);
                    list.add("enchantment:" + key);
                    list.add("enchantment:" + key + ":" + lvl);
                });
            }
            if (im instanceof SkullMeta skullMeta) {
                String texture = getHeadTexture(skullMeta);
                if (texture != null && !texture.isEmpty()) {
                    list.add("head:" + texture);
                }
            }
            if (im.isUnbreakable()) {
                list.add("unbreakable");
            }
        }

        list.replaceAll(s -> s.toLowerCase(Locale.ROOT));

        for (String str : list.toArray(new String[0])) {
            List<String> aliases = tagAliases.get(str);
            if (aliases != null) {
                list.addAll(aliases);
            }
        }

        return new HashSet<>(list);
    }

    /**
     * Extracts identifying partial tags for similar-item search (/ah search with held item,
     * /ah sell auto cheapest lookup, middle-click / Q find-analogs).
     */
    @NotNull
    public static HashSet<String> getPartialTags(@Nullable ItemStack item) {
        HashSet<String> tags = new HashSet<>();
        if (item == null || item.getType().isAir()) {
            return tags;
        }
        tags.add(item.getType().name().toLowerCase(Locale.ENGLISH));

        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return tags;
        }

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (pdc.has(CI_KEY, PersistentDataType.STRING)) {
            String ciVal = pdc.get(CI_KEY, PersistentDataType.STRING);
            if (ciVal != null && !ciVal.isEmpty()) {
                tags.add("customitems:ci-key:" + ciVal.toLowerCase(Locale.ROOT));
                return tags;
            }
        }
        if (pdc.has(TNT_KEY, PersistentDataType.STRING)) {
            String tntVal = pdc.get(TNT_KEY, PersistentDataType.STRING);
            if (tntVal != null && !tntVal.isEmpty()) {
                tags.add("customtnt:tnt-key:" + tntVal.toLowerCase(Locale.ROOT));
                return tags;
            }
        }

        if (meta.hasDisplayName()) {
            String cleanName = stripColor(meta.getDisplayName()).toLowerCase(Locale.ROOT);
            if (!cleanName.isEmpty()) {
                tags.add("name:" + cleanName);
            }
        }

        if (meta instanceof SkullMeta skullMeta) {
            String texture = getHeadTexture(skullMeta);
            if (texture != null && !texture.isEmpty()) {
                tags.add("head:" + texture.toLowerCase(Locale.ROOT));
            }
        }

        return tags;
    }

    public static List<String> parseTags(PersistentDataContainer pdc) {
        List<String> list = new ArrayList<>();
        try {
            CompoundTag compound = BLib.getApi().getParseCompoundTag().pdcToCompoundTag(pdc);
            for (String key : compound.getTags().keySet()) {
                Object obj = compound.get(key).getAsObject();
                if (obj != null) {
                    list.add(key + ":" + obj);
                }
            }
        } catch (Throwable ignored) {
            // Fallback using standard Bukkit PDC API if BLib parser fails (e.g. unit tests)
            for (NamespacedKey key : pdc.getKeys()) {
                String prefix = key.getNamespace() + ":" + key.getKey() + ":";
                if (pdc.has(key, PersistentDataType.STRING)) {
                    list.add(prefix + pdc.get(key, PersistentDataType.STRING));
                } else if (pdc.has(key, PersistentDataType.INTEGER)) {
                    list.add(prefix + pdc.get(key, PersistentDataType.INTEGER));
                } else if (pdc.has(key, PersistentDataType.LONG)) {
                    list.add(prefix + pdc.get(key, PersistentDataType.LONG));
                } else if (pdc.has(key, PersistentDataType.DOUBLE)) {
                    list.add(prefix + pdc.get(key, PersistentDataType.DOUBLE));
                } else if (pdc.has(key, PersistentDataType.BYTE)) {
                    list.add(prefix + pdc.get(key, PersistentDataType.BYTE));
                }
            }
        }
        return list;
    }

    public static List<String> getTags(Material material) {
        List<String> list = new ArrayList<>();
        if (material.isFlammable()) list.add(Tags.IS_FLAMMABLE.getTag());
        if (material.isBurnable()) list.add(Tags.IS_BURNABLE.getTag());
        if (material.isFuel()) list.add(Tags.IS_FUEL.getTag());
        if (material.hasGravity()) list.add(Tags.HAS_GRAVITY.getTag());
        if (material.isSolid()) list.add(Tags.IS_SOLID.getTag());
        if (material.isRecord()) list.add(Tags.IS_RECORD.getTag());
        if (material.isEdible()) list.add(Tags.IS_EDIBLE.getTag());
        if (material.isBlock()) list.add(Tags.IS_BLOCK.getTag());
        return list;
    }

    public static boolean matchesCategory(Category category, SellItem sellItem) {
        return category.matches(sellItem);
    }

    public static boolean matchesTags(Category category, @Nullable Set<String> itemTags) {
        if (category.tags().contains("any")) return true;
        if (itemTags == null || itemTags.isEmpty() || category.tags().isEmpty()) {
            return false;
        }
        for (String catTag : category.tags()) {
            if (catTag == null || catTag.isEmpty()) continue;
            if (itemTags.contains(catTag)) {
                return true;
            }
            if (catTag.endsWith("*")) {
                String prefix = catTag.substring(0, catTag.length() - 1);
                for (String itemTag : itemTags) {
                    if (itemTag.startsWith(prefix)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Evaluates OR-combined filter groups where each group is an AND set of required tags.
     */
    public static boolean matchesFilterGroups(
            @Nullable ItemStack itemStack,
            @Nullable Set<String> itemTags,
            @NotNull List<Set<String>> filterGroups
    ) {
        if (filterGroups.isEmpty()) {
            return false;
        }
        Set<String> tags = itemTags != null ? itemTags : Collections.emptySet();
        String lowerDisplayName = "";
        String lowerLocalizedMaterial = "";
        if (itemStack != null && !itemStack.getType().isAir()) {
            ItemMeta meta = itemStack.getItemMeta();
            if (meta != null && meta.hasDisplayName()) {
                lowerDisplayName = stripColor(meta.getDisplayName()).toLowerCase(Locale.ROOT);
            }
            lowerLocalizedMaterial = ItemNameUtil.getLocalizedItemName(itemStack.getType()).toLowerCase(Locale.ROOT);
        }

        for (Set<String> group : filterGroups) {
            if (group.isEmpty()) continue;
            boolean allMatched = true;
            for (String required : group) {
                if (required.startsWith("name_contains:")) {
                    String needle = ItemNameUtil.normalize(required.substring("name_contains:".length()));
                    if (!ItemNameUtil.normalize(lowerDisplayName).contains(needle)
                            && !ItemNameUtil.normalize(lowerLocalizedMaterial).contains(needle)) {
                        allMatched = false;
                        break;
                    }
                } else if (required.endsWith("*")) {
                    String prefix = required.substring(0, required.length() - 1);
                    boolean found = false;
                    for (String t : tags) {
                        if (t.startsWith(prefix)) {
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        allMatched = false;
                        break;
                    }
                } else if (!tags.contains(required)) {
                    // Fallback prefix match for tags ending with ':' (like "pdc:key:" or "enchantment:sharpness:")
                    if (required.endsWith(":")) {
                        boolean found = false;
                        for (String t : tags) {
                            if (t.startsWith(required)) {
                                found = true;
                                break;
                            }
                        }
                        if (!found) {
                            allMatched = false;
                            break;
                        }
                    } else {
                        allMatched = false;
                        break;
                    }
                }
            }
            if (allMatched) {
                return true;
            }
        }
        return false;
    }

    public enum Tags {
        IS_FLAMMABLE("is_flammable"),
        IS_BURNABLE("is_burnable"),
        IS_FUEL("is_fuel"),
        HAS_GRAVITY("has_gravity"),
        IS_SOLID("is_solid"),
        IS_RECORD("is_record"),
        IS_EDIBLE("is_edible"),
        IS_BLOCK("is_block"),
        IS_TOOL("is_tool"),
        IS_ARMOR("is_armor"),
        IS_WEAPON("is_weapon"),
        IS_SPAWN_AGG("is_spawn_agg");

        private final String tag;

        Tags(String tag) {
            this.tag = tag;
        }

        public String getTag() {
            return tag;
        }
    }
}
