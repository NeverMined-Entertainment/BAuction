package org.by1337.bauction.lang;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.by1337.bauction.assets.AssetsManager;
import org.by1337.bauction.search.ItemNameUtil;
import org.by1337.blib.configuration.YamlContext;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;

public class Lang {
    private static final HashMap<String, String> messages = new HashMap<>();
    private static AssetsManager assetsManager;

    public static void load(Plugin plugin, AssetsManager assetsManager) {
        messages.clear();
        Lang.assetsManager = assetsManager;
        File file = new File(plugin.getDataFolder().getPath() + "/message.yml");
        if (!file.exists()) {
            plugin.saveResource("message.yml", true);
        }
        YamlContext context = new YamlContext(YamlConfiguration.loadConfiguration(file));
        messages.putAll(context.getMap("messages", String.class));
    }

    public static String getMessage(String s) {
        String str = messages.get(s);
        if (str != null) {
            return str;
        }
        String fromAssets = ItemNameUtil.getMaterialToRussian().get(s.toLowerCase(Locale.ENGLISH));
        if (fromAssets != null) {
            return fromAssets;
        }
        if (assetsManager != null && assetsManager.getItemNames() != null) {
            str = assetsManager.getItemNames().getTranslation().get(s);
            if (str != null) {
                return str;
            }
        }
        Material mat = Material.matchMaterial(s);
        if (mat != null) {
            return ItemNameUtil.getLocalizedItemName(mat);
        }
        return "missing message '" + s + "' in message.yml!";
    }

    public static String getMessageOrDefault(String key, String fallback) {
        String str = messages.get(key);
        return (str != null && !str.isEmpty()) ? str : fallback;
    }
}
