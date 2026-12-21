package vn.tcn.vending;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import vn.tcn.cash.local.CashConfigStore;
import vn.tcn.cash.local.CashTransaction;
import vn.tcn.cash.local.Product;
import vn.tcn.cash.local.ProductStore;
import vn.tcn.cash.local.TransactionStore;

/**
 * Direct, in-process access to the local catalog, cash config and transaction ledger. The unified
 * app is now the sole owner of this data and the sole UART owner — no ContentProvider, no
 * cross-app IPC. (Previously this went through vn.tcn.admin's ProductProvider across process
 * boundaries; that dependency is gone now that Admin's screens run in this same process.)
 */
final class ProductCatalogClient {
    static final class Flags {
        final boolean mockEnabled;
        final boolean liveEnabled;
        final boolean localOnly;
        final boolean cashMaintenance;
        final boolean unresolvedReview;

        Flags(boolean mockEnabled, boolean liveEnabled, boolean localOnly, boolean cashMaintenance,
              boolean unresolvedReview) {
            this.mockEnabled = mockEnabled;
            this.liveEnabled = liveEnabled;
            this.localOnly = localOnly;
            this.cashMaintenance = cashMaintenance;
            this.unresolvedReview = unresolvedReview;
        }
    }

    private ProductCatalogClient() {}

    static Map<Integer, Product> readAll(Context context) {
        Map<Integer, Product> rows = new HashMap<Integer, Product>();
        for (Product product : new ProductStore(context).all()) rows.put(product.slot, product);
        return rows;
    }

    static Flags readConfig(Context context) {
        CashConfigStore config = new CashConfigStore(context);
        TransactionStore transactions = new TransactionStore(context);
        return new Flags(config.mockEnabled(), config.liveEnabled(), config.localOnly(),
                config.cashMaintenance(), transactions.hasUnresolvedReview());
    }

    /** Returns the new transaction id; callers must treat it as a hard stop only on malformed input
     *  (this never returns null — kept nullable in signature for source compatibility with callers). */
    static String recordPaid(Context context, int slot, String name, long price, long received, long changeDue,
                              String source) {
        TransactionStore transactions = new TransactionStore(context);
        transactions.sweepStalePaid(5 * 60 * 1000L);
        return transactions.recordPaid(slot, name, price, received, changeDue, source);
    }

    static String recordReviewRequired(Context context, int slot, String name, long price, long received,
                                        long changeDue, String source) {
        TransactionStore transactions = new TransactionStore(context);
        transactions.sweepStalePaid(5 * 60 * 1000L);
        return transactions.recordReviewRequired(slot, name, price, received, changeDue, source);
    }

    /** Only LIVE (CBA9) or BANK_QR (bank-confirmed) deliveries, backed by real payment evidence, may
     *  decrement real stock or count as revenue: MOCK never touched the real motor, so nothing
     *  physically left the slot. */
    static void markDelivered(Context context, String transactionId) {
        if (transactionId == null) return;
        TransactionStore transactions = new TransactionStore(context);
        CashTransaction existing = transactions.get(transactionId);
        if (existing == null || CashTransaction.DELIVERED.equals(existing.status)) return;
        transactions.markDelivered(transactionId);
        if (CashTransaction.LIVE.equals(existing.source) || CashTransaction.BANK_QR.equals(existing.source)) {
            new ProductStore(context).decrementStock(existing.slot);
        }
    }

    static void markReviewRequired(Context context, String transactionId) {
        if (transactionId == null) return;
        new TransactionStore(context).markReviewRequired(transactionId);
    }

    static Bitmap readImage(Context context, int slot) {
        Product product = new ProductStore(context).get(slot);
        if (product == null || product.imagePath == null) return null;
        File file = new File(product.imagePath);
        if (!file.exists()) return null;
        return BitmapFactory.decodeFile(product.imagePath);
    }
}
