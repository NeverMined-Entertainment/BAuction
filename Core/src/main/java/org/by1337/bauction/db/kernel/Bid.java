package org.by1337.bauction.db.kernel;

import org.by1337.bauction.api.serialize.SerializableToByteArray;
import org.by1337.bauction.serialize.SerializeUtils;
import org.jetbrains.annotations.NotNull;

import java.io.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;

public class Bid implements SerializableToByteArray {
    private final String bidItemKey;
    private final UUID bidderUuid;
    private final String bidderName;
    private final double price;
    private final long timestamp;

    public Bid(@NotNull String bidItemKey, @NotNull UUID bidderUuid, @NotNull String bidderName, double price, long timestamp) {
        this.bidItemKey = bidItemKey;
        this.bidderUuid = bidderUuid;
        this.bidderName = bidderName;
        this.price = price;
        this.timestamp = timestamp;
    }

    public static Bid fromResultSet(ResultSet rs) throws SQLException {
        return new Bid(
                rs.getString("bid_item_uuid"),
                UUID.fromString(rs.getString("bidder_uuid")),
                rs.getString("bidder_name"),
                rs.getDouble("price"),
                rs.getLong("timestamp")
        );
    }

    @Override
    public byte[] getBytes() throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             DataOutputStream data = new DataOutputStream(out)) {
            data.writeUTF(bidItemKey);
            SerializeUtils.writeUUID(bidderUuid, data);
            data.writeUTF(bidderName);
            data.writeDouble(price);
            data.writeLong(timestamp);
            data.flush();
            return out.toByteArray();
        }
    }

    public static Bid fromBytes(byte[] arr) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(arr))) {
            String key = in.readUTF();
            UUID uuid = SerializeUtils.readUUID(in);
            String name = in.readUTF();
            double price = in.readDouble();
            long ts = in.readLong();
            return new Bid(key, uuid, name, price, ts);
        }
    }

    public String getBidItemKey() {
        return bidItemKey;
    }

    public UUID getBidderUuid() {
        return bidderUuid;
    }

    public String getBidderName() {
        return bidderName;
    }

    public double getPrice() {
        return price;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Bid bid)) return false;
        return Double.compare(price, bid.price) == 0
                && timestamp == bid.timestamp
                && Objects.equals(bidItemKey, bid.bidItemKey)
                && Objects.equals(bidderUuid, bid.bidderUuid);
    }

    @Override
    public int hashCode() {
        return Objects.hash(bidItemKey, bidderUuid, price, timestamp);
    }
}
