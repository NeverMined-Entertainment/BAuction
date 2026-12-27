package org.by1337.bauction;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.by1337.bauction.hook.lootpool.LootPoolCategoryBridge;
import org.by1337.bauction.search.ItemNameUtil;
import org.by1337.bauction.util.auction.Category;
import org.by1337.bauction.util.auction.TagUtil;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.blib.util.NameKey;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.util.*;

public class AuctionMechanicsTest {

    @Test
    public void testParsePrice() {
        Assert.assertEquals(1000L, NumberUtil.parsePrice("1000"));
        Assert.assertEquals(1500000L, NumberUtil.parsePrice("1,500,000"));
        Assert.assertEquals(10000L, NumberUtil.parsePrice("10k"));
        Assert.assertEquals(2500L, NumberUtil.parsePrice("2.5k"));
        Assert.assertEquals(1000000L, NumberUtil.parsePrice("1kk"));
        Assert.assertEquals(1500000L, NumberUtil.parsePrice("1.5m"));
        Assert.assertEquals(2000000L, NumberUtil.parsePrice("2м"));
        Assert.assertEquals(5000L, NumberUtil.parsePrice("5к"));
        Assert.assertEquals(-1L, NumberUtil.parsePrice("0"));
        Assert.assertEquals(-1L, NumberUtil.parsePrice("-50"));
        Assert.assertEquals(-1L, NumberUtil.parsePrice("abc"));
        Assert.assertEquals(-1L, NumberUtil.parsePrice(""));
    }

    @Test
    public void testParseTimeToSeconds() {
        Assert.assertEquals(300L, NumberUtil.parseTimeToSeconds("5m"));
        Assert.assertEquals(300L, NumberUtil.parseTimeToSeconds("5м"));
        Assert.assertEquals(3600L, NumberUtil.parseTimeToSeconds("1h"));
        Assert.assertEquals(21600L, NumberUtil.parseTimeToSeconds("6ч"));
        Assert.assertEquals(86400L, NumberUtil.parseTimeToSeconds("1d"));
        Assert.assertEquals(86400L, NumberUtil.parseTimeToSeconds("1д"));
        Assert.assertEquals(5400L, NumberUtil.parseTimeToSeconds("1h30m"));
        Assert.assertEquals(600L, NumberUtil.parseTimeToSeconds("600"));
        Assert.assertEquals(-1L, NumberUtil.parseTimeToSeconds("invalid"));
        Assert.assertEquals(-1L, NumberUtil.parseTimeToSeconds("0m"));
    }

    @Test
    public void testStripColor() {
        Assert.assertEquals("Сфера Флеша", TagUtil.stripColor("§x§9§0§B§B§C§4§lСфера Флеша"));
        Assert.assertEquals("Меч Цербера", TagUtil.stripColor("&#8D0000Меч &lЦербера"));
    }

    @Test
    public void testFilterGroupsMatching() {
        Set<String> itemTags = Set.of("enchanted_book", "drill", "drill:1", "customitems:ci-key:explosion-trap");
        Assert.assertTrue(TagUtil.matchesFilterGroups(null, itemTags, List.of(Set.of("drill", "enchanted_book"))));
        Assert.assertFalse(TagUtil.matchesFilterGroups(null, itemTags, List.of(Set.of("smelter", "enchanted_book"))));
        Assert.assertTrue(TagUtil.matchesFilterGroups(null, itemTags, List.of(Set.of("customitems:ci-key:explosion-*"))));
    }

    @Test
    public void testVanillaAndCustomSearch() {
        File assetsFile = new File("src/main/resources/assets.json");
        File tagFile = new File("src/main/resources/ru/tagUtil.yml");
        Assert.assertTrue("assets.json must exist", assetsFile.exists());
        Assert.assertTrue("ru/tagUtil.yml must exist", tagFile.exists());

        ItemNameUtil.loadFromFiles(assetsFile, tagFile);

        // 1. Empty /ah search <tab> must return ALL vanilla Minecraft items + custom items (no 60-item cap)
        List<String> allCompletions = ItemNameUtil.getTabCompletions(new String[]{"search", ""});
        Assert.assertTrue("Expected >1000 completions, got " + allCompletions.size(), allCompletions.size() > 1000);
        Assert.assertTrue(allCompletions.contains("Алмазный меч"));
        Assert.assertTrue(allCompletions.contains("Камень"));
        Assert.assertTrue(allCompletions.contains("Тотем бессмертия"));
        Assert.assertTrue(allCompletions.contains("Яблоко"));
        Assert.assertTrue(allCompletions.contains("взрывная трапка"));
        Assert.assertTrue(allCompletions.contains("динамит с4"));

        // 2. Word-boundary search for "меч" must return BOTH custom swords and vanilla swords
        List<String> swordCompletions = ItemNameUtil.getTabCompletions(new String[]{"search", "меч"});
        Assert.assertTrue(swordCompletions.contains("Алмазный меч"));
        Assert.assertTrue(swordCompletions.contains("Незеритовый меч"));
        Assert.assertTrue(swordCompletions.contains("Железный меч"));
        Assert.assertTrue(swordCompletions.stream().anyMatch(s -> s.toLowerCase().startsWith("меч ")));

        // 3. Multi-word tab completion "/ah search Алмазный " returns second words
        List<String> diamondCompletions = ItemNameUtil.getTabCompletions(new String[]{"search", "Алмазный", ""});
        Assert.assertTrue(diamondCompletions.contains("меч"));
        Assert.assertTrue(diamondCompletions.contains("шлем"));
        Assert.assertTrue(diamondCompletions.contains("блок"));

        // 4. ё -> е normalization
        List<String> blackCompletions = ItemNameUtil.getTabCompletions(new String[]{"search", "черная"});
        Assert.assertTrue(blackCompletions.contains("Чёрная шерсть"));
        List<Set<String>> bottleGroups = ItemNameUtil.resolveSearchFilterGroups("пузырек опыта");
        Assert.assertTrue(bottleGroups.contains(Set.of("experience_bottle")));

        // 5. Filter resolution for vanilla, duplicate-named vanilla, and shared vanilla+custom names
        Assert.assertTrue(ItemNameUtil.resolveSearchFilterGroups("Алмазный меч").contains(Set.of("diamond_sword")));
        Assert.assertTrue(ItemNameUtil.resolveSearchFilterGroups("камень").contains(Set.of("stone")));
        Assert.assertTrue(ItemNameUtil.resolveSearchFilterGroups("картофель").contains(Set.of("potato")));
        Assert.assertTrue(ItemNameUtil.resolveSearchFilterGroups("морковь").contains(Set.of("carrot")));

        List<Set<String>> discGroups = ItemNameUtil.resolveSearchFilterGroups("пластинка");
        Assert.assertTrue(discGroups.contains(Set.of("music_disc_cat")));
        Assert.assertTrue(discGroups.contains(Set.of("music_disc_pigstep")));

        List<Set<String>> snowballGroups = ItemNameUtil.resolveSearchFilterGroups("снежок");
        Assert.assertTrue("Vanilla snowball must be matched", snowballGroups.contains(Set.of("snowball")));
        Assert.assertTrue("Custom snowball must also be matched",
                snowballGroups.stream().anyMatch(g -> g.stream().anyMatch(t -> t.contains("snowball") && t.contains(":"))));
    }

    @Test
    public void testCategoryResolutionNoBloat() {
        File sortingFile = new File("src/main/resources/ru/sorting.yml");
        Assert.assertTrue("ru/sorting.yml must exist", sortingFile.exists());
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(sortingFile);
        ConfigurationSection catsSec = yaml.getConfigurationSection("categories");
        Assert.assertNotNull(catsSec);

        List<Category> categories = new ArrayList<>();
        for (String key : catsSec.getKeys(false)) {
            ConfigurationSection sec = catsSec.getConfigurationSection(key);
            Assert.assertNotNull(sec);
            Set<String> tags = new HashSet<>();
            for (String t : sec.getStringList("tags")) {
                tags.add(t.toLowerCase(Locale.ENGLISH));
            }
            categories.add(new Category(
                    sec.getString("selected-name", key),
                    sec.getString("unselected-name", key),
                    sec.getString("display-name", key),
                    sec.getInt("priority", 0),
                    tags,
                    new NameKey(sec.getString("name", key)),
                    Collections.emptyList(), // skip live LootPool lookup in unit test
                    false,
                    false,
                    sec.getBoolean("exclusive", false),
                    sec.getBoolean("suppress-vanilla", false),
                    sec.getBoolean("vanilla-generic", false),
                    sec.getBoolean("fallback", false)
            ));
        }

        // Talisman (even with legacy DB tags totem_of_undying + is_mob_loot) -> ONLY "Сферы и талисманы"
        Assert.assertEquals(
                List.of("Сферы и талисманы"),
                resolveNames(categories, Set.of("totem_of_undying", "is_mob_loot", "bigtalisman:is-sphere:1", "bigtalisman:sphere-key:stinger"))
        );

        // Sphere (PLAYER_HEAD has is_block!) -> ONLY "Сферы и талисманы" (NO "Блоки"!)
        Assert.assertEquals(
                List.of("Сферы и талисманы"),
                resolveNames(categories, Set.of("player_head", "is_block", "is_decorate", "bigtalisman:is-sphere:1", "bigtalisman:sphere-key:cerber"))
        );

        // Stun (NETHER_STAR + is_mob_loot + ci-key:stun) -> ONLY "Уникальные предметы"
        Assert.assertEquals(
                List.of("Уникальные предметы"),
                resolveNames(categories, Set.of("nether_star", "is_mob_loot", "customitems:ci-key:stun"))
        );

        // Backpack (SHULKER_BOX + is_block + is_misc + ci-key:backpack-1) -> ONLY "Уникальные предметы"
        Assert.assertEquals(
                List.of("Уникальные предметы"),
                resolveNames(categories, Set.of("light_blue_shulker_box", "is_block", "is_misc", "customitems:ci-key:backpack-1"))
        );

        // ExpKeeper items -> ONLY "Хранитель опыта"
        Assert.assertEquals(
                List.of("Хранитель опыта"),
                resolveNames(categories, Set.of("diamond_sword", "is_weapon", "customitems:ci-key:hunter"))
        );
        Assert.assertEquals(
                List.of("Хранитель опыта"),
                resolveNames(categories, Set.of("sea_lantern", "is_block", "is_decorate", "customitems:ci-key:illuminator"))
        );

        // Donate gear -> 2 categories (equipment + Донатные вещи)
        Assert.assertEquals(
                List.of("Броня", "Донатные вещи"),
                resolveNames(categories, Set.of("netherite_helmet", "is_armor", "customitems:ci-key:infinity-helmet"))
        );
        Assert.assertEquals(
                List.of("Оружие", "Донатные вещи"),
                resolveNames(categories, Set.of("netherite_sword", "is_weapon", "customitems:ci-key:infinity-sword"))
        );

        // Vanilla blocks fallback vs specific block categories
        Assert.assertEquals(List.of("Блоки"), resolveNames(categories, Set.of("stone", "is_block")));
        Assert.assertEquals(List.of("Драгоценности"), resolveNames(categories, Set.of("diamond_block", "is_block")));
        Assert.assertEquals(List.of("Механизмы"), resolveNames(categories, Set.of("piston", "is_block", "is_mechanism")));
        Assert.assertEquals(List.of("Драгоценности"), resolveNames(categories, Set.of("beacon", "is_block")));
        Assert.assertEquals(List.of("Драгоценности"), resolveNames(categories, Set.of("totem_of_undying")));
        Assert.assertEquals(List.of("Декоративные блоки"), resolveNames(categories, Set.of("chest", "is_block", "is_decorate")));
        Assert.assertEquals(List.of("Разное"), resolveNames(categories, Set.of("shulker_box", "is_block", "is_misc")));
    }

    private List<String> resolveNames(List<Category> categories, Set<String> tags) {
        return LootPoolCategoryBridge.formatCategoryDisplayNames(
                LootPoolCategoryBridge.resolveCategories(categories, null, tags)
        );
    }
}
