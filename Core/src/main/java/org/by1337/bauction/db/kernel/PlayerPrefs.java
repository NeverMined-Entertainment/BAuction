package org.by1337.bauction.db.kernel;

import org.by1337.bauction.api.serialize.SerializableToByteArray;
import org.by1337.bauction.serialize.SerializeUtils;
import org.jetbrains.annotations.NotNull;

import java.io.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

public class PlayerPrefs implements SerializableToByteArray {
    public static final String MODE_MARKET = "MARKET";
    public static final String MODE_BIDS = "BIDS";

    private final UUID uuid;
    private volatile boolean soundEnabled;
    private volatile String mode;
    private volatile String categoryKey;
    private volatile String marketSortingKey;
    private volatile String bidsSortingKey;

    public PlayerPrefs(@NotNull UUID uuid) {
        this(uuid, true, MODE_MARKET, "any", "", "");
    }

    public PlayerPrefs(
            @NotNull UUID uuid,
            boolean soundEnabled,
            @NotNull String mode,
            @NotNull String categoryKey,
            @NotNull String marketSortingKey,
            @NotNull String bidsSortingKey
    ) {
        this.uuid = uuid;
        this.soundEnabled = soundEnabled;
        this.mode = mode;
        this.categoryKey = categoryKey;
        this.marketSortingKey = marketSortingKey;
        this.bidsSortingKey = bidsSortingKey;
    }

    public static PlayerPrefs fromResultSet(ResultSet rs) throws SQLException {
        return new PlayerPrefs(
                UUID.fromString(rs.getString("uuid")),
                rs.getBoolean("sound_enabled"),
                rs.getString("mode"),
                rs.getString("category_key"),
                rs.getString("market_sorting_key"),
                rs.getString("bids_sorting_key")
        );
    }

    @Override
    public byte[] getBytes() throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             DataOutputStream data = new DataOutputStream(out)) {
            SerializeUtils.writeUUID(uuid, data);
            data.writeBoolean(soundEnabled);
            data.writeUTF(mode == null ? MODE_MARKET : mode);
            data.writeUTF(categoryKey == null ? "any" : categoryKey);
            data.writeUTF(marketSortingKey == null ? "" : marketSortingKey);
            data.writeUTF(bidsSortingKey == null ? "" : bidsSortingKey);
            data.flush();
            return out.toByteArray();
        }
    }

    public static PlayerPrefs fromBytes(byte[] arr) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(arr))) {
            UUID uuid = SerializeUtils.readUUID(in);
            boolean sound = in.readBoolean();
            String mode = in.readUTF();
            String cat = in.readUTF();
            String marketSort = in.readUTF();
            String bidsSort = in.readUTF();
            return new PlayerPrefs(uuid, sound, mode, cat, marketSort, bidsSort);
        }
    }

    public UUID getUuid() {
        return uuid;
    }

    public boolean isSoundEnabled() {
        return soundEnabled;
    }

    public void setSoundEnabled(boolean soundEnabled) {
        this.soundEnabled = soundEnabled;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getCategoryKey() {
        return categoryKey;
    }

    public void setCategoryKey(String categoryKey) {
        this.categoryKey = categoryKey;
    }

    public String getMarketSortingKey() {
        return marketSortingKey;
    }

    public void setMarketSortingKey(String marketSortingKey) {
        this.marketSortingKey = marketSortingKey;
    }

    public String getBidsSortingKey() {
        return bidsSortingKey;
    }

    public void setBidsSortingKey(String bidsSortingKey) {
        this.bidsSortingKey = bidsSortingKey;
    }
}
