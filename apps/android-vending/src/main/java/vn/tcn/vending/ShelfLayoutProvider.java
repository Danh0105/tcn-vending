package vn.tcn.vending;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/** Shares the operator's saved shelf layout with the signed customer app. */
public final class ShelfLayoutProvider extends ContentProvider {
    static final Uri LAYOUT = Uri.parse("content://vn.tcn.vending.motortest.shelf/layout");

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String order) {
        if (!LAYOUT.equals(uri)) throw new IllegalArgumentException("Unknown layout URI");
        MatrixCursor cursor = new MatrixCursor(new String[]{"layout"});
        ShelfLayout saved = SlotSetupActivity.load(getContext());
        if (saved != null) cursor.addRow(new Object[]{saved.encode()});
        return cursor;
    }

    @Override public String getType(Uri uri) { return "vnd.android.cursor.item/vnd.tcn.shelf"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
