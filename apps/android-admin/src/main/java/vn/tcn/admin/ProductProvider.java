package vn.tcn.admin;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;
import vn.tcn.cash.local.CashConfigStore;
import vn.tcn.cash.local.CashTransaction;
import vn.tcn.cash.local.Product;
import vn.tcn.cash.local.ProductStore;
import vn.tcn.cash.local.TransactionStore;

/**
 * Shares the local product catalog, cash-method config and transaction ledger with the signed Vending app.
 * Admin stays the single source of truth and the only process that reads revenue totals or edits the catalog;
 * Vending only ever reads products/config and appends/updates transactions through here.
 */
public final class ProductProvider extends ContentProvider {
    static final String AUTHORITY = "vn.tcn.admin.products";
    static final Uri PRODUCTS = Uri.parse("content://" + AUTHORITY + "/products");
    static final Uri CONFIG = Uri.parse("content://" + AUTHORITY + "/config");
    static final Uri TRANSACTIONS = Uri.parse("content://" + AUTHORITY + "/transactions");

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String order) {
        if (PRODUCTS.equals(uri)) return queryProducts();
        if (CONFIG.equals(uri)) return queryConfig();
        throw new IllegalArgumentException("Unknown product URI");
    }

    private Cursor queryProducts() {
        MatrixCursor cursor = new MatrixCursor(new String[]{"slot", "name", "price", "stock", "enabled", "has_image"});
        List<Product> products = new ProductStore(getContext()).all();
        for (Product product : products) {
            cursor.addRow(new Object[]{product.slot, product.name, product.price, product.stock,
                    product.enabled ? 1 : 0, product.imagePath != null && new File(product.imagePath).exists() ? 1 : 0});
        }
        return cursor;
    }

    private Cursor queryConfig() {
        CashConfigStore config = new CashConfigStore(getContext());
        boolean unresolvedReview = new TransactionStore(getContext()).hasUnresolvedReview();
        MatrixCursor cursor = new MatrixCursor(new String[]{"mock_enabled", "live_enabled", "local_only",
                "cash_maintenance", "unresolved_review"});
        cursor.addRow(new Object[]{config.mockEnabled() ? 1 : 0, config.liveEnabled() ? 1 : 0,
                config.localOnly() ? 1 : 0, config.cashMaintenance() ? 1 : 0, unresolvedReview ? 1 : 0});
        return cursor;
    }

    @Override public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        List<String> segments = uri.getPathSegments();
        if (segments.size() != 2 || !"image".equals(segments.get(0))) throw new FileNotFoundException("Unknown image URI");
        int slot;
        try {
            slot = Integer.parseInt(segments.get(1));
        } catch (NumberFormatException bad) {
            throw new FileNotFoundException("Invalid slot");
        }
        Product product = new ProductStore(getContext()).get(slot);
        if (product == null || product.imagePath == null) throw new FileNotFoundException("No image for slot " + slot);
        File file = new File(product.imagePath);
        if (!file.exists()) throw new FileNotFoundException("Image missing on disk");
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        return new AssetFileDescriptor(descriptor, 0, file.length());
    }

    @Override public String getType(Uri uri) { return "vnd.android.cursor.item/vnd.tcn.product"; }

    /** Only path Vending may write: records a payment it already collected, before any vend attempt. */
    @Override public Uri insert(Uri uri, ContentValues values) {
        if (!TRANSACTIONS.equals(uri)) throw new UnsupportedOperationException("Only /transactions accepts insert");
        TransactionStore store = new TransactionStore(getContext());
        store.sweepStalePaid(5 * 60 * 1000L);
        String source = values.getAsString("source");
        if (!CashTransaction.MOCK.equals(source) && !CashTransaction.LIVE.equals(source)
                && !CashTransaction.BANK_QR.equals(source)) {
            throw new IllegalArgumentException("Unknown transaction source");
        }
        String id = Boolean.TRUE.equals(values.getAsBoolean("review_required"))
                ? store.recordReviewRequired(values.getAsInteger("slot"), values.getAsString("product_name"),
                        values.getAsLong("price"), values.getAsLong("received"), values.getAsLong("change_due"), source)
                : store.recordPaid(values.getAsInteger("slot"), values.getAsString("product_name"),
                        values.getAsLong("price"), values.getAsLong("received"), values.getAsLong("change_due"), source);
        return Uri.parse("content://" + AUTHORITY + "/transaction/" + id);
    }

    /** Only path Vending may write: resolves a transaction it previously recorded, after a vend attempt. */
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        List<String> segments = uri.getPathSegments();
        if (segments.size() != 2 || !"transaction".equals(segments.get(0))) {
            throw new UnsupportedOperationException("Only /transaction/<id> accepts update");
        }
        String id = segments.get(1);
        TransactionStore store = new TransactionStore(getContext());
        CashTransaction existing = store.get(id);
        if (existing == null) return 0;
        if (CashTransaction.DELIVERED.equals(values.getAsString("status"))) {
            store.markDelivered(id);
            // MOCK never touched the real motor, so nothing physically left the slot: only LIVE (CBA9)
            // or BANK_QR (bank-confirmed) deliveries, backed by real payment evidence, may decrement
            // real stock or count as revenue.
            if (CashTransaction.LIVE.equals(existing.source) || CashTransaction.BANK_QR.equals(existing.source)) {
                new ProductStore(getContext()).decrementStock(existing.slot);
            }
        } else {
            store.markReviewRequired(id);
        }
        return 1;
    }

    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
