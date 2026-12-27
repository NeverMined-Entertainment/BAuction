package org.by1337.bauction.db.event;

import org.by1337.bauction.db.kernel.Bid;
import org.by1337.bauction.db.kernel.BidItem;
import org.jetbrains.annotations.Nullable;

public class PlaceBidResult {
    public enum Status {
        SUCCESS,
        NOT_FOUND,
        EXPIRED,
        IS_OWNER,
        PRICE_TOO_LOW,
        NOT_ENOUGH_MONEY,
        ERROR
    }

    private final Status status;
    @Nullable
    private final BidItem bidItem;
    @Nullable
    private final Bid previousHighestBid;
    private final double paidAmount;

    public PlaceBidResult(Status status, @Nullable BidItem bidItem, @Nullable Bid previousHighestBid, double paidAmount) {
        this.status = status;
        this.bidItem = bidItem;
        this.previousHighestBid = previousHighestBid;
        this.paidAmount = paidAmount;
    }

    public static PlaceBidResult fail(Status status) {
        return new PlaceBidResult(status, null, null, 0);
    }

    public Status getStatus() {
        return status;
    }

    @Nullable
    public BidItem getBidItem() {
        return bidItem;
    }

    @Nullable
    public Bid getPreviousHighestBid() {
        return previousHighestBid;
    }

    public double getPaidAmount() {
        return paidAmount;
    }
}
