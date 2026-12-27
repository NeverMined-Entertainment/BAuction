package org.by1337.bauction.db.kernel;

import org.bukkit.inventory.ItemStack;
import org.by1337.bauction.api.serialize.SerializableToByteArray;
import org.by1337.bauction.serialize.SerializeUtils;
import org.by1337.blib.BLib;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

public class HistoryItem implements SerializableToByteArray {
    private final String id;
    private final UUID sellerUuid;
    private final String sellerName;
    private final UUID buyerUuid;
    private final String buyerName;
    private final String item;
    private final boolean compressed;
    private final int amount;
    private final double totalPrice;
    private final long timestamp;
    private volatile boolean displayed;
    @Nullable
    private transient ItemStack itemStack;

    public HistoryItem(
            @NotNull String id,
            @NotNull UUID sellerUuid,
            @NotNull String sellerName,
            @NotNull UUID buyerUuid,
            @NotNull String buyerName,
            @NotNull String item,
            boolean compressed,
            int amount,
            double totalPrice,
            long timestamp,
            boolean displayed
    ) {
        this.id = id;
        this.sellerUuid = sellerUuid;
        this.sellerName = sellerName;
        this.buyerUuid = buyerUuid;
        this.buyerName = buyerName;
        this.item = item;
        this.compressed = compressed;
        this.amount = amount;
        this.totalPrice = totalPrice;
        this.timestamp = timestamp;
        this.displayed = displayed;
    }

    public static HistoryItem fromResultSet(ResultSet rs) throws SQLException {
        return new HistoryItem(
                rs.getString("id"),
                UUID.fromString(rs.getString("seller_uuid")),
                rs.getString("seller_name"),
                UUID.fromString(rs.getString("buyer_uuid")),
                rs.getString("buyer_name"),
                rs.getString("item"),
                rs.getBoolean("compressed"),
                rs.getInt("amount"),
                rs.getDouble("total_price"),
                rs.getLong("timestamp"),
                rs.getBoolean("displayed")
        );
    }

    @Override
    public byte[] getBytes() throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             DataOutputStream data = new DataOutputStream(out)) {
            data.writeUTF(id);
            SerializeUtils.writeUUID(sellerUuid, data);
            data.writeUTF(sellerName);
            SerializeUtils.writeUUID(buyerUuid, data);
            data.writeUTF(buyerName);
            data.writeUTF(item);
            data.writeBoolean(compressed);
            data.writeInt(amount);
            data.writeDouble(totalPrice);
            data.writeLong(timestamp);
            data.writeBoolean(displayed);
            data.flush();
            return out.toByteArray();
        }
    }

    public static HistoryItem fromBytes(byte[] arr) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(arr))) {
            String id = in.readUTF();
            UUID sellerUuid = SerializeUtils.readUUID(in);
            String sellerName = in.readUTF();
            UUID buyerUuid = SerializeUtils.readUUID(in);
            String buyerName = in.readUTF();
            String item = in.readUTF();
            boolean compressed = in.readBoolean();
            int amount = in.readInt();
            double totalPrice = in.readDouble();
            long timestamp = in.readLong();
            boolean displayed = in.readBoolean();
            return new HistoryItem(id, sellerUuid, sellerName, buyerUuid, buyerName, item, compressed, amount, totalPrice, timestamp, displayed);
        }
    }

    public ItemStack getItemStack() {
        if (itemStack == null) {
            if (compressed) {
                itemStack = BLib.getApi().getItemStackSerialize().decompressAndDeserialize(item);
            } else {
                itemStack = BLib.getApi().getItemStackSerialize().deserialize(item);
            }
        }
        ItemStack clone = itemStack.clone();
        clone.setAmount(Math.max(1, Math.min(amount, clone.getMaxStackSize())));
        return clone;
    }

    public String getId() {
        return id;
    }

    public UUID getSellerUuid() {
        return sellerUuid;
    }

    public String getSellerName() {
        return sellerName;
    }

    public UUID getBuyerUuid() {
        return buyerUuid;
    }

    public String getBuyerName() {
        return buyerName;
    }

    public String getItem() {
        return item;
    }

    public boolean isCompressed() {
        return compressed;
    }

    public int getAmount() {
        return amount;
    }

    public double getTotalPrice() {
        return totalPrice;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public boolean isDisplayed() {
        return displayed;
    }

    public void setDisplayed(boolean displayed) {
        this.displayed = displayed;
    }
}
