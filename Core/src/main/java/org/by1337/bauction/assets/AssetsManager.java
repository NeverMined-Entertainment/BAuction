package org.by1337.bauction.assets;

import org.bukkit.plugin.Plugin;
import org.by1337.bauction.search.ItemNameUtil;
import org.by1337.blib.nbt.NBTParser;
import org.by1337.blib.nbt.NBTToString;
import org.by1337.blib.nbt.NBTToStringStyle;
import org.by1337.blib.nbt.impl.CompoundTag;
import org.by1337.blib.util.Version;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

public class AssetsManager {
    private final Plugin plugin;
    private final File dataFolder;
    private final String locale;
    private final ItemNames itemNames;

    public AssetsManager(Plugin plugin, String locale) throws IOException {
        this.plugin = plugin;
        this.dataFolder = new File(plugin.getDataFolder(), "assets");
        this.locale = locale;
        if (!dataFolder.mkdirs() && !dataFolder.exists())
            throw new IllegalStateException("Failed to create directory!");
        itemNames = new ItemNames();
    }

    public ItemNames getItemNames() {
        return itemNames;
    }

    public class ItemNames {
        private Map<String, String> translation = new HashMap<>();
        private Map<String, String> translationTabCompleterStyle = new HashMap<>();

        public ItemNames() {
            // Load bundled assets.json translations first (offline-safe & exact LiteAuction Russian names)
            ItemNameUtil.load(plugin);
            Map<String, String> bundled = ItemNameUtil.getMaterialToRussian();
            if (!bundled.isEmpty()) {
                for (Map.Entry<String, String> entry : bundled.entrySet()) {
                    String lower = entry.getValue().toLowerCase(Locale.ROOT);
                    translation.put(entry.getKey(), lower);
                    translationTabCompleterStyle.put(entry.getKey(), lower.replace(" ", "_"));
                }
                return;
            }
            if (!locale.contains("_")) {
                plugin.getLogger().log(Level.WARNING, "Invalid locale syntax: " + locale);
                return;
            }
            try {
                downloadAndApply();
            } catch (Throwable e) {
                plugin.getLogger().log(Level.WARNING, "Failed to download lang assets, continuing with bundled names", e);
            }
        }

        private void downloadAndApply() throws IOException {
            File f = AssetsDownloader.downloadFrom(
                    AssetsDownloader.SITE + "/" + Version.VERSION.getVer() + "/" + AssetsDownloader.LANG_PATH + "/" + locale + ".json",
                    new File(dataFolder, locale + ".json")
            ).join();

            CompoundTag compoundTag = NBTParser.parseAsCompoundTag(Files.readString(f.toPath(), StandardCharsets.UTF_8));
            if (clear(compoundTag)) {
                compoundTag.putString("_fixed_", "true");
                Files.writeString(f.toPath(),
                        NBTToString.toString(compoundTag, NBTToStringStyle.JSON_STYLE_COMPACT)
                );
            }
            compoundTag.remove("_fixed_");
            translation = new HashMap<>(compoundTag.getTags().size());
            translationTabCompleterStyle = new HashMap<>(compoundTag.getTags().size());
            for (String s : compoundTag.getTags().keySet()) {
                translationTabCompleterStyle.put(s, compoundTag.getAsString(s).toLowerCase().replace(" ", "_"));
                translation.put(s, compoundTag.getAsString(s).toLowerCase());
            }
        }

        private boolean clear(CompoundTag compoundTag) {
            if (compoundTag.has("_fixed_")) {
                return false;
            }
            boolean hasRemoved = false;
            for (String s : compoundTag.getTags().keySet().toArray(new String[0])) {
                if (!s.startsWith("item.minecraft.") && !s.startsWith("block.minecraft.")) {
                    compoundTag.remove(s);
                    hasRemoved = true;
                } else if (
                        (s.startsWith("block.minecraft.") && s.substring("block.minecraft.".length()).contains(".")) ||
                        (s.startsWith("item.minecraft.") && s.substring("item.minecraft.".length()).contains("."))
                ) {
                    compoundTag.remove(s);
                    hasRemoved = true;
                }
            }
            if (hasRemoved) {
                for (String s : compoundTag.getTags().keySet().toArray(new String[0])) {
                    var data = compoundTag.getAsString(s);
                    compoundTag.remove(s);
                    if (s.startsWith("block.minecraft.")) {
                        s = s.substring("block.minecraft.".length());
                    } else {
                        s = s.substring("item.minecraft.".length());
                    }
                    compoundTag.putString(s, data);
                }
            }
            return hasRemoved;
        }

        public Map<String, String> getTranslation() {
            return translation;
        }

        public Map<String, String> getTranslationTabCompleterStyle() {
            return translationTabCompleterStyle;
        }
    }
}
