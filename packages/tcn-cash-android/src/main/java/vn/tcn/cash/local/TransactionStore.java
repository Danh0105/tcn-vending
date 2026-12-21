package vn.tcn.cash.local;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Local sale ledger. Revenue only counts once delivery is confirmed, never at payment time. */
public final class TransactionStore {
    private final LocalCashDb db;

    public TransactionStore(Context context) {
        db = LocalCashDb.open(context);
    }

    /** Records a collected payment before any vend attempt is made. Status starts PAID. */
    public String recordPaid(int slot, String productName, long price, long received, long changeDue, String source) {
        String id = UUID.randomUUID().toString();
        ContentValues values = new ContentValues();
        values.put("id", id);
        values.put("ts", System.currentTimeMillis());
        values.put("slot", slot);
        values.put("product_name", productName);
        values.put("price", price);
        values.put("received", received);
        values.put("change_due", changeDue);
        values.put("status", CashTransaction.PAID);
        values.put("source", source);
        values.put("revenue_confirmed", 0);
        db.getWritableDatabase().insertWithOnConflict("cash_transactions", null, values, SQLiteDatabase.CONFLICT_REPLACE);
        return id;
    }

    /** Records a blocked overpayment with no vend attempt; needs operator reconciliation. */
    public String recordReviewRequired(int slot, String productName, long price, long received, long changeDue,
                                        String source) {
        String id = recordPaid(slot, productName, price, received, changeDue, source);
        markStatus(id, CashTransaction.REVIEW_REQUIRED, null, false);
        return id;
    }

    public CashTransaction get(String id) {
        Cursor cursor = db.getReadableDatabase().query("cash_transactions", null, "id = ?",
                new String[]{id}, null, null, null);
        try {
            return cursor.moveToFirst() ? fromCursor(cursor) : null;
        } finally {
            cursor.close();
        }
    }

    /** Only call after the Mainboard confirms dispensing succeeded: this is the sole revenue trigger. */
    public void markDelivered(String id) {
        markStatus(id, CashTransaction.DELIVERED, System.currentTimeMillis(), true);
    }

    public void markReviewRequired(String id) {
        markStatus(id, CashTransaction.REVIEW_REQUIRED, null, false);
    }

    /** Safe restart recovery: a PAID row stuck past maxAgeMs (app/device restarted mid-vend) can no longer
     *  be trusted to resolve itself, so it moves to REVIEW_REQUIRED instead of staying silently lost. */
    public int sweepStalePaid(long maxAgeMs) {
        ContentValues values = new ContentValues();
        values.put("status", CashTransaction.REVIEW_REQUIRED);
        return db.getWritableDatabase().update("cash_transactions", values,
                "status = ? AND ts < ?",
                new String[]{CashTransaction.PAID, String.valueOf(System.currentTimeMillis() - maxAgeMs)});
    }

    public void reconcile(String id) {
        ContentValues values = new ContentValues();
        values.put("status", CashTransaction.DELIVERED);
        values.put("revenue_confirmed", 1);
        values.put("delivered_at", System.currentTimeMillis());
        db.getWritableDatabase().update("cash_transactions", values, "id = ?", new String[]{id});
    }

    private void markStatus(String id, String status, Long deliveredAt, boolean revenueConfirmed) {
        ContentValues values = new ContentValues();
        values.put("status", status);
        values.put("revenue_confirmed", revenueConfirmed ? 1 : 0);
        if (deliveredAt != null) values.put("delivered_at", deliveredAt);
        db.getWritableDatabase().update("cash_transactions", values, "id = ?", new String[]{id});
    }

    public List<CashTransaction> recent(int limit) {
        List<CashTransaction> rows = new ArrayList<CashTransaction>();
        Cursor cursor = db.getReadableDatabase().query("cash_transactions", null, null, null, null, null,
                "ts DESC", String.valueOf(limit));
        try {
            while (cursor.moveToNext()) rows.add(fromCursor(cursor));
        } finally {
            cursor.close();
        }
        return rows;
    }

    /** Only LIVE, hardware-confirmed sales ever count: MOCK rows never contribute, even if reconciled. */
    /** True while any transaction (any source) still needs operator reconciliation: used to block new LIVE
     *  auto-payments until unresolved cash is accounted for, instead of letting it silently fall off. */
    public boolean hasUnresolvedReview() {
        Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM cash_transactions WHERE status = ?",
                new String[]{CashTransaction.REVIEW_REQUIRED});
        try {
            return cursor.moveToFirst() && cursor.getLong(0) > 0;
        } finally {
            cursor.close();
        }
    }

    public long confirmedRevenue() {
        Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT SUM(price) FROM cash_transactions WHERE revenue_confirmed = 1 AND source IN ('"
                        + CashTransaction.LIVE + "', '" + CashTransaction.BANK_QR + "')", null);
        try {
            return cursor.moveToFirst() && !cursor.isNull(0) ? cursor.getLong(0) : 0;
        } finally {
            cursor.close();
        }
    }

    private static CashTransaction fromCursor(Cursor cursor) {
        int deliveredIndex = cursor.getColumnIndexOrThrow("delivered_at");
        return new CashTransaction(
                cursor.getString(cursor.getColumnIndexOrThrow("id")),
                cursor.getLong(cursor.getColumnIndexOrThrow("ts")),
                cursor.getInt(cursor.getColumnIndexOrThrow("slot")),
                cursor.getString(cursor.getColumnIndexOrThrow("product_name")),
                cursor.getLong(cursor.getColumnIndexOrThrow("price")),
                cursor.getLong(cursor.getColumnIndexOrThrow("received")),
                cursor.getLong(cursor.getColumnIndexOrThrow("change_due")),
                cursor.getString(cursor.getColumnIndexOrThrow("status")),
                cursor.getString(cursor.getColumnIndexOrThrow("source")),
                cursor.getInt(cursor.getColumnIndexOrThrow("revenue_confirmed")) != 0,
                cursor.isNull(deliveredIndex) ? null : cursor.getLong(deliveredIndex));
    }
}
