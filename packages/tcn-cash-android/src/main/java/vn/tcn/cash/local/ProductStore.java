package vn.tcn.cash.local;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.util.ArrayList;
import java.util.List;

/** CRUD for the local product catalog. Shared by Admin (writer) and Vending (reader). */
public final class ProductStore {
    private final LocalCashDb db;

    public ProductStore(Context context) {
        db = LocalCashDb.open(context);
    }

    public List<Product> all() {
        List<Product> rows = new ArrayList<Product>();
        Cursor cursor = db.getReadableDatabase().query("products", null, null, null, null, null, "slot ASC");
        try {
            while (cursor.moveToNext()) rows.add(fromCursor(cursor));
        } finally {
            cursor.close();
        }
        return rows;
    }

    public Product get(int slot) {
        Cursor cursor = db.getReadableDatabase().query("products", null, "slot = ?",
                new String[]{String.valueOf(slot)}, null, null, null);
        try {
            return cursor.moveToFirst() ? fromCursor(cursor) : null;
        } finally {
            cursor.close();
        }
    }

    public void save(Product product) {
        ContentValues values = new ContentValues();
        values.put("slot", product.slot);
        values.put("name", product.name);
        values.put("price", product.price);
        values.put("stock", product.stock);
        values.put("enabled", product.enabled ? 1 : 0);
        values.put("image_path", product.imagePath);
        db.getWritableDatabase().insertWithOnConflict("products", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void delete(int slot) {
        db.getWritableDatabase().delete("products", "slot = ?", new String[]{String.valueOf(slot)});
    }

    /** Only call after a delivery is confirmed. Clamps at zero; never goes negative. */
    public void decrementStock(int slot) {
        db.getWritableDatabase().execSQL(
                "UPDATE products SET stock = MAX(0, stock - 1) WHERE slot = ?", new Object[]{slot});
    }

    private static Product fromCursor(Cursor cursor) {
        return new Product(
                cursor.getInt(cursor.getColumnIndexOrThrow("slot")),
                cursor.getString(cursor.getColumnIndexOrThrow("name")),
                cursor.getLong(cursor.getColumnIndexOrThrow("price")),
                cursor.getInt(cursor.getColumnIndexOrThrow("stock")),
                cursor.getInt(cursor.getColumnIndexOrThrow("enabled")) != 0,
                cursor.getString(cursor.getColumnIndexOrThrow("image_path")));
    }
}
