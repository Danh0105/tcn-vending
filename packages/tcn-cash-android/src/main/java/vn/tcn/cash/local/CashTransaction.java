package vn.tcn.cash.local;

/** One local cash sale attempt, from payment to (maybe) confirmed revenue. */
public final class CashTransaction {
    public static final String PAID = "PAID";
    public static final String DELIVERED = "DELIVERED";
    public static final String REVIEW_REQUIRED = "REVIEW_REQUIRED";
    public static final String CANCELLED = "CANCELLED";

    /** Software-simulated payment; never counted as real revenue, however it is later reconciled. */
    public static final String MOCK = "MOCK";
    /** Confirmed from real Mainboard RX2/RX5 evidence with a verified scale factor. Not produced yet. */
    public static final String LIVE = "LIVE";
    /** Confirmed from the VietinBank VietQR notify-bill callback (amount + custCode verified server-side). */
    public static final String BANK_QR = "BANK_QR";

    public final String id;
    public final long ts;
    public final int slot;
    public final String productName;
    public final long price;
    public final long received;
    public final long changeDue;
    public final String status;
    public final String source;
    public final boolean revenueConfirmed;
    public final Long deliveredAt;

    public CashTransaction(String id, long ts, int slot, String productName, long price, long received,
                            long changeDue, String status, String source, boolean revenueConfirmed, Long deliveredAt) {
        this.id = id;
        this.ts = ts;
        this.slot = slot;
        this.productName = productName;
        this.price = price;
        this.received = received;
        this.changeDue = changeDue;
        this.status = status;
        this.source = source;
        this.revenueConfirmed = revenueConfirmed;
        this.deliveredAt = deliveredAt;
    }
}
