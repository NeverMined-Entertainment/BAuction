package org.by1337.bauction.config;

import org.bukkit.configuration.ConfigurationSection;
import org.by1337.bauction.boost.BoostManager;
import org.by1337.bauction.util.auction.Category;
import org.by1337.bauction.util.auction.Sorting;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.bauction.util.config.ConfigUtil;
import org.by1337.blib.configuration.YamlContext;
import org.by1337.blib.util.NameKey;

import java.util.*;

public class Config {
    private YamlContext message;
    private YamlContext sorting;
    private YamlContext config;
    private Map<NameKey, Sorting> sortingMap;
    private Map<NameKey, Category> categoryMap;
    private int maxSlots;
    private long defaultSellTime;
    private BoostManager boostManager;
    private boolean allowBuyCount;
    private int itemMaxSize;
    private int compressIfMoreThan;
    private int maximumUncompressedItemSize;
    private boolean logging;
    private String homeMenu;
    private String playerItemsViewMenu;
    private String bidsMenu;
    private String bidsForSaleMenu;
    private String removeItemMenu;
    private String removeBidItemMenu;
    private String lang;

    // HolyWorld / LiteAuction feature settings
    private boolean enableBids;
    private String currencySymbol;
    private long offerMinPrice;
    private long offerMaxPrice;
    private long bidsMinTimeSeconds;
    private long bidsMaxTimeSeconds;
    private long bidsDefaultTimeSeconds;
    private double bidsStepPercent;
    private long bidsAntiSnipeThresholdMs;
    private long bidsAntiSnipeExtendMs;
    private boolean sellOnlyEmptyShulkers;
    private boolean autoSellEnabled;
    private long autoSellDefaultPrice;
    private long autoSellConfirmTimeoutMs;
    private List<String> autoSellPermissions;
    private String lootPoolCategoryPrefix;
    private Map<String, String> lootPoolCategoryNames;
    private boolean noMoneyBarrierEnabled;
    private String noMoneyBarrierName;
    private String boughtBarrierName;

    public Config() {
        reload();
    }

    public void reload() {
        loadConfigs();
        sortingMap = new LinkedHashMap<>();
        categoryMap = new LinkedHashMap<>();
        sorting.getMap("sorting", Sorting.class).values().stream()
                .sorted(Sorting::compareTo)
                .forEach(sorting1 -> sortingMap.put(sorting1.nameKey(), sorting1));
        sorting.getMap("categories", Category.class).values().stream()
                .sorted(Category::compareTo)
                .forEach(category -> categoryMap.put(category.nameKey(), category));

        maxSlots = config.getAsInteger("default-slots", 5);
        defaultSellTime = NumberUtil.getTime(config.getAsString("default-offer-time", "12h"));

        boostManager = new BoostManager(config);

        allowBuyCount = config.getAsBoolean("allow-buy-count", true);
        itemMaxSize = config.getAsInteger("item-max-size", 70_000);
        compressIfMoreThan = config.getAsInteger("compress-if-more-than", 30_000);
        maximumUncompressedItemSize = config.getAsInteger("maximum-uncompressed-item-size", 350000);
        logging = config.getAsBoolean("logging", false);
        homeMenu = config.getAsString("home-menu", "home");
        playerItemsViewMenu = config.getAsString("player-items-view-menu", "playerItemsView");
        bidsMenu = config.getAsString("bids-menu", "bids");
        bidsForSaleMenu = config.getAsString("bids-for-sale-menu", "bidsForSale");
        removeItemMenu = config.getAsString("remove-item-menu", "removeItem");
        removeBidItemMenu = config.getAsString("remove-bid-item-menu", "removeBidItem");
        lang = config.getAsString("lang", "ru_ru");

        enableBids = config.getAsBoolean("enable-bids", true);
        currencySymbol = config.getAsString("currency-symbol", "¤");
        offerMinPrice = config.getAsLong("offer-min-price", 10L);
        offerMaxPrice = config.getAsLong("offer-max-price", 1_000_000_000L);

        bidsMinTimeSeconds = config.getAsLong("bids.min-time-seconds", 300L);
        bidsMaxTimeSeconds = config.getAsLong("bids.max-time-seconds", 86400L);
        bidsDefaultTimeSeconds = config.getAsLong("bids.default-time-seconds", 86400L);
        bidsStepPercent = config.getAsDouble("bids.step-percent", 0.1D);
        bidsAntiSnipeThresholdMs = config.getAsLong("bids.anti-snipe-threshold-seconds", 5L) * 1000L;
        bidsAntiSnipeExtendMs = config.getAsLong("bids.anti-snipe-extend-seconds", 30L) * 1000L;

        sellOnlyEmptyShulkers = config.getAsBoolean("sell-only-empty-shulkers", true);

        autoSellEnabled = config.getAsBoolean("auto-sell.enabled", true);
        autoSellDefaultPrice = config.getAsLong("auto-sell.default-price", 500L);
        autoSellConfirmTimeoutMs = config.getAsLong("auto-sell.confirm-timeout-seconds", 30L) * 1000L;
        List<String> perms = config.getList("auto-sell.permissions", String.class, Collections.emptyList());
        if (perms.isEmpty()) {
            autoSellPermissions = List.of("premium.auction.sell-auto", "premium.auction.extra-slots", "bauc.sell.auto");
        } else {
            autoSellPermissions = new ArrayList<>(perms);
        }

        lootPoolCategoryPrefix = config.getAsString("lootpool.category-prefix", "ah-cat-");
        lootPoolCategoryNames = new LinkedHashMap<>();
        ConfigurationSection lpNamesSec = config.getHandle().getConfigurationSection("lootpool.category-names");
        if (lpNamesSec != null) {
            for (String k : lpNamesSec.getKeys(false)) {
                String v = lpNamesSec.getString(k);
                if (v != null && !v.isBlank()) {
                    lootPoolCategoryNames.put(k, v);
                }
            }
        }

        noMoneyBarrierEnabled = config.getAsBoolean("barriers.no-money-enable", true);
        noMoneyBarrierName = config.getAsString("barriers.no-money-name", "&#FF2222▶ &#D5DBDCУ вас &#FF2222нет денег &#D5DBDCна это!");
        boughtBarrierName = config.getAsString("barriers.bought-name", "&#FF2222▶ &#D5DBDCЭтот предмет &#FF2222уже купили&#D5DBDC!");
    }

    public void loadConfigs() {
        message = ConfigUtil.load("message.yml");
        sorting = ConfigUtil.load("sorting.yml");
        config = ConfigUtil.load("config.yml");
        ConfigUtil.trySave("menu/README.yml1");
    }

    public YamlContext getMessage() {
        return message;
    }

    public YamlContext getSorting() {
        return sorting;
    }

    public YamlContext getConfig() {
        return config;
    }

    public Map<NameKey, Sorting> getSortingMap() {
        return sortingMap;
    }

    public Map<NameKey, Category> getCategoryMap() {
        return categoryMap;
    }

    public int getMaxSlots() {
        return maxSlots;
    }

    public long getDefaultSellTime() {
        return defaultSellTime;
    }

    public BoostManager getBoostManager() {
        return boostManager;
    }

    public boolean isAllowBuyCount() {
        return allowBuyCount;
    }

    public int getItemMaxSize() {
        return itemMaxSize;
    }

    public int getCompressIfMoreThan() {
        return compressIfMoreThan;
    }

    public int getMaximumUncompressedItemSize() {
        return maximumUncompressedItemSize;
    }

    public boolean isLogging() {
        return logging;
    }

    public String getHomeMenu() {
        return homeMenu;
    }

    public String getPlayerItemsViewMenu() {
        return playerItemsViewMenu;
    }

    public String getBidsMenu() {
        return bidsMenu;
    }

    public String getBidsForSaleMenu() {
        return bidsForSaleMenu;
    }

    public String getRemoveItemMenu() {
        return removeItemMenu;
    }

    public String getRemoveBidItemMenu() {
        return removeBidItemMenu;
    }

    public String getLang() {
        return lang;
    }

    public boolean isEnableBids() {
        return enableBids;
    }

    public String getCurrencySymbol() {
        return currencySymbol;
    }

    public long getOfferMinPrice() {
        return offerMinPrice;
    }

    public long getOfferMaxPrice() {
        return offerMaxPrice;
    }

    public long getBidsMinTimeSeconds() {
        return bidsMinTimeSeconds;
    }

    public long getBidsMaxTimeSeconds() {
        return bidsMaxTimeSeconds;
    }

    public long getBidsDefaultTimeSeconds() {
        return bidsDefaultTimeSeconds;
    }

    public double getBidsStepPercent() {
        return bidsStepPercent;
    }

    public long getBidsAntiSnipeThresholdMs() {
        return bidsAntiSnipeThresholdMs;
    }

    public long getBidsAntiSnipeExtendMs() {
        return bidsAntiSnipeExtendMs;
    }

    public boolean isSellOnlyEmptyShulkers() {
        return sellOnlyEmptyShulkers;
    }

    public boolean isAutoSellEnabled() {
        return autoSellEnabled;
    }

    public long getAutoSellDefaultPrice() {
        return autoSellDefaultPrice;
    }

    public long getAutoSellConfirmTimeoutMs() {
        return autoSellConfirmTimeoutMs;
    }

    public List<String> getAutoSellPermissions() {
        return autoSellPermissions;
    }

    public String getLootPoolCategoryPrefix() {
        return lootPoolCategoryPrefix;
    }

    public Map<String, String> getLootPoolCategoryNames() {
        return lootPoolCategoryNames;
    }

    public boolean isNoMoneyBarrierEnabled() {
        return noMoneyBarrierEnabled;
    }

    public String getNoMoneyBarrierName() {
        return noMoneyBarrierName;
    }

    public String getBoughtBarrierName() {
        return boughtBarrierName;
    }
}
