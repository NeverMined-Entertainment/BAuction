package org.by1337.bauction.search;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.by1337.bauction.Main;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

public final class ItemNameUtil {
    private static final Map<String, String> materialToRussian = new LinkedHashMap<>();
    private static final Map<String, String> russianToMaterial = new LinkedHashMap<>();
    private static final Map<String, List<String>> russianToMaterials = new LinkedHashMap<>();
    private static final Map<String, List<String>> customTags = new LinkedHashMap<>();
    private static volatile boolean loaded = false;

    private ItemNameUtil() {
    }

    public static String normalize(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    public static synchronized void reload(Plugin plugin) {
        loaded = false;
        load(plugin);
    }

    public static synchronized void load(Plugin plugin) {
        File dataFolder = plugin.getDataFolder();
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }
        File assetsFile = new File(dataFolder, "assets.json");
        if (!assetsFile.exists() || assetsFile.length() == 0) {
            try (InputStream in = plugin.getResource("assets.json")) {
                if (in != null) {
                    Files.copy(in, assetsFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Throwable t) {
                Main.getMessage().error("Failed to copy assets.json", t);
            }
        }
        File tagFile = new File(dataFolder, "tagUtil.yml");
        if (!tagFile.exists()) {
            plugin.saveResource("tagUtil.yml", false);
        }
        loadFromFiles(assetsFile, tagFile);
    }

    /**
     * Loads translations and custom search tags directly from the given files (also used by unit tests).
     */
    public static synchronized void loadFromFiles(@Nullable File assetsFile, @Nullable File tagFile) {
        materialToRussian.clear();
        russianToMaterial.clear();
        russianToMaterials.clear();
        customTags.clear();

        if (assetsFile != null && assetsFile.exists()) {
            try {
                String content = Files.readString(assetsFile.toPath(), StandardCharsets.UTF_8);
                JsonElement parsed = new JsonParser().parse(content);
                if (parsed != null && parsed.isJsonObject()) {
                    JsonObject obj = parsed.getAsJsonObject();
                    List<Map.Entry<String, String>> entries = new ArrayList<>(obj.size());
                    for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                        if (entry.getValue().isJsonPrimitive()) {
                            String matKey = entry.getKey().toLowerCase(Locale.ENGLISH);
                            String rusName = entry.getValue().getAsString().trim();
                            if (!rusName.isEmpty()) {
                                entries.add(Map.entry(matKey, rusName));
                            }
                        }
                    }
                    entries.sort(Comparator.comparing((Map.Entry<String, String> e) -> normalize(e.getValue()))
                            .thenComparing(Map.Entry::getKey));
                    for (Map.Entry<String, String> e : entries) {
                        materialToRussian.put(e.getKey(), e.getValue());
                        russianToMaterial.putIfAbsent(e.getValue(), e.getKey());
                        russianToMaterials.computeIfAbsent(e.getValue(), k -> new ArrayList<>()).add(e.getKey());
                    }
                }
            } catch (Throwable t) {
                if (Main.getMessage() != null) {
                    Main.getMessage().error("Failed to load assets.json", t);
                }
            }
        }

        if (tagFile != null && tagFile.exists()) {
            try {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(tagFile);
                ConfigurationSection translateSection = yaml.getConfigurationSection("translate");
                if (translateSection != null) {
                    for (String key : translateSection.getKeys(false)) {
                        String rawVal = translateSection.getString(key);
                        if (rawVal == null || rawVal.isBlank()) {
                            continue;
                        }
                        List<String> tagList = new ArrayList<>();
                        for (String part : rawVal.split(",")) {
                            String trimmed = part.trim().toLowerCase(Locale.ROOT);
                            if (!trimmed.isEmpty()) {
                                tagList.add(trimmed);
                            }
                        }
                        if (!tagList.isEmpty()) {
                            customTags.put(key.trim(), tagList);
                        }
                    }
                }
            } catch (Throwable t) {
                if (Main.getMessage() != null) {
                    Main.getMessage().error("Failed to load translate tags from tagUtil.yml", t);
                }
            }
        }

        loaded = true;
    }

    public static void loadIfNeeded() {
        if (!loaded && Main.getInstance() != null) {
            load(Main.getInstance());
        }
    }

    @NotNull
    public static String getLocalizedItemName(@NotNull Material material) {
        loadIfNeeded();
        String key = material.name().toLowerCase(Locale.ENGLISH);
        String translated = materialToRussian.get(key);
        if (translated != null && !translated.isEmpty()) {
            return translated;
        }
        String[] parts = material.name().split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0)))
                    .append(part.substring(1).toLowerCase(Locale.ENGLISH));
        }
        return sb.toString();
    }

    @NotNull
    public static Map<String, String> getMaterialToRussian() {
        loadIfNeeded();
        return Collections.unmodifiableMap(materialToRussian);
    }

    @NotNull
    public static Map<String, String> getRussianToMaterial() {
        loadIfNeeded();
        return Collections.unmodifiableMap(russianToMaterial);
    }

    @NotNull
    public static Map<String, List<String>> getCustomTags() {
        loadIfNeeded();
        return Collections.unmodifiableMap(customTags);
    }

    /**
     * Resolves a user search query (e.g. "Алмазный меч", "камень", "взрывная трапка", "меч", "снежок")
     * into OR-combined filter groups, where every tag inside a group is required (AND).
     * Includes BOTH vanilla Minecraft items (assets.json) and custom server items/enchants (tagUtil.yml).
     */
    @NotNull
    public static List<Set<String>> resolveSearchFilterGroups(@Nullable String rawQuery) {
        loadIfNeeded();
        if (rawQuery == null || rawQuery.isBlank()) {
            return Collections.emptyList();
        }
        String normQuery = normalize(rawQuery);
        String underscoreQuery = normQuery.replace(' ', '_');

        // 1. Collect ALL exact matches across BOTH vanilla translations and custom tags
        List<Set<String>> exactGroups = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : russianToMaterials.entrySet()) {
            String normKey = normalize(entry.getKey());
            if (normKey.equals(normQuery) || normKey.replace(' ', '_').equals(underscoreQuery)) {
                for (String mat : entry.getValue()) {
                    exactGroups.add(Set.of(mat));
                }
            }
        }
        for (Map.Entry<String, List<String>> entry : customTags.entrySet()) {
            String normKey = normalize(entry.getKey());
            if (normKey.equals(normQuery) || normKey.replace(' ', '_').equals(underscoreQuery)) {
                exactGroups.add(new HashSet<>(entry.getValue()));
            }
        }
        if (materialToRussian.containsKey(underscoreQuery)) {
            exactGroups.add(Set.of(underscoreQuery));
        }
        if (!exactGroups.isEmpty()) {
            return exactGroups;
        }

        // 2. Prefix / substring match across BOTH vanilla items (assets.json) and custom tags (tagUtil.yml)
        List<Set<String>> groups = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : russianToMaterials.entrySet()) {
            String normKey = normalize(entry.getKey());
            if (normKey.contains(normQuery)) {
                for (String mat : entry.getValue()) {
                    groups.add(Set.of(mat));
                }
            }
        }
        for (Map.Entry<String, List<String>> entry : customTags.entrySet()) {
            String normKey = normalize(entry.getKey());
            if (normKey.contains(normQuery)) {
                groups.add(new HashSet<>(entry.getValue()));
            }
        }
        // Also match raw English material names (e.g. "diamond_sword", "ender_pearl")
        for (String matKey : materialToRussian.keySet()) {
            if (matKey.contains(underscoreQuery)) {
                groups.add(Set.of(matKey));
            }
        }
        // Also allow direct display name substring match if query has >= 2 chars
        if (normQuery.length() >= 2) {
            groups.add(Set.of("name_contains:" + normQuery));
        }
        return groups;
    }

    /**
     * Multi-word tab completions returning ALL matching vanilla Minecraft items (assets.json)
     * AND custom server items/enchants (tagUtil.yml) — no artificial 60-item cutoff.
     */
    @NotNull
    public static List<String> getTabCompletions(String[] args) {
        loadIfNeeded();
        if (args.length < 2) {
            return Collections.emptyList();
        }
        String[] searchParts = Arrays.copyOfRange(args, 1, args.length);
        String rawFull = String.join(" ", searchParts);
        String normFull = normalize(rawFull);
        // Preserve trailing space when user typed "/ah search Алмазный "
        if (!normFull.isEmpty() && rawFull.endsWith(" ")) {
            normFull = normFull + " ";
        }
        String lastToken = args[args.length - 1];
        int startIndex = Math.max(0, rawFull.length() - lastToken.length());

        LinkedHashSet<String> prefixMatches = new LinkedHashSet<>();
        LinkedHashSet<String> wordMatches = new LinkedHashSet<>();

        // Collect ALL vanilla Minecraft items first, then custom items (both without cap)
        collectMatches(russianToMaterial.keySet(), normFull, startIndex, args.length == 2, prefixMatches, wordMatches);
        collectMatches(customTags.keySet(), normFull, startIndex, args.length == 2, prefixMatches, wordMatches);

        List<String> result = new ArrayList<>(prefixMatches.size() + wordMatches.size());
        result.addAll(prefixMatches);
        result.addAll(wordMatches);
        return result;
    }

    private static void collectMatches(
            Collection<String> candidates,
            String normFull,
            int startIndex,
            boolean singleTokenInput,
            LinkedHashSet<String> prefixMatches,
            LinkedHashSet<String> wordMatches
    ) {
        for (String candidate : candidates) {
            String normCandidate = normalize(candidate);
            if (normFull.isEmpty() || normCandidate.startsWith(normFull)) {
                if (startIndex >= candidate.length()) {
                    continue;
                }
                String tail = candidate.substring(startIndex);
                if (tail.startsWith(" ")) {
                    tail = tail.substring(1);
                }
                if (!tail.isEmpty()) {
                    prefixMatches.add(tail);
                }
            } else if (singleTokenInput && !normFull.isEmpty()) {
                // Allow finding "Алмазный меч", "Незеритовый меч" when typing "/ah search меч"
                int spaceIdx = normCandidate.indexOf(' ');
                while (spaceIdx != -1 && spaceIdx + 1 < normCandidate.length()) {
                    if (normCandidate.startsWith(normFull, spaceIdx + 1)) {
                        wordMatches.add(candidate);
                        break;
                    }
                    spaceIdx = normCandidate.indexOf(' ', spaceIdx + 1);
                }
            }
        }
    }
}
