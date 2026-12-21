package vn.tcn.vending;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * One-time import of data exported by the old vn.tcn.admin app via BackupExportReceiver
 * (adb shell am broadcast -a vn.tcn.admin.action.EXPORT_BACKUP). Runs at most once: guarded
 * by a SharedPreferences flag, and skipped entirely if this app's own db already has data.
 */
final class DataMigration {
    private static final String PREFS = "data-migration";
    private static final String KEY_DONE = "migrated";
    private static final String KEY_IMAGES_FIXED = "images_fixed";

    private DataMigration() {}

    static void runIfNeeded(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_DONE, false)) {
            File externalDb = new File(Environment.getExternalStorageDirectory(), "tcn-local-cash-export.db");
            if (externalDb.exists() && !hasOwnData(context)) {
                File destDb = context.getDatabasePath("tcn-local-cash.db");
                destDb.getParentFile().mkdirs();
                copy(externalDb, destDb);
                File externalJournal = new File(Environment.getExternalStorageDirectory(), "tcn-local-cash-export.db-journal");
                if (externalJournal.exists()) copy(externalJournal, context.getDatabasePath("tcn-local-cash.db-journal"));
            }

            File externalImages = new File(Environment.getExternalStorageDirectory(), "tcn-products-export");
            if (externalImages.isDirectory()) {
                File destImages = new File(context.getFilesDir(), "products");
                destImages.mkdirs();
                File[] files = externalImages.listFiles();
                if (files != null) {
                    for (File f : files) copy(f, new File(destImages, f.getName()));
                }
            }

            prefs.edit().putBoolean(KEY_DONE, true).apply();
        }

        // Separate, independently-retried step: an imported db's image_path values point at the
        // OLD admin app's private storage (e.g. /data/data/vn.tcn.admin/files/products/slot_N.jpg),
        // which this app's process cannot read. Rewrite any such path to this app's own copy of
        // the image, if present; otherwise null it out rather than leave a dead cross-app path.
        // Not gated by KEY_DONE: retried on every start until no stale path remains, since the
        // matching image file may land in this app's files/products dir after the db import.
        if (!prefs.getBoolean(KEY_IMAGES_FIXED, false) && fixImagePaths(context)) {
            prefs.edit().putBoolean(KEY_IMAGES_FIXED, true).apply();
        }
    }

    /** Returns true once no product row still references another app's private storage path. */
    private static boolean fixImagePaths(Context context) {
        File destImages = new File(context.getFilesDir(), "products");
        File db2 = context.getDatabasePath("tcn-local-cash.db");
        if (!db2.exists()) return false;
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(db2.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
            boolean allClean = true;
            Cursor cursor = db.query("products", new String[]{"slot", "image_path"}, null, null, null, null, null);
            try {
                while (cursor.moveToNext()) {
                    int slot = cursor.getInt(0);
                    String current = cursor.getString(1);
                    if (current == null || new File(current).exists()) continue;
                    File image = new File(destImages, "slot_" + slot + ".jpg");
                    if (image.exists()) {
                        db.execSQL("UPDATE products SET image_path = ? WHERE slot = ?",
                                new Object[]{image.getAbsolutePath(), slot});
                    } else {
                        db.execSQL("UPDATE products SET image_path = NULL WHERE slot = ?", new Object[]{slot});
                        allClean = false;
                    }
                }
            } finally {
                cursor.close();
            }
            return allClean;
        } catch (RuntimeException ignored) {
            return false;
        } finally {
            if (db != null) db.close();
        }
    }

    private static boolean hasOwnData(Context context) {
        File db = context.getDatabasePath("tcn-local-cash.db");
        return db.exists() && db.length() > 0;
    }

    private static void copy(File source, File dest) {
        if (!source.exists()) return;
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new FileInputStream(source);
            out = new FileOutputStream(dest);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        } catch (IOException ignored) {
            // Best-effort migration; if it fails, the app still runs with an empty catalog.
        } finally {
            closeQuietly(in);
            closeQuietly(out);
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) return;
        try { stream.close(); } catch (IOException ignored) { /* best-effort */ }
    }

    private static void closeQuietly(OutputStream stream) {
        if (stream == null) return;
        try { stream.close(); } catch (IOException ignored) { /* best-effort */ }
    }
}
