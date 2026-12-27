package org.by1337.bauction.config.adapter;

import org.bukkit.configuration.ConfigurationSection;
import org.by1337.bauction.util.auction.Category;
import org.by1337.blib.configuration.YamlContext;
import org.by1337.blib.configuration.adapter.ClassAdapter;
import org.by1337.blib.util.NameKey;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class AdapterCategory implements ClassAdapter<Category> {
    @Override
    public ConfigurationSection serialize(Category category, YamlContext context) {
        context.set("selected-name", category.selectedName());
        context.set("unselected-name", category.unselectedName());
        context.set("display-name", category.displayName());
        context.set("priority", category.priority());
        context.set("tags", category.tags());
        context.set("name", category.nameKey());
        if (!category.lootPools().isEmpty()) {
            context.set("loot-pools", category.lootPools());
        }
        if (category.isLootPoolMatchMaterial()) {
            context.set("loot-pool-match-material", true);
        }
        if (category.isExclusive()) {
            context.set("exclusive", true);
        }
        if (category.isSuppressVanilla()) {
            context.set("suppress-vanilla", true);
        }
        if (category.isVanillaGeneric()) {
            context.set("vanilla-generic", true);
        }
        if (category.isFallback()) {
            context.set("fallback", true);
        }
        return context.getHandle();
    }

    @Override
    public Category deserialize(YamlContext context) {
        String selectedName = context.getAsString("selected-name");
        String unselectedName = context.getAsString("unselected-name");
        String displayName = context.getAsString("display-name", null);
        int priority = context.getAsInteger("priority");
        List<String> rawTags = context.getList("tags", String.class, Collections.emptyList());
        HashSet<String> tags = new HashSet<>();
        for (String tag : rawTags) {
            if (tag != null && !tag.isBlank()) {
                tags.add(tag.toLowerCase(java.util.Locale.ENGLISH));
            }
        }
        NameKey name = context.getAsNameKey("name");
        List<String> lootPools = context.getList("loot-pools", String.class, Collections.emptyList());
        boolean matchMaterial = context.getAsBoolean("loot-pool-match-material", false);
        boolean exclusive = context.getAsBoolean("exclusive", false);
        boolean suppressVanilla = context.getAsBoolean("suppress-vanilla", false);
        boolean vanillaGeneric = context.getAsBoolean("vanilla-generic", false);
        boolean fallback = context.getAsBoolean("fallback", false);
        return new Category(selectedName, unselectedName, displayName, priority, tags, name, lootPools, matchMaterial, false, exclusive, suppressVanilla, vanillaGeneric, fallback);
    }
}
