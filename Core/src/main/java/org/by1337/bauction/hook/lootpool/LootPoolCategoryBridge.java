package org.by1337.bauction.hook.lootpool;

import me.wyne.lootpool.api.Loot;
import me.wyne.lootpool.api.LootPool;
import me.wyne.lootpool.api.LootPoolApi;
import me.wyne.lootpool.api.LootPoolProvider;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.by1337.bauction.Main;
import org.by1337.bauction.util.auction.Category;
import org.by1337.bauction.util.auction.TagUtil;
import org.by1337.blib.util.NameKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

public final class LootPoolCategoryBridge {
    private static final NamespacedKey CI_KEY = new NamespacedKey("customitems", "ci-key");
    private static final NamespacedKey TNT_KEY = new NamespacedKey("customtnt", "tnt-key");

    private LootPoolCategoryBridge() {
    }

    public static boolean isAvailable() {
        if (Bukkit.getServer() == null || !Bukkit.getPluginManager().isPluginEnabled("LootPool")) {
            return false;
        }
        try {
            return LootPoolApi.getProvider() != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Nullable
    private static LootPoolProvider getProvider() {
        if (!isAvailable()) {
            return null;
        }
        try {
            return LootPoolApi.getProvider();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean hasAutoPool(String categoryKey) {
        LootPoolProvider provider = getProvider();
        if (provider == null || categoryKey == null || categoryKey.isEmpty()) {
            return false;
        }
        return provider.getLootPool("ah-" + categoryKey) != null
                || provider.getLootPool("bauction-" + categoryKey) != null;
    }

    public static boolean matchesPools(
            @Nullable ItemStack item,
            @Nullable Set<String> itemTags,
            @NotNull Collection<String> configuredPools,
            @Nullable String categoryKey,
            boolean matchMaterialOnly
    ) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        LootPoolProvider provider = getProvider();
        if (provider == null) {
            return false;
        }

        List<String> poolKeys = new ArrayList<>(configuredPools);
        if (categoryKey != null && !categoryKey.isEmpty()) {
            String auto1 = "ah-" + categoryKey;
            String auto2 = "bauction-" + categoryKey;
            if (!poolKeys.contains(auto1) && provider.getLootPool(auto1) != null) {
                poolKeys.add(auto1);
            }
            if (!poolKeys.contains(auto2) && provider.getLootPool(auto2) != null) {
                poolKeys.add(auto2);
            }
        }

        if (poolKeys.isEmpty()) {
            return false;
        }

        for (String poolKey : poolKeys) {
            if (poolKey == null || poolKey.isEmpty()) {
                continue;
            }
            LootPool pool = provider.getLootPool(poolKey);
            if (pool == null) {
                continue;
            }
            List<Loot> lootList;
            try {
                lootList = pool.getLootList();
            } catch (Throwable ignored) {
                continue;
            }
            if (lootList == null || lootList.isEmpty()) {
                continue;
            }
            for (Loot loot : lootList) {
                if (loot == null) {
                    continue;
                }
                ItemStack template = loot.item();
                if (matchesTemplate(item, itemTags, template, matchMaterialOnly)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean matchesTemplate(
            @NotNull ItemStack item,
            @Nullable Set<String> itemTags,
            @Nullable ItemStack template,
            boolean matchMaterialOnly
    ) {
        if (template == null || template.getType().isAir()) {
            return false;
        }
        if (item.getType() != template.getType()) {
            return false;
        }
        if (matchMaterialOnly) {
            return true;
        }

        ItemMeta itemMeta = item.getItemMeta();
        ItemMeta templateMeta = template.getItemMeta();

        // 1. CustomItems PDC key match (handles enchanted/damaged custom items cleanly)
        String templateCiKey = getPdcString(templateMeta, CI_KEY);
        if (templateCiKey != null) {
            String itemCiKey = getPdcString(itemMeta, CI_KEY);
            return templateCiKey.equalsIgnoreCase(itemCiKey);
        }

        // 2. CustomTNT PDC key match
        String templateTntKey = getPdcString(templateMeta, TNT_KEY);
        if (templateTntKey != null) {
            String itemTntKey = getPdcString(itemMeta, TNT_KEY);
            return templateTntKey.equalsIgnoreCase(itemTntKey);
        }

        // 3. Exact Bukkit similarity
        if (template.isSimilar(item)) {
            return true;
        }

        // 4. Skull texture + optional name match (spheres, heads, event trophies)
        if (templateMeta instanceof SkullMeta templateSkull && itemMeta instanceof SkullMeta itemSkull) {
            String templateTexture = TagUtil.getHeadTexture(templateSkull);
            if (templateTexture != null && !templateTexture.isEmpty()) {
                String itemTexture = TagUtil.getHeadTexture(itemSkull);
                if (!templateTexture.equals(itemTexture)) {
                    return false;
                }
                if (templateMeta.hasDisplayName()) {
                    return itemMeta.hasDisplayName()
                            && TagUtil.stripColor(templateMeta.getDisplayName())
                            .equalsIgnoreCase(TagUtil.stripColor(itemMeta.getDisplayName()));
                }
                return true;
            }
        }

        // 5. Named custom items without ci-key (e.g. LootPool talismans, special weapons/armor)
        if (templateMeta != null && templateMeta.hasDisplayName()) {
            if (itemMeta == null || !itemMeta.hasDisplayName()) {
                return false;
            }
            String tName = TagUtil.stripColor(templateMeta.getDisplayName());
            String iName = TagUtil.stripColor(itemMeta.getDisplayName());
            return !tName.isEmpty() && tName.equalsIgnoreCase(iName);
        }

        // 6. Enchanted books in LootPool: match by stored enchantments if template specifies any
        if (templateMeta instanceof EnchantmentStorageMeta tBook && !tBook.getStoredEnchants().isEmpty()) {
            if (!(itemMeta instanceof EnchantmentStorageMeta iBook)) {
                return false;
            }
            for (Enchantment ench : tBook.getStoredEnchants().keySet()) {
                if (!iBook.hasStoredEnchant(ench)) {
                    return false;
                }
            }
            return true;
        }

        // 7. Potions in LootPool: match by base potion / custom effects if template specifies any
        if (templateMeta instanceof PotionMeta tPotion && itemMeta instanceof PotionMeta iPotion) {
            if (!tPotion.getCustomEffects().isEmpty()) {
                return tPotion.getCustomEffects().stream().allMatch(pe -> iPotion.hasCustomEffect(pe.getType()));
            }
            if (tPotion.getBasePotionData().getType() != iPotion.getBasePotionData().getType()) {
                return false;
            }
            return true;
        }

        // 8. Vanilla item template (no custom display name, no ci-key/tnt-key)
        String itemCiKey = getPdcString(itemMeta, CI_KEY);
        String itemTntKey = getPdcString(itemMeta, TNT_KEY);
        if (itemCiKey != null || itemTntKey != null) {
            return false;
        }
        return itemMeta == null || !itemMeta.hasDisplayName();
    }

    @NotNull
    public static List<Category> getDynamicCategories() {
        LootPoolProvider provider = getProvider();
        if (provider == null) {
            return Collections.emptyList();
        }
        String prefix = Main.getCfg().getLootPoolCategoryPrefix();
        if (prefix == null || prefix.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, String> customNames = Main.getCfg().getLootPoolCategoryNames();
        List<String> matchingKeys = new ArrayList<>();
        for (String key : provider.getLootPoolMap().keySet()) {
            if (key.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) {
                matchingKeys.add(key);
            }
        }
        Collections.sort(matchingKeys);

        List<Category> result = new ArrayList<>(matchingKeys.size());
        int priority = 100;
        for (String poolKey : matchingKeys) {
            String rawName = poolKey.substring(prefix.length());
            if (rawName.isEmpty()) {
                continue;
            }
            String displayName = customNames.getOrDefault(rawName, prettifyName(rawName));
            String sanitizedKey = "lp_" + rawName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
            NameKey nameKey = new NameKey(sanitizedKey);
            Category category = new Category(
                    "&r&6✔ " + displayName,
                    "<#9cf9ff>● <white>" + displayName,
                    displayName,
                    priority++,
                    Collections.emptySet(),
                    nameKey,
                    List.of(poolKey),
                    false,
                    true
            );
            result.add(category);
        }
        return result;
    }

    public static final int MAX_DISPLAY_CATEGORIES = 2;

    /**
     * Checks whether {@code target} matches the item after applying cross-category rules
     * (exclusive categories like spheres/expkeeper, suppress-vanilla for custom/donate items,
     * and fallback for generic blocks).
     */
    public static boolean matchesResolved(@NotNull Category target, @Nullable ItemStack item, @Nullable Set<String> tags) {
        if (!target.rawMatches(item, tags)) {
            return false;
        }
        if (target.isExclusive()) {
            return true;
        }
        if (Main.getCfg() == null) {
            return true;
        }
        List<Category> resolved = resolveCategories(item, tags);
        for (Category cat : resolved) {
            if (cat.nameKey().equals(target.nameKey())) {
                return true;
            }
        }
        return false;
    }

    @NotNull
    public static List<Category> resolveCategories(@Nullable ItemStack item, @Nullable Set<String> tags) {
        if (Main.getCfg() == null) {
            return Collections.emptyList();
        }
        List<Category> all = new ArrayList<>(Main.getCfg().getCategoryMap().values());
        all.addAll(getDynamicCategories());
        return resolveCategories(all, item, tags);
    }

    /**
     * Resolves the effective categories for an item from the given category definitions:
     * 1. If any {@code exclusive} category matches (e.g. spheres/talismans, expkeeper),
     *    ONLY exclusive categories are returned (never "Блоки", "Драгоценности", "Лут с мобов", etc.).
     * 2. If any {@code suppressVanilla} category matches (e.g. unique_items, donat_items, dynamic ah-cat-*),
     *    all {@code vanillaGeneric} categories are dropped, while genuine equipment categories
     *    (armor/weapon/tools/potions) are kept. If both donat_items and unique_items match, donat_items wins.
     * 3. If any non-{@code fallback} category remains, {@code fallback} categories (e.g. blocks) are dropped.
     */
    @NotNull
    public static List<Category> resolveCategories(
            @NotNull Collection<Category> allCategories,
            @Nullable ItemStack item,
            @Nullable Set<String> tags
    ) {
        List<Category> matched = new ArrayList<>();
        boolean hasExclusive = false;
        boolean hasSuppressVanilla = false;
        boolean hasDonat = false;

        for (Category category : allCategories) {
            if (category == null || category.isAny()) {
                continue;
            }
            if (category.rawMatches(item, tags)) {
                matched.add(category);
                if (category.isExclusive()) {
                    hasExclusive = true;
                }
                if (category.isSuppressVanilla()) {
                    hasSuppressVanilla = true;
                }
                if ("donat_items".equalsIgnoreCase(category.nameKey().getName())) {
                    hasDonat = true;
                }
            }
        }

        if (matched.isEmpty()) {
            return Collections.emptyList();
        }

        if (hasExclusive) {
            List<Category> onlyExclusive = new ArrayList<>();
            for (Category c : matched) {
                if (c.isExclusive() || c.isDynamicLootPool()) {
                    onlyExclusive.add(c);
                }
            }
            return onlyExclusive;
        }

        if (hasSuppressVanilla) {
            final boolean dropUnique = hasDonat;
            matched.removeIf(c -> c.isVanillaGeneric()
                    || (dropUnique && "unique_items".equalsIgnoreCase(c.nameKey().getName())));
        }

        boolean hasNonFallback = false;
        for (Category c : matched) {
            if (!c.isFallback()) {
                hasNonFallback = true;
                break;
            }
        }
        if (hasNonFallback) {
            matched.removeIf(Category::isFallback);
        }

        return matched;
    }

    @NotNull
    public static List<String> getItemCategoryDisplayNames(@Nullable ItemStack item, @Nullable Set<String> tags) {
        if (Main.getCfg() == null) {
            return List.of("Все подряд");
        }
        return formatCategoryDisplayNames(resolveCategories(item, tags));
    }

    @NotNull
    public static List<String> formatCategoryDisplayNames(@NotNull List<Category> resolved) {
        if (resolved.isEmpty()) {
            return List.of("Все подряд");
        }
        // Order: exclusive/dynamic/suppress-vanilla first so if > MAX_DISPLAY_CATEGORIES ever match,
        // the most specific categories are always shown in lore without bloating tooltip width.
        List<Category> ordered = new ArrayList<>(resolved);
        if (ordered.size() > MAX_DISPLAY_CATEGORIES) {
            ordered.sort(Comparator.comparingInt((Category c) -> {
                if (c.isExclusive() || c.isDynamicLootPool()) return 0;
                if (c.isSuppressVanilla()) return 1;
                if (!c.isVanillaGeneric()) return 2;
                return 3;
            }).thenComparingInt(Category::priority));
        }

        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (Category c : ordered) {
            if (names.size() >= MAX_DISPLAY_CATEGORIES) {
                break;
            }
            names.add(c.displayName());
        }
        return names.isEmpty() ? List.of("Все подряд") : new ArrayList<>(names);
    }

    @Nullable
    private static String getPdcString(@Nullable ItemMeta meta, @NotNull NamespacedKey key) {
        if (meta == null) {
            return null;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (pdc.has(key, PersistentDataType.STRING)) {
            return pdc.get(key, PersistentDataType.STRING);
        }
        return null;
    }

    private static String prettifyName(String raw) {
        String spaced = raw.replace('-', ' ').replace('_', ' ').trim();
        if (spaced.isEmpty()) {
            return raw;
        }
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
