package vn.tcn.cash;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

public final class CashClient {
    public static final class ServerError extends IOException {
        private static final long serialVersionUID = 1L;
        public final int status;

        ServerError(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private final String endpoint;
    private final String token;
    private final String mode;
    private final boolean customer;
    private final String server;
    private final String device;

    CashClient(String server, String device, String token, boolean hardware, boolean customer) throws IOException {
        URL url = new URL(server);
        if ((!url.getProtocol().equals("https") && !url.getProtocol().equals("http"))
                || url.getHost().isEmpty() || url.getUserInfo() != null || url.getQuery() != null
                || url.getRef() != null || !device.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}")
                || token.isEmpty() || token.contains("\n") || token.contains("\r")) {
            throw new IOException("Địa chỉ máy chủ, mã máy hoặc token không hợp lệ.");
        }
        this.endpoint = server.replaceAll("/+$", "") + "/api/devices/" + device + (hardware ? "/cash-hardware" : "/cash");
        this.token = token;
        this.server = server;
        this.device = device;
        this.mode = hardware ? "HARDWARE_OBSERVATION" : "SIMULATION";
        this.customer = customer;
    }

    void saveMonitorSettings(SharedPreferences settings) {
        settings.edit().putString("server", server).putString("device", device)
                .putString("token", token).apply();
    }

    public JSONObject read() throws IOException, JSONException {
        return request(null);
    }

    public JSONObject submit(JSONObject body) throws IOException, JSONException {
        if (customer) throw new IOException("Màn hình này chỉ đọc.");
        return request(body);
    }

    private JSONObject request(JSONObject body) throws IOException, JSONException {
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint
                + (body != null ? "/actions" : customer ? "/customer" : "")).openConnection();
        try {
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setInstanceFollowRedirects(false);
            // API 17 may reuse a socket already closed by the server while the operator confirms a shift.
            conn.setRequestProperty("Connection", "close");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                byte[] bytes = body.toString().getBytes("UTF-8");
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(bytes.length);
                OutputStream out = conn.getOutputStream();
                try { out.write(bytes); } finally { out.close(); }
            }
            int status = conn.getResponseCode();
            JSONObject response = parse(status == 200 ? conn.getInputStream() : conn.getErrorStream());
            if (status != 200) throw new ServerError(status, response.optString("error", "Máy chủ trả về " + status));
            if (!mode.equals(response.optString("mode"))) throw new IOException("Chế độ nguồn dữ liệu không khớp.");
            return response;
        } finally {
            conn.disconnect();
        }
    }

    private static JSONObject parse(InputStream in) throws IOException, JSONException {
        if (in == null) return new JSONObject();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int length;
            while ((length = in.read(buffer)) != -1) {
                if (out.size() + length > 256 * 1024) throw new IOException("Phản hồi quá lớn.");
                out.write(buffer, 0, length);
            }
            return new JSONObject(new String(out.toByteArray(), "UTF-8"));
        } finally {
            in.close();
        }
    }
}
