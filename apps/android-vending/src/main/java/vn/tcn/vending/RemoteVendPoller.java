package vn.tcn.vending;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;
import tcn.protocol.VendSession;

/**
 * Polls the VPS command queue for this device and runs any pending vend command
 * through the same hardware path as a local tap. No payment step either way.
 */
final class RemoteVendPoller {
    interface SlotVendor {
        boolean isBusy();
        void vendRemote(int slot, VendResultCallback callback);
        void readInventory(String refreshId);
    }

    interface VendResultCallback {
        void onResult(VendSession.State state);
        void onError(String message);
    }

    private static final String TAG = "TcnRemotePoller";
    private static final long POLL_INTERVAL_MS = 4000;
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 8000;

    private final SlotVendor vendor;
    private final HandlerThread thread = new HandlerThread("tcn-remote-poller");
    private Handler worker;
    private volatile boolean running;
    private JSONObject pendingInventory;

    RemoteVendPoller(SlotVendor vendor) {
        this.vendor = vendor;
    }

    void start() {
        if (running) return;
        running = true;
        thread.start();
        worker = new Handler(thread.getLooper());
        worker.post(pollLoop);
    }

    void stop() {
        running = false;
        thread.quit();
    }

    void publishInventory(final JSONObject snapshot, final String refreshId) {
        if (!running) return;
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    if (refreshId != null) snapshot.put("refreshId", refreshId);
                    if (pendingInventory == null || refreshId != null || !pendingInventory.has("refreshId")) {
                        pendingInventory = snapshot;
                    } else {
                        pendingInventory.put("configuredSlots", snapshot.getJSONArray("configuredSlots"));
                    }
                } catch (org.json.JSONException invalid) {
                    Log.w(TAG, "Invalid inventory snapshot");
                }
            }
        });
    }

    private final Runnable pollLoop = new Runnable() {
        @Override public void run() {
            if (!running) return;
            boolean claimed = false;
            try {
                claimed = pollInventory();
            } catch (Exception trouble) {
                Log.w(TAG, "inventory sync failed: " + trouble.getMessage());
            }
            try {
                if (!claimed) pollOnce();
            } catch (Exception trouble) {
                Log.w(TAG, "poll failed: " + trouble.getMessage());
            }
            if (running) worker.postDelayed(pollLoop, POLL_INTERVAL_MS);
        }
    };

    private boolean pollInventory() throws IOException, org.json.JSONException {
        if (pendingInventory != null) {
            int code = postResponse(deviceUrl("/inventory/observations"), pendingInventory).code;
            if (code == 200 || code == 409 || code == 400) {
                if (code != 200) Log.w(TAG, "inventory result HTTP " + code);
                // A refresh can expire while offline. Publish its preserved evidence without the old ID.
                if (code == 409 && pendingInventory.has("refreshId")) {
                    pendingInventory.remove("refreshId");
                    pendingInventory.put("captureState", "SYNC");
                } else {
                    pendingInventory = null;
                }
            } else if (code != 404) {
                throw new IOException("inventory result HTTP " + code);
            }
        }
        if (vendor.isBusy() || pendingInventory != null) return false;
        HttpResult response = postResponse(deviceUrl("/inventory/claim"), new JSONObject());
        if (response.code != 200) return false;
        String refreshId = new JSONObject(response.body).optString("refreshId");
        if (refreshId.isEmpty()) return false;
        vendor.readInventory(refreshId);
        return true;
    }

    private void pollOnce() throws Exception {
        if (vendor.isBusy()) return;
        JSONObject next = get(deviceUrl("/next"));
        if (!next.has("commandId")) return;
        final String commandId = next.getString("commandId");
        final int slot = next.getInt("slot");
        Log.i(TAG, "remote command " + commandId + " slot " + slot);
        vendor.vendRemote(slot, new VendResultCallback() {
            @Override public void onResult(VendSession.State state) {
                reportResult(commandId, state.name());
            }
            @Override public void onError(String message) {
                reportResult(commandId, "ERROR");
            }
        });
    }

    private void reportResult(final String commandId, final String state) {
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("state", state);
                    post(deviceUrl("/commands/" + commandId + "/result"), body);
                } catch (Exception trouble) {
                    Log.w(TAG, "report result failed: " + trouble.getMessage());
                }
            }
        });
    }

    private static String deviceUrl(String suffix) {
        return RemoteConfig.BASE_URL + "/api/devices/" + RemoteConfig.DEVICE_ID + suffix;
    }

    private JSONObject get(String urlStr) throws IOException, org.json.JSONException {
        HttpURLConnection conn = open(urlStr, "GET");
        try {
            int code = conn.getResponseCode();
            String text = readStream(code == 200 ? conn.getInputStream() : conn.getErrorStream());
            if (code != 200) throw new IOException("GET " + urlStr + " -> " + code);
            return new JSONObject(text);
        } finally {
            conn.disconnect();
        }
    }

    private void post(String urlStr, JSONObject body) throws IOException {
        int code = postResponse(urlStr, body).code;
        if (code != 200) throw new IOException("POST " + urlStr + " -> " + code);
    }

    private static final class HttpResult {
        final int code;
        final String body;
        HttpResult(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private HttpResult postResponse(String urlStr, JSONObject body) throws IOException {
        HttpURLConnection conn = open(urlStr, "POST");
        try {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            byte[] payload = body.toString().getBytes("UTF-8");
            OutputStream out = conn.getOutputStream();
            try {
                out.write(payload);
            } finally {
                out.close();
            }
            int code = conn.getResponseCode();
            return new HttpResult(code, readStream(code == 200 ? conn.getInputStream() : conn.getErrorStream()));
        } finally {
            conn.disconnect();
        }
    }

    private HttpURLConnection open(String urlStr, String method) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("Authorization", "Bearer " + RemoteConfig.TOKEN);
        return conn;
    }

    private String readStream(InputStream in) throws IOException {
        if (in == null) return "{}";
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }
}
