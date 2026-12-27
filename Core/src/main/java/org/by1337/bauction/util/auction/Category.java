package org.by1337.bauction.util.auction;

import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.db.kernel.SellItem;
import org.by1337.bauction.hook.lootpool.LootPoolCategoryBridge;
import org.by1337.blib.util.NameKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

public class Category implements Comparable<Category> {
    private String selectedName;
    private String unselectedName;
    private String displayName;
    private int priority;
    private Set<String> tags;
    private NameKey nameKey;
    private boolean soft = false;
    private List<String> lootPools;
    private boolean lootPoolMatchMaterial;
    private boolean dynamicLootPool;
    private boolean exclusive;
    private boolean suppressVanilla;
    private boolean vanillaGeneric;
    private boolean fallback;
    private List<Set<String>> searchFilterGroups;

    public Category(String selectedName, String unselectedName, int priority, Set<String> tags, NameKey nameKey) {
        this(selectedName, unselectedName, null, priority, tags, nameKey, Collections.emptyList(), false, false, false, false, false, false);
    }

    public Category(
            String selectedName,
            String unselectedName,
            @Nullable String displayName,
            int priority,
            Set<String> tags,
            NameKey nameKey,
            List<String> lootPools,
            boolean lootPoolMatchMaterial,
            boolean dynamicLootPool
    ) {
        this(selectedName, unselectedName, displayName, priority, tags, nameKey, lootPools, lootPoolMatchMaterial, dynamicLootPool, false, dynamicLootPool, false, false);
    }

    public Category(
            String selectedName,
            String unselectedName,
            @Nullable String displayName,
            int priority,
            Set<String> tags,
            NameKey nameKey,
            List<String> lootPools,
            boolean lootPoolMatchMaterial,
            boolean dynamicLootPool,
            boolean exclusive,
            boolean suppressVanilla,
            boolean vanillaGeneric,
            boolean fallback
    ) {
        this.selectedName = selectedName;
        this.unselectedName = unselectedName;
        this.displayName = (displayName != null && !displayName.isEmpty()) ? displayName : extractDisplayName(unselectedName);
        this.priority = priority;
        this.tags = tags == null ? new HashSet<>() : new HashSet<>(tags);
        this.nameKey = nameKey;
        this.lootPools = lootPools == null ? new ArrayList<>() : new ArrayList<>(lootPools);
        this.lootPoolMatchMaterial = lootPoolMatchMaterial;
        this.dynamicLootPool = dynamicLootPool;
        this.exclusive = exclusive;
        this.suppressVanilla = suppressVanilla;
        this.vanillaGeneric = vanillaGeneric;
        this.fallback = fallback;
    }

    private static String extractDisplayName(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String cleaned = raw
                .replaceAll("<[^>]+>", "")
                .replaceAll("&#[0-9a-fA-F]{6}", "")
                .replaceAll("&x(&[0-9a-fA-F]){6}", "")
                .replaceAll("[&§][0-9a-fA-Fk-oK-OrRxX]", "")
                .replace("✔", "")
                .replace("●", "")
                .replace("⏺", "")
                .trim();
        return cleaned.isEmpty() ? raw : cleaned;
    }

    public boolean isAny() {
        return tags.contains("any");
    }

    public boolean hasLiveLootPool() {
        return dynamicLootPool
                || !lootPools.isEmpty()
                || LootPoolCategoryBridge.hasAutoPool(nameKey.getName());
    }

    @Override
    public int compareTo(@NotNull Category o) {
        return Integer.compare(priority, o.priority());
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Category category)) return false;
        return priority == category.priority
                && exclusive == category.exclusive
                && suppressVanilla == category.suppressVanilla
                && vanillaGeneric == category.vanillaGeneric
                && fallback == category.fallback
                && Objects.equals(selectedName, category.selectedName)
                && Objects.equals(unselectedName, category.unselectedName)
                && Objects.equals(tags, category.tags)
                && Objects.equals(nameKey, category.nameKey)
                && Objects.equals(lootPools, category.lootPools);
    }

    public String selectedName() {
        return selectedName;
    }

    public String unselectedName() {
        return unselectedName;
    }

    public String displayName() {
        return displayName;
    }

    public int priority() {
        return priority;
    }

    public Set<String> tags() {
        return tags;
    }

    public NameKey nameKey() {
        return nameKey;
    }

    public List<String> lootPools() {
        return lootPools;
    }

    public boolean isLootPoolMatchMaterial() {
        return lootPoolMatchMaterial;
    }

    public boolean isDynamicLootPool() {
        return dynamicLootPool;
    }

    public boolean isExclusive() {
        return exclusive;
    }

    public boolean isSuppressVanilla() {
        return suppressVanilla;
    }

    public boolean isVanillaGeneric() {
        return vanillaGeneric;
    }

    public boolean isFallback() {
        return fallback;
    }

    public void setTags(Set<String> tags) {
        this.tags = tags;
    }

    @Nullable
    public List<Set<String>> getSearchFilterGroups() {
        return searchFilterGroups;
    }

    public void setSearchFilterGroups(@Nullable List<Set<String>> searchFilterGroups) {
        this.searchFilterGroups = searchFilterGroups;
    }

    public boolean matches(SellItem sellItem) {
        return matches(sellItem.getItemStack(), sellItem.getTags());
    }

    /**
     * Checks only this category's own tags and LootPools without cross-category suppression.
     */
    public boolean rawMatches(@Nullable ItemStack itemStack, @Nullable Set<String> itemTags) {
        if (searchFilterGroups != null) {
            return TagUtil.matchesFilterGroups(itemStack, itemTags, searchFilterGroups);
        }
        if (tags.contains("any")) {
            return true;
        }
        if (TagUtil.matchesTags(this, itemTags)) {
            return true;
        }
        if (hasLiveLootPool()) {
            return LootPoolCategoryBridge.matchesPools(
                    itemStack,
                    itemTags,
                    lootPools,
                    dynamicLootPool ? null : nameKey.getName(),
                    lootPoolMatchMaterial
            );
        }
        return false;
    }

    public boolean matches(@Nullable ItemStack itemStack, @Nullable Set<String> itemTags) {
        if (searchFilterGroups != null) {
            return TagUtil.matchesFilterGroups(itemStack, itemTags, searchFilterGroups);
        }
        if (tags.contains("any")) {
            return true;
        }
        return LootPoolCategoryBridge.matchesResolved(this, itemStack, itemTags);
    }

    @Override
    public int hashCode() {
        return Objects.hash(selectedName, unselectedName, priority, tags, nameKey, lootPools);
    }

    public boolean isSoft() {
        return soft;
    }

    public void setSoft(boolean soft) {
        this.soft = soft;
    }

    @Override
    public String toString() {
        return "Category{" +
                "selectedName='" + selectedName + '\'' +
                ", unselectedName='" + unselectedName + '\'' +
                ", priority=" + priority +
                ", tags=" + tags +
                ", lootPools=" + lootPools +
                '}';
    }
}
