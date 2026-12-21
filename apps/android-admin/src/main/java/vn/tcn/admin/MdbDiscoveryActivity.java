package vn.tcn.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.util.AtomicFile;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import tcn.protocol.mdb.MdbDeviceDiscovery;
import tcn.protocol.mdb.MdbDiscoveryCapture;
import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;

public final class MdbDiscoveryActivity extends AdminBaseActivity {
    private static final String CANDIDATE = "/dev/ttymxc3";
    private final Handler main = new Handler();
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            update();
            main.postDelayed(this, 1000);
        }
    };

    private Spinner port;
    private Button query;
    private TextView status;
    private TextView history;
    private TextView transcript;
    private SharedPreferences storage;
    private String requested = "";

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        storage = getSharedPreferences("mdb-discovery", MODE_PRIVATE);
        requested = storage.getString("requested", "");
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        page.setPadding(inset, inset, inset, inset);
        scroll.addView(page);
        setContentView(scroll);
        Button back = button(page, "Quay lại");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { finish(); }
        });
        label(page, "Tìm bộ nhận tiền giấy", 22);
        label(page, "TCN MDB Bridge Protocol", 16);
        port = new Spinner(this);
        port.setContentDescription("Cổng nối tiếp");
        ArrayAdapter<String> ports = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item,
                new String[]{CANDIDATE, "/dev/ttyES0", "/dev/ttyES1"});
        ports.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        port.setAdapter(ports);
        page.addView(port);
        label(page, "Cấu hình truy vấn đã chuẩn bị · 9600 baud · 8N1 · Không flow control · 600 ms", 16);
        query = button(page, "Query Paper Money");
        query.setEnabled(false);
        query.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { confirm(); }
        });
        button(page, "Enable Paper").setEnabled(false);
        button(page, "Disable Paper").setEnabled(false);
        status = label(page, "", 16);
        label(page, "Lượt gần nhất · HEX và trạng thái xác minh", 18);
        transcript = label(page, "", 14);
        transcript.setTextIsSelectable(true);
        label(page, "Lịch sử discovery", 18);
        history = label(page, "", 14);
        port.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { update(); }
            @Override public void onNothingSelected(AdapterView<?> parent) { query.setEnabled(false); }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        main.post(refresh);
    }

    @Override protected void onPause() {
        main.removeCallbacks(refresh);
        super.onPause();
    }

    private String approval() {
        try {
            String marker = MdbDiscoveryCapture.readTrace(new File(MdbDiscoveryCapture.DEVICE_DIRECTORY, "mdb-approval")).trim();
            String[] fields = marker.split(" ");
            if (fields.length == 3 && fields[0].matches("[0-9a-f]{32}") && CANDIDATE.equals(fields[1])) {
                long remaining = Long.parseLong(fields[2]) - System.currentTimeMillis();
                if (remaining > 0 && remaining <= 60_000) return fields[0];
            }
        } catch (IOException absent) {
            // The operator session is inactive.
        } catch (NumberFormatException invalid) {
            // Reject malformed approval markers.
        }
        return "";
    }

    private void confirm() {
        final String nonce = approval();
        if (nonce.isEmpty() || !CANDIDATE.equals(port.getSelectedItem()) || requested.equals(nonce)) return;
        new AlertDialog.Builder(this).setTitle("Đọc thông tin bộ nhận tiền giấy?")
                .setMessage(CANDIDATE + " · TX 48 01 0C 55 · Một lần")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Gửi truy vấn", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { submit(nonce); }
                }).show();
    }

    private void submit(String nonce) {
        if (!nonce.equals(approval()) || requested.equals(nonce)) return;
        AtomicFile request = new AtomicFile(new File(getFilesDir(), "mdb-query"));
        FileOutputStream output = null;
        try {
            output = request.startWrite();
            output.write((nonce + " " + CANDIDATE + "\n").getBytes("US-ASCII"));
            request.finishWrite(output);
            requested = nonce;
            storage.edit().putString("requested", nonce).apply();
            update();
        } catch (IOException failure) {
            if (output != null) request.failWrite(output);
            status.setText("Không lưu được yêu cầu discovery.");
        }
    }

    private void update() {
        String selected = String.valueOf(port.getSelectedItem());
        String nonce = approval();
        query.setEnabled(CANDIDATE.equals(selected) && !nonce.isEmpty() && !nonce.equals(requested));
        if (!CANDIDATE.equals(selected)) {
            status.setText("Cổng SPI đang khóa do lịch sử lỗi FIFO/driver.");
        } else if (nonce.isEmpty()) {
            status.setText("Chưa có phiên discovery được duyệt cho cổng này.");
        } else {
            status.setText(nonce.equals(requested) ? "Đã gửi yêu cầu tới bộ giám sát UART." : "Phiên đã được duyệt.");
        }
        importResult();
    }

    private void importResult() {
        try {
            String trace = storage.getString("trace", "");
            File latest = new File(MdbDiscoveryCapture.DEVICE_RESULT);
            if (latest.isFile()) {
                String candidate = MdbDiscoveryCapture.readTrace(latest);
                if (candidate.matches("(?s)SESSION [0-9a-f]{32}\\n.*") && !candidate.equals(trace)) {
                    MdbDiscoveryCapture result = MdbDiscoveryCapture.parse(candidate);
                    JSONArray old = new JSONArray(storage.getString("history", "[]"));
                    JSONArray entries = new JSONArray();
                    entries.put(new JSONObject().put("at", result.timestamp == 0 ? System.currentTimeMillis() : result.timestamp)
                            .put("result", result.result.name()).put("errno", result.errno));
                    for (int i = 0; i < Math.min(old.length(), 11); i++) entries.put(old.get(i));
                    storage.edit().putString("trace", candidate).putString("history", entries.toString()).apply();
                    trace = candidate;
                }
            }
            if (trace.isEmpty()) {
                transcript.setText("Chưa có capture phần cứng.");
                history.setText("Chưa có lượt discovery.");
                return;
            }
            MdbDiscoveryCapture result = MdbDiscoveryCapture.parse(trace);
            StringBuilder display = new StringBuilder(result.result.name());
            display.append("\nLỗi checksum ").append(result.checksumErrors).append(" · Lỗi độ dài ")
                    .append(result.lengthErrors).append(" · errno ").append(result.errno);
            if (result.result == MdbDeviceDiscovery.Result.PAPER_DEVICE_REPORTED_PRESENT) {
                display.append("\nBridge báo có bộ nhận giấy. Chưa định danh CBA9.");
            }
            for (Frame frame : result.frames) {
                display.append("\nFrame hợp lệ ").append(frame.hex()).append(" · checksum ")
                        .append(Integer.toHexString(frame.checksum()));
            }
            transcript.setText(display.append("\n\n").append(trace).toString());
            JSONArray entries = new JSONArray(storage.getString("history", "[]"));
            StringBuilder lines = new StringBuilder();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject row = entries.getJSONObject(i);
                lines.append(DateFormat.getDateTimeInstance().format(new Date(row.getLong("at")))).append(" · ")
                        .append(row.getString("result")).append(" · errno ").append(row.getInt("errno")).append('\n');
            }
            history.setText(lines.toString());
        } catch (IOException failure) {
            transcript.setText("Không đọc được kết quả discovery.");
        } catch (JSONException invalid) {
            history.setText("Không đọc được lịch sử discovery.");
        }
    }

    private Button button(LinearLayout page, String title) {
        Button button = new Button(this);
        button.setText(title);
        page.addView(button);
        return button;
    }

    private TextView label(LinearLayout page, String text, int size) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        page.addView(label);
        return label;
    }
}
