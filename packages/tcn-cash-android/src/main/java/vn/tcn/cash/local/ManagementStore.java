package vn.tcn.cash.local;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Atomic catalog update + durable receipt. Does not alter money, ledger, or hardware config. */
public final class ManagementStore {
    private final LocalCashDb helper;
    public ManagementStore(Context context) {
        helper = LocalCashDb.open(context);
        helper.getWritableDatabase().execSQL("CREATE TABLE IF NOT EXISTS management_receipts (id TEXT PRIMARY KEY, status TEXT NOT NULL, ts INTEGER NOT NULL)");
    }
    public long transactionCount() {
        Cursor c = helper.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM cash_transactions", null);
        try { return c.moveToFirst() ? c.getLong(0) : 0; } finally { c.close(); }
    }
    public JSONArray receipts() throws JSONException {
        JSONArray result = new JSONArray();
        Cursor c = helper.getReadableDatabase().rawQuery("SELECT id,status FROM management_receipts ORDER BY ts DESC LIMIT 100", null);
        try { while (c.moveToNext()) result.put(new JSONObject().put("id", c.getString(0)).put("status", c.getString(1))); }
        finally { c.close(); }
        return result;
    }
    public String apply(String id, Product expected, Product replacement) {
        if (!id.matches("[a-fA-F0-9-]{36}") || expected.slot != replacement.slot
                || replacement.slot < 1 || replacement.slot > 999 || replacement.name == null
                || replacement.name.trim().length() == 0 || replacement.name.length() > 120
                || replacement.price < 1 || replacement.price > 100000000L
                || replacement.stock < 0 || replacement.stock > 100000) throw new IllegalArgumentException("Invalid catalog update");
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            Cursor previous = db.rawQuery("SELECT status FROM management_receipts WHERE id=?", new String[]{id});
            try { if (previous.moveToFirst()) { db.setTransactionSuccessful(); return previous.getString(0); } }
            finally { previous.close(); }
            ContentValues values = new ContentValues();
            values.put("name", replacement.name); values.put("price", replacement.price);
            values.put("stock", replacement.stock); values.put("enabled", replacement.enabled ? 1 : 0);
            int changed = db.update("products", values,
                    "slot=? AND name=? AND price=? AND stock=? AND enabled=?",
                    new String[]{String.valueOf(expected.slot), expected.name, String.valueOf(expected.price),
                            String.valueOf(expected.stock), expected.enabled ? "1" : "0"});
            String status = changed == 1 ? "APPLIED" : "CONFLICT";
            ContentValues receipt = new ContentValues();
            receipt.put("id", id); receipt.put("status", status); receipt.put("ts", System.currentTimeMillis());
            db.insertOrThrow("management_receipts", null, receipt);
            db.setTransactionSuccessful();
            return status;
        } finally { db.endTransaction(); }
    }
}
