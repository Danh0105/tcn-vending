package vn.tcn.vending;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;
import vn.tcn.cash.local.CashTransaction;
import vn.tcn.cash.local.ManagementStore;
import vn.tcn.cash.local.Product;
import vn.tcn.cash.local.ProductStore;
import vn.tcn.cash.local.TransactionStore;

/** Device-initiated HTTPS sync. No UART calls and no remotely triggered payment actions. */
final class ManagementSync {
    interface Host {
        boolean canApplyCatalog();
        void catalogChanged();
        JSONObject boardSummary() throws Exception;
    }
    private final Context context;
    private final Host host;
    private final Handler main = new Handler();
    private final HandlerThread thread = new HandlerThread("tcn-management-sync");
    private Handler worker;
    private volatile boolean running;

    ManagementSync(Context context, Host host) { this.context = context.getApplicationContext(); this.host = host; }
    void start() {
        running = true; thread.start(); worker = new Handler(thread.getLooper()); main.post(tick);
    }
    void stop() { running = false; main.removeCallbacks(tick); thread.quit(); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try {
                final JSONObject report = snapshot();
                worker.post(new Runnable() {
                    @Override public void run() {
                        try {
                            final JSONArray commands = exchange(report).getJSONArray("commands");
                            main.post(new Runnable() {
                                @Override public void run() {
                                    if (!running || !host.canApplyCatalog()) return;
                                    boolean changed = false;
                                    ManagementStore store = new ManagementStore(context);
                                    for (int i = 0; i < commands.length(); i++) {
                                        try {
                                            JSONObject command = commands.getJSONObject(i);
                                            if (!"PRODUCT_UPDATE".equals(command.getString("type"))) continue;
                                            Product expected = fromJson(command.getJSONObject("expected"));
                                            Product replacement = fromJson(command.getJSONObject("product"));
                                            changed |= "APPLIED".equals(store.apply(command.getString("id"), expected, replacement));
                                        } catch (Exception invalid) { Log.w("TcnManagementSync", "Catalog update rejected"); }
                                    }
                                    if (changed) host.catalogChanged();
                                }
                            });
                        } catch (Exception error) {
                            Log.w("TcnManagementSync", "Sync unavailable: " + error.getClass().getSimpleName());
                        } finally {
                            if (running) main.postDelayed(tick, 15000);
                        }
                    }
                });
            } catch (Exception error) {
                Log.w("TcnManagementSync", "Snapshot unavailable");
                if (running) main.postDelayed(tick, 15000);
            }
        }
    };
    private static Product fromJson(JSONObject p) throws Exception {
        return new Product(p.getInt("slot"), p.getString("name"), p.getLong("price"), p.getInt("stock"), p.getBoolean("enabled"), null);
    }
    private JSONObject snapshot() throws Exception {
        JSONObject report = host.boardSummary();
        report.put("model", android.os.Build.MODEL);
        report.put("appVersion", context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName);
        report.put("deviceTime", System.currentTimeMillis());
        JSONArray products = new JSONArray();
        for (Product p : new ProductStore(context).all()) {
            products.put(new JSONObject().put("slot", p.slot).put("name", p.name).put("price", p.price)
                    .put("stock", p.stock).put("enabled", p.enabled));
        }
        report.put("products", products);
        TransactionStore ledger = new TransactionStore(context);
        JSONArray transactions = new JSONArray();
        for (CashTransaction t : ledger.recent(1000)) {
            transactions.put(new JSONObject().put("id", t.id).put("ts", t.ts).put("slot", t.slot)
                    .put("productName", t.productName).put("price", t.price).put("received", t.received)
                    .put("changeDue", t.changeDue).put("status", t.status).put("source", t.source)
                    .put("revenueConfirmed", t.revenueConfirmed).put("deliveredAt", t.deliveredAt == null ? JSONObject.NULL : t.deliveredAt));
        }
        report.put("transactions", transactions);
        report.put("confirmedRevenue", ledger.confirmedRevenue());
        ManagementStore management = new ManagementStore(context);
        report.put("totalTransactions", management.transactionCount());
        report.put("results", management.receipts());
        ProductCatalogClient.Flags f = ProductCatalogClient.readConfig(context);
        report.put("flags", new JSONObject().put("liveEnabled", f.liveEnabled).put("mockEnabled", f.mockEnabled)
                .put("localOnly", f.localOnly).put("cashMaintenance", f.cashMaintenance).put("unresolvedReview", f.unresolvedReview));
        return report;
    }
    private JSONObject exchange(JSONObject report) throws Exception {
        HttpsURLConnection connection = PayConfig.openManagement("/api/sync/device");
        connection.setConnectTimeout(8000); connection.setReadTimeout(12000);
        connection.setRequestMethod("POST"); connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json");
        try {
            byte[] bytes = report.toString().getBytes("UTF-8");
            connection.setFixedLengthStreamingMode(bytes.length);
            OutputStream output = connection.getOutputStream();
            try { output.write(bytes); } finally { output.close(); }
            if (connection.getResponseCode() != 200) throw new java.io.IOException("Sync HTTP " + connection.getResponseCode());
            InputStream input = connection.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try {
                byte[] chunk = new byte[4096]; int count;
                while ((count = input.read(chunk)) != -1) {
                    if (buffer.size() + count > 262144) throw new java.io.IOException("Response too large");
                    buffer.write(chunk, 0, count);
                }
            } finally { input.close(); }
            return new JSONObject(buffer.toString("UTF-8"));
        } finally { connection.disconnect(); }
    }
}
