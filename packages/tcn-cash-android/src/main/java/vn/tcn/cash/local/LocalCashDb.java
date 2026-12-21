package vn.tcn.cash.local;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** Local-only catalog, cash-method config and transaction ledger. No VPS dependency. */
final class LocalCashDb extends SQLiteOpenHelper {
    private static final String NAME = "tcn-local-cash.db";
    private static final int VERSION = 1;
    private static LocalCashDb instance;

    static synchronized LocalCashDb open(Context context) {
        if (instance == null) instance = new LocalCashDb(context.getApplicationContext());
        return instance;
    }

    private LocalCashDb(Context context) {
        super(context, NAME, null, VERSION);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE products ("
                + "slot INTEGER PRIMARY KEY,"
                + "name TEXT NOT NULL,"
                + "price INTEGER NOT NULL DEFAULT 0,"
                + "stock INTEGER NOT NULL DEFAULT 0,"
                + "enabled INTEGER NOT NULL DEFAULT 1,"
                + "image_path TEXT)");
        db.execSQL("CREATE TABLE cash_config (key TEXT PRIMARY KEY, value TEXT)");
        db.execSQL("CREATE TABLE cash_transactions ("
                + "id TEXT PRIMARY KEY,"
                + "ts INTEGER NOT NULL,"
                + "slot INTEGER NOT NULL,"
                + "product_name TEXT NOT NULL,"
                + "price INTEGER NOT NULL,"
                + "received INTEGER NOT NULL,"
                + "change_due INTEGER NOT NULL DEFAULT 0,"
                + "status TEXT NOT NULL,"
                + "source TEXT NOT NULL DEFAULT 'MOCK',"
                + "revenue_confirmed INTEGER NOT NULL DEFAULT 0,"
                + "delivered_at INTEGER)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // No released schema predates VERSION 1 yet.
    }
}
