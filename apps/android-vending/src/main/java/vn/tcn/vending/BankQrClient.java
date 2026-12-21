package vn.tcn.vending;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.AsyncTask;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.Charset;
import org.json.JSONObject;

/** Talks to TCN's own VietinBank VietQR backend (tcn-vending-pay on 160.250.132.143): create an
 *  order + QR, poll its status, and close it out exactly once (delivered or review-required). */
final class BankQrClient {
    private BankQrClient() {}

    static final class Order {
        final long orderId;
        final String status;
        final long amount;
        final String qrContent; // present only right after creation
        final Long expiresAt;
        final int slot;
        final String productCode;
        final int quantity;

        Order(long orderId, String status, long amount, String qrContent, Long expiresAt,
              int slot, String productCode, int quantity) {
            this.orderId = orderId;
            this.status = status;
            this.amount = amount;
            this.qrContent = qrContent;
            this.expiresAt = expiresAt;
            this.slot = slot;
            this.productCode = productCode;
            this.quantity = quantity;
        }
    }

    interface OrderCallback {
        void onResult(Order order);
        void onError(String message);
    }

    interface BitmapCallback {
        void onResult(Bitmap bitmap);
        void onError();
    }

    interface AckCallback {
        void onDone(boolean ok);
    }

    static void createOrder(final String productCode, final String requestId, final OrderCallback callback) {
        new AsyncTask<Void, Void, Object>() {
            @Override protected Object doInBackground(Void... ignored) {
                try {
                    JSONObject body = new JSONObject();
                    body.put("deviceId", PayConfig.DEVICE_ID);
                    body.put("productCode", productCode);
                    body.put("quantity", 1);
                    return exchange("POST", "/api/orders", body, requestId);
                } catch (Exception error) {
                    return error;
                }
            }
            @Override protected void onPostExecute(Object result) {
                deliver(result, callback);
            }
        }.execute();
    }

    static void pollStatus(long orderId, OrderCallback callback) {
        orderRequest("GET", "/api/orders/" + orderId, callback);
    }

    static void claim(long orderId, OrderCallback callback) {
        orderRequest("POST", "/api/orders/" + orderId + "/claim", callback);
    }

    private static void orderRequest(final String method, final String path, final OrderCallback callback) {
        new AsyncTask<Void, Void, Object>() {
            @Override protected Object doInBackground(Void... ignored) {
                try {
                    return exchange(method, path, null, null);
                } catch (Exception error) {
                    return error;
                }
            }
            @Override protected void onPostExecute(Object result) {
                deliver(result, callback);
            }
        }.execute();
    }

    static void markDelivered(final long orderId, final AckCallback callback) {
        post("/api/orders/" + orderId + "/delivered", callback);
    }

    static void markReview(final long orderId, final AckCallback callback) {
        post("/api/orders/" + orderId + "/review", callback);
    }

    static void cancelOrder(final long orderId, final AckCallback callback) {
        post("/api/orders/" + orderId + "/cancel", callback);
    }

    private static void post(final String path, final AckCallback callback) {
        new AsyncTask<Void, Void, Boolean>() {
            @Override protected Boolean doInBackground(Void... ignored) {
                try {
                    exchange("POST", path, null, null);
                    return true;
                } catch (Exception error) {
                    return false;
                }
            }
            @Override protected void onPostExecute(Boolean ok) {
                if (callback != null) callback.onDone(Boolean.TRUE.equals(ok));
            }
        }.execute();
    }

    static void loadQrImage(final long orderId, final int size, final BitmapCallback callback) {
        new AsyncTask<Void, Void, Bitmap>() {
            @Override protected Bitmap doInBackground(Void... ignored) {
                HttpURLConnection connection = null;
                try {
                    connection = PayConfig.open("/api/orders/" + orderId + "/qr.png?size=" + size);
                    connection.setConnectTimeout(8000);
                    connection.setReadTimeout(8000);
                    if (connection.getResponseCode() != 200) return null;
                    InputStream input = connection.getInputStream();
                    try {
                        Bitmap bitmap = BitmapFactory.decodeStream(input);
                        if (bitmap != null) bitmap.setDensity(Bitmap.DENSITY_NONE);
                        return bitmap;
                    } finally {
                        input.close();
                    }
                } catch (Exception trouble) {
                    return null;
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
            @Override protected void onPostExecute(Bitmap bitmap) {
                if (bitmap != null) callback.onResult(bitmap);
                else callback.onError();
            }
        }.execute();
    }

    private static void deliver(Object result, OrderCallback callback) {
        if (result instanceof Order) callback.onResult((Order) result);
        else callback.onError(result instanceof Exception ? String.valueOf(((Exception) result).getMessage())
                : "Lỗi không xác định");
    }

    private static Object exchange(String method, String path, JSONObject body, String requestId) throws Exception {
        HttpURLConnection connection = PayConfig.open(path);
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestMethod(method);
            if (requestId != null) connection.setRequestProperty("Idempotency-Key", requestId);
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                OutputStream out = connection.getOutputStream();
                try {
                    out.write(body.toString().getBytes(Charset.forName("UTF-8")));
                } finally {
                    out.close();
                }
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            String text = readAll(stream);
            JSONObject json = text.startsWith("{") ? new JSONObject(text) : new JSONObject();
            if (code < 200 || code >= 300) {
                throw new IOException(json.optString("error", "HTTP " + code));
            }
            return new Order(
                    json.optLong("orderId", json.optLong("id")),
                    json.optString("status"),
                    json.optLong("amount"),
                    json.isNull("qrContent") ? null : json.optString("qrContent"),
                    json.isNull("expiresAt") ? null : json.optLong("expiresAt"),
                    json.optInt("slot"), json.optString("productCode"), json.optInt("quantity"));
        } finally {
            connection.disconnect();
        }
    }

    private static String readAll(InputStream input) throws IOException {
        if (input == null) return "{}";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[2048];
        int count;
        try {
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } finally {
            input.close();
        }
        return output.toString("UTF-8");
    }
}
