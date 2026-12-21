package vn.tcn.admin;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Ops-only: copies the live SQLite db (and journal, if present) to external storage, which adb pull can
 * read without root on this device. The real app process holds the sdcard gid that adb shell run-as does
 * not, so this is the only way to get a byte-exact backup off this hardware without root.
 * Trigger: adb shell am broadcast -a vn.tcn.admin.action.EXPORT_BACKUP
 */
public final class BackupExportReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        File dir = Environment.getExternalStorageDirectory();
        copy(context.getDatabasePath("tcn-local-cash.db"), new File(dir, "tcn-local-cash-export.db"));
        File journal = context.getDatabasePath("tcn-local-cash.db-journal");
        if (journal.exists()) copy(journal, new File(dir, "tcn-local-cash-export.db-journal"));
        File imagesSrc = new File(context.getFilesDir(), "products");
        File imagesDest = new File(dir, "tcn-products-export");
        if (imagesSrc.isDirectory()) {
            imagesDest.mkdirs();
            File[] files = imagesSrc.listFiles();
            if (files != null) {
                for (File f : files) copy(f, new File(imagesDest, f.getName()));
            }
        }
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
            // Best-effort ops tooling only; nothing else to do if the device has no writable external storage.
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
