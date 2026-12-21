package vn.tcn.diagnostic;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.FileNotFoundException;

public final class LogProvider extends ContentProvider {
    static final Uri TRACE = Uri.parse("content://vn.tcn.diagnostic.logs/" + LogStore.NAME);

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        return TRACE.equals(uri) ? "text/plain" : null;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!TRACE.equals(uri) || !"r".equals(mode)) {
            throw new FileNotFoundException("Only the exported MOCK trace is available");
        }
        return ParcelFileDescriptor.open(LogStore.trace(getContext()), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String order) {
        if (!TRACE.equals(uri)) {
            return null;
        }
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) {
                row.add(LogStore.NAME);
            } else if (OpenableColumns.SIZE.equals(column)) {
                row.add(LogStore.trace(getContext()).length());
            } else {
                row.add(null);
            }
        }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read only");
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException("Read only");
    }

    @Override public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException("Read only");
    }
}
