package org.by1337.bauction.db.kernel;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.Main;
import org.by1337.bauction.api.auc.ItemHolder;
import org.by1337.bauction.api.serialize.SerializableToByteArray;
import org.by1337.bauction.api.util.UniqueName;
import org.by1337.bauction.hook.lootpool.LootPoolCategoryBridge;
import org.by1337.bauction.lang.Lang;
import org.by1337.bauction.serialize.SerializeUtils;
import org.by1337.bauction.util.auction.TagUtil;
import org.by1337.bauction.util.common.NumberUtil;
import org.by1337.bauction.util.id.CUniqueName;
import org.by1337.blib.BLib;
import org.by1337.blib.chat.placeholder.Placeholder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

public class BidItem extends Placeholder implements SerializableToByteArray, ItemHolder {
    private final UniqueName uniqueName;
    private final UUID sellerUuid;
    private final String sellerName;
    private final String item;
    private final boolean compressed;
    private final Set<String> tags;
    private final Material material;
    private final int amount;
    private final double startPrice;
    private volatile double currentPrice;
    private final double step;
    private final long createTime;
    private volatile long expiryTime;
    private final String server;
    @Nullable
    private transient ItemStack itemStack;

    public BidItem(
            @NotNull UniqueName uniqueName,
            @NotNull UUID sellerUuid,
            @NotNull String sellerName,
            @NotNull String item,
            boolean compressed,
            @NotNull Set<String> tags,
            @NotNull Material material,
            int amount,
            double startPrice,
            double currentPrice,
            double step,
            long createTime,
            long expiryTime,
            @NotNull String server,
            @Nullable ItemStack itemStack
    ) {
        this.uniqueName = uniqueName;
        this.sellerUuid = sellerUuid;
        this.sellerName = sellerName;
        this.item = item;
        this.compressed = compressed;
        this.tags = Collections.unmodifiableSet(new HashSet<>(tags));
        this.material = material;
        this.amount = amount;
        this.startPrice = startPrice;
        this.currentPrice = currentPrice;
        this.step = step;
        this.createTime = createTime;
        this.expiryTime = expiryTime;
        this.server = server;
        this.itemStack = itemStack;
        init();
    }

    public BidItem(@NotNull Player seller, @NotNull ItemStack itemStack, double startPrice, double step, long durationMs) {
        var pair = SellItem.serializeItemStack(itemStack);
        this.uniqueName = Main.getUniqueNameGenerator().getNextCombination();
        this.sellerUuid = seller.getUniqueId();
        this.sellerName = seller.getName();
        this.item = pair.getLeft();
        this.compressed = pair.getRight();
        this.tags = Collections.unmodifiableSet(TagUtil.getTags(itemStack));
        this.material = itemStack.getType();
        this.amount = itemStack.getAmount();
        this.startPrice = startPrice;
        this.currentPrice = startPrice;
        this.step = step;
        this.createTime = System.currentTimeMillis();
        this.expiryTime = this.createTime + durationMs;
        this.server = Main.getServerId();
        this.itemStack = itemStack.clone();
        init();
    }

    private void init() {
        registerPlaceholder("{id}", () -> uniqueName.getKey());
        registerPlaceholder("{seller_uuid}", sellerUuid::toString);
        registerPlaceholder("{seller_name}", () -> sellerName);
        registerPlaceholder("{start_price}", () -> NumberUtil.format(startPrice));
        registerPlaceholder("{start_price_format}", () -> NumberUtil.formatPrice(startPrice));
        registerPlaceholder("{current_price}", () -> NumberUtil.format(currentPrice));
        registerPlaceholder("{current_price_format}", () -> NumberUtil.formatPrice(currentPrice));
        registerPlaceholder("{step}", () -> NumberUtil.format(step));
        registerPlaceholder("{step_format}", () -> NumberUtil.formatPrice(step));
        registerPlaceholder("{expires}", () -> Main.getTimeUtil().getFormat(expiryTime));
        registerPlaceholder("{amount}", () -> String.valueOf(amount));
        registerPlaceholder("{item_name}", () -> {
            ItemStack st = getItemStack();
            if (st.getItemMeta() != null && st.getItemMeta().hasDisplayName()) {
                return st.getItemMeta().getDisplayName();
            }
            return Lang.getMessage(material.name().toLowerCase(Locale.ENGLISH));
        });
        registerPlaceholder("{item_categories}", () ->
                String.join("&f, &#00D8FF", LootPoolCategoryBridge.getItemCategoryDisplayNames(getItemStack(), tags))
        );
        registerPlaceholder("{bids_count}", () ->
                String.valueOf(Main.getStorage() != null ? Main.getStorage().getBidsCountForItem(uniqueName) : 0)
        );
    }

    public static BidItem fromResultSet(ResultSet rs) throws SQLException {
        String rawTags = rs.getString("tags");
        Set<String> parsedTags = new HashSet<>();
        if (rawTags != null && !rawTags.isEmpty()) {
            for (String s : rawTags.split(",")) {
                if (!s.isEmpty()) parsedTags.add(s);
            }
        }
        return new BidItem(
                new CUniqueName(rs.getString("uuid")),
                UUID.fromString(rs.getString("seller_uuid")),
                rs.getString("seller_name"),
                rs.getString("item"),
                rs.getBoolean("compressed"),
                parsedTags,
                Material.valueOf(rs.getString("material")),
                rs.getInt("amount"),
                rs.getDouble("start_price"),
                rs.getDouble("current_price"),
                rs.getDouble("step"),
                rs.getLong("create_time"),
                rs.getLong("expiry_time"),
                rs.getString("server"),
                null
        );
    }

    @Override
    public byte[] getBytes() throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             DataOutputStream data = new DataOutputStream(out)) {
            data.writeUTF(uniqueName.getKey());
            SerializeUtils.writeUUID(sellerUuid, data);
            data.writeUTF(sellerName);
            data.writeUTF(item);
            data.writeBoolean(compressed);
            SerializeUtils.writeCollectionToStream(data, tags);
            data.writeUTF(material.name());
            data.writeInt(amount);
            data.writeDouble(startPrice);
            data.writeDouble(currentPrice);
            data.writeDouble(step);
            data.writeLong(createTime);
            data.writeLong(expiryTime);
            data.writeUTF(server);
            data.flush();
            return out.toByteArray();
        }
    }

    public static BidItem fromBytes(byte[] arr) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(arr))) {
            UniqueName uniqueName = new CUniqueName(in.readUTF());
            UUID sellerUuid = SerializeUtils.readUUID(in);
            String sellerName = in.readUTF();
            String item = in.readUTF();
            boolean compressed = in.readBoolean();
            Set<String> tags = new HashSet<>(SerializeUtils.readCollectionFromStream(in));
            Material material = Material.valueOf(in.readUTF());
            int amount = in.readInt();
            double startPrice = in.readDouble();
            double currentPrice = in.readDouble();
            double step = in.readDouble();
            long createTime = in.readLong();
            long expiryTime = in.readLong();
            String server = in.readUTF();
            return new BidItem(uniqueName, sellerUuid, sellerName, item, compressed, tags, material, amount,
                    startPrice, currentPrice, step, createTime, expiryTime, server, null);
        }
    }

    @Override
    public ItemStack getItemStack() {
        if (itemStack == null) {
            if (compressed) {
                itemStack = BLib.getApi().getItemStackSerialize().decompressAndDeserialize(item);
            } else {
                itemStack = BLib.getApi().getItemStackSerialize().deserialize(item);
            }
        }
        return itemStack.clone();
    }

    public boolean isValid() {
        return uniqueName != null && sellerUuid != null && sellerName != null && item != null && material != null;
    }

    public UniqueName getUniqueName() {
        return uniqueName;
    }

    public UUID getSellerUuid() {
        return sellerUuid;
    }

    public String getSellerName() {
        return sellerName;
    }

    public String getItem() {
        return item;
    }

    public boolean isCompressed() {
        return compressed;
    }

    public Set<String> getTags() {
        return tags;
    }

    public Material getMaterial() {
        return material;
    }

    public int getAmount() {
        return amount;
    }

    public double getStartPrice() {
        return startPrice;
    }

    public double getCurrentPrice() {
        return currentPrice;
    }

    public void setCurrentPrice(double currentPrice) {
        this.currentPrice = currentPrice;
    }

    public double getStep() {
        return step;
    }

    public long getCreateTime() {
        return createTime;
    }

    public long getExpiryTime() {
        return expiryTime;
    }

    public void setExpiryTime(long expiryTime) {
        this.expiryTime = expiryTime;
    }

    public String getServer() {
        return server;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BidItem bidItem)) return false;
        return Objects.equals(uniqueName, bidItem.uniqueName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(uniqueName);
    }
}
