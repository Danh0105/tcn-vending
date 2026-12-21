package vn.tcn.admin;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.DateFormat;
import java.util.Date;
import org.json.JSONArray;
import org.json.JSONObject;

public final class InventoryActivity extends AdminBaseActivity {
    private final Handler handler = new Handler();
    private final Runnable poll = new Runnable() {
        @Override public void run() { load(false); }
    };
    private EditText server;
    private EditText device;
    private EditText token;
    private Button refresh;
    private TextView status;
    private TextView counts;
    private TextView rows;
    private SharedPreferences settings;
    private boolean active;
    private boolean loading;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        settings = getSharedPreferences("slot-inventory-endpoint", MODE_PRIVATE);
        if (settings.getString("server", "").contains("160.250.132.49")) {
            settings.edit().remove("server").remove("device").remove("token").apply();
        }
        ScrollView scroller = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        page.setPadding(padding, padding, padding, padding);
        scroller.addView(page);
        setContentView(scroller);

        Button back = new Button(this);
        back.setText("Quay lại");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { finish(); }
        });
        page.addView(back);
        TextView title = new TextView(this);
        title.setText("Trạng thái khay");
        title.setTextSize(22);
        page.addView(title);
        server = field(page, "Máy chủ", "server", "https://160.250.132.143:8097", InputType.TYPE_TEXT_VARIATION_URI);
        device = field(page, "Mã thiết bị", "device", "inbox310-1", InputType.TYPE_TEXT_VARIATION_NORMAL);
        token = field(page, "Token truy cập", "token", "", InputType.TYPE_TEXT_VARIATION_PASSWORD);

        refresh = new Button(this);
        refresh.setText("Đọc lại trạng thái khay");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { load(true); }
        });
        page.addView(refresh);
        status = new TextView(this);
        page.addView(status);
        counts = new TextView(this);
        page.addView(counts);
        rows = new TextView(this);
        rows.setPadding(0, padding, 0, padding);
        page.addView(rows);
    }

    private EditText field(LinearLayout page, String label, String key, String fallback, int variation) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | variation);
        input.setHint(label);
        input.setContentDescription(label);
        input.setText(settings.getString(key, fallback));
        page.addView(input);
        return input;
    }

    @Override protected void onResume() {
        super.onResume();
        active = true;
        load(false);
    }

    @Override protected void onPause() {
        active = false;
        handler.removeCallbacks(poll);
        super.onPause();
    }

    private void load(final boolean request) {
        if (!active || loading) return;
        handler.removeCallbacks(poll);
        final String base = server.getText().toString().trim().replaceAll("/+$", "");
        final String id = device.getText().toString().trim();
        final String secret = token.getText().toString().trim();
        if ((!base.startsWith("http://") && !base.startsWith("https://")) || !id.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}")
                || secret.isEmpty()) {
            status.setText("Nhập máy chủ, mã thiết bị và token quản trị.");
            return;
        }
        final String endpoint = base + "/api/devices/" + id + "/inventory";
        loading = true;
        refresh.setEnabled(false);
        new AsyncTask<Void, Void, JSONObject>() {
            private String failure;

            @Override protected JSONObject doInBackground(Void... ignored) {
                try {
                    if (request) exchange(endpoint + "/refresh", secret, true);
                    return exchange(endpoint, secret, false);
                } catch (Exception error) {
                    failure = error.getMessage();
                    return null;
                }
            }

            @Override protected void onPostExecute(JSONObject snapshot) {
                loading = false;
                if (!active || isFinishing()) return;
                if (snapshot == null) {
                    refresh.setEnabled(true);
                    status.setText("Không tải được inventory · " + failure);
                } else {
                    settings.edit().putString("server", base).putString("device", id).putString("token", secret).apply();
                    render(snapshot);
                }
                handler.postDelayed(poll, 3000);
            }
        }.execute();
    }

    private void render(JSONObject snapshot) {
        JSONObject refreshJob = snapshot.optJSONObject("refresh");
        String state = refreshJob == null ? "" : refreshJob.optString("state");
        boolean running = "QUEUED".equals(state) || "RUNNING".equals(state);
        refresh.setEnabled(!running);
        if (running) status.setText("Đang chờ bo trả trạng thái khay…");
        else if ("PARTIAL".equals(state)) status.setText("Chỉ nhận được một phần dữ liệu · Các khay khác giữ ngày xác minh trước");
        else if ("TIMEOUT".equals(state)) status.setText("Hết thời gian chờ RX 25 · Đã giữ dữ liệu cũ");
        else if ("IO_ERROR".equals(state)) status.setText("Lỗi đọc UART · Đã giữ dữ liệu cũ");
        else if ("EXPIRED".equals(state)) status.setText("Yêu cầu đọc đã hết hạn");
        else status.setText(snapshot.isNull("lastCapture") ? "Chưa có lượt đọc bo" : "Đã có dữ liệu bo");

        JSONObject c = snapshot.optJSONObject("counts");
        if (c == null) return;
        counts.setText("Đã xác minh " + c.optInt("verified") + " · Hoạt động " + c.optInt("working")
                + " · Lỗi " + c.optInt("fault") + " · Chưa xác minh " + c.optInt("unverified")
                + "\nHết hàng " + c.optInt("outOfStock") + " · Khóa bán do ngoài cấu hình " + c.optInt("saleLocked")
                + " · Cần xác minh lại " + c.optInt("stale") + " · Cho phép chọn " + c.optInt("selectable"));
        JSONArray entries = snapshot.optJSONArray("slots");
        StringBuilder text = new StringBuilder();
        if (entries != null) for (int i = 0; i < entries.length(); i++) {
            JSONObject row = entries.optJSONObject(i);
            if (row == null) continue;
            String hardware = row.optString("hardwareState");
            String label = "WORKING".equals(hardware) ? "Hoạt động" : "FAULT".equals(hardware) ? "Lỗi"
                    : "UNAVAILABLE".equals(hardware) ? "Bo không hỗ trợ" : "Chưa xác minh";
            text.append("Khay ").append(row.optInt("slot")).append(" · ").append(label);
            if (!row.isNull("workStatus")) text.append(" (").append(row.optInt("workStatus")).append(")");
            text.append(" · ").append(row.optBoolean("saleConfigured") ? "Trong cấu hình bán" : "Ngoài cấu hình bán");
            if (!row.isNull("quantity")) text.append("\nBo báo tồn kho ").append(row.optInt("quantity"));
            if (!row.isNull("verifiedAt")) {
                text.append(" · ").append(DateFormat.getDateTimeInstance().format(new Date(row.optLong("verifiedAt"))));
            }
            if (row.optBoolean("stale")) text.append(" · Cần xác minh lại");
            text.append("\n\n");
        }
        rows.setText(text);
    }

    private static JSONObject exchange(String endpoint, String secret, boolean post) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("Authorization", "Bearer " + secret);
            if (post) connection.setRequestMethod("POST");
            int code = connection.getResponseCode();
            if (code != (post ? 202 : 200)) throw new IOException("HTTP " + code);
            InputStream input = connection.getInputStream();
            try {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                    if (output.size() > 262144) throw new IOException("Phản hồi vượt giới hạn");
                }
                return new JSONObject(output.toString("UTF-8"));
            } finally {
                input.close();
            }
        } finally {
            connection.disconnect();
        }
    }
}
