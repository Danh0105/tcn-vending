package vn.tcn.cash.local;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/** Payment preferences. Hardware sessions still verify the board before accepting bills. */
public final class CashConfigStore {
    public static final String MOCK_ENABLED = "mock_enabled";
    public static final String LIVE_ENABLED = "live_enabled";
    public static final String LOCAL_ONLY = "local_only";
    public static final String CASH_MAINTENANCE = "cash_maintenance";

    private final LocalCashDb db;

    public CashConfigStore(Context context) {
        db = LocalCashDb.open(context);
    }

    public boolean mockEnabled() {
        return getBoolean(MOCK_ENABLED, false);
    }

    public boolean liveEnabled() {
        return getBoolean(LIVE_ENABLED, true);
    }

    public boolean qrEnabled() { return getBoolean("qr_enabled", true); }
    public void setQrEnabled(boolean enabled) { setBoolean("qr_enabled", enabled); }

    public void setMockEnabled(boolean value) {
        setBoolean(MOCK_ENABLED, value);
    }

    public void setLiveEnabled(boolean value) {
        setBoolean(LIVE_ENABLED, value);
    }

    /** True blocks RemoteVendPoller entirely: this machine only accepts walk-up local cash sales.
     *  Defaults true: a machine that has never had this toggled stays safe-by-default until an
     *  operator deliberately opts back into remote vending. */
    public boolean localOnly() {
        return getBoolean(LOCAL_ONLY, true);
    }

    public void setLocalOnly(boolean value) {
        setBoolean(LOCAL_ONLY, value);
    }

    /** True blocks RemoteVendPoller while hardware/cash maintenance (e.g. Diagnostic queries) is in progress. */
    public boolean cashMaintenance() {
        return getBoolean(CASH_MAINTENANCE, false);
    }

    public void setCashMaintenance(boolean value) {
        setBoolean(CASH_MAINTENANCE, value);
    }

    private boolean getBoolean(String key, boolean fallback) {
        Cursor cursor = db.getReadableDatabase().query("cash_config", new String[]{"value"}, "key = ?",
                new String[]{key}, null, null, null);
        try {
            return cursor.moveToFirst() ? "1".equals(cursor.getString(0)) : fallback;
        } finally {
            cursor.close();
        }
    }

    private void setBoolean(String key, boolean value) {
        ContentValues values = new ContentValues();
        values.put("key", key);
        values.put("value", value ? "1" : "0");
        db.getWritableDatabase().insertWithOnConflict("cash_config", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }
}
