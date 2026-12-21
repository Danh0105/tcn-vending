package vn.tcn.cash;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

public abstract class CashScreen extends Activity {
    private static final String MONITOR_PREFERENCES = "cash-monitor";
    protected interface Request {
        JSONObject run(CashClient client) throws IOException, JSONException;
    }

    private CashClient client;
    private JSONObject lastState;
    private Request pending;
    private LinearLayout actions;
    private TextView status;
    private Button retry;
    private Button refresh;
    private Button connect;
    private boolean busy;
    private boolean closed;

    protected abstract String title();
    protected abstract void renderState(LinearLayout target, JSONObject state);
    protected boolean hardware() { return false; }
    protected boolean customerOnly() { return false; }
    protected void renderLocalHardware(LinearLayout page) {}

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(18 * getResources().getDisplayMetrics().density);
        page.setPadding(inset, inset, inset, inset);
        scroll.addView(page);
        setContentView(scroll);
        label(page, title(), 26);
        label(page, hardware() ? "Quan sát phần cứng · Nhận tiền đang khóa trong app" : "Dữ liệu mô phỏng · VND", 17);
        renderLocalHardware(page);
        final EditText server = field(page, hardware() ? "URL máy chủ giám sát" : "URL máy chủ thử nghiệm",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        final EditText device = field(page, hardware() ? "Mã máy" : "Mã máy thử nghiệm", InputType.TYPE_CLASS_TEXT);
        final EditText token = field(page, hardware() ? "Token giám sát" : "Token thử nghiệm",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setSaveEnabled(false);
        connect = button(page, "Kết nối", new Runnable() {
            @Override public void run() {
                try {
                    client = new CashClient(server.getText().toString().trim(), device.getText().toString().trim(),
                            token.getText().toString().trim(), hardware(), customerOnly());
                    lastState = null;
                    actions.removeAllViews();
                    readState();
                } catch (IOException badInput) {
                    status.setText("Kiểm tra URL máy chủ, mã máy và token thử nghiệm.");
                }
            }
        });
        refresh = button(page, "Làm mới", new Runnable() {
            @Override public void run() { readState(); }
        });
        refresh.setEnabled(false);
        retry = button(page, "Gửi lại thao tác", new Runnable() {
            @Override public void run() { execute(pending, true); }
        });
        retry.setVisibility(View.GONE);
        status = label(page, "", 16);
        actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        page.addView(actions);
        if (hardware()) {
            SharedPreferences saved = getSharedPreferences(MONITOR_PREFERENCES, MODE_PRIVATE);
            server.setText(saved.getString("server", ""));
            device.setText(saved.getString("device", ""));
            token.setText(saved.getString("token", ""));
            if (server.length() > 0 && device.length() > 0 && token.length() > 0) {
                status.setText("Đã điền thông tin kết nối.");
                connect.performClick();
            }
        }
    }

    @Override protected void onDestroy() {
        closed = true;
        super.onDestroy();
    }

    protected static JSONObject action(String name, String transactionId, Object... fields) {
        JSONObject request = new JSONObject();
        try {
            request.put("action", name);
            request.put("operationId", UUID.randomUUID().toString());
            if (transactionId != null) request.put("transactionId", transactionId);
            for (int i = 0; i < fields.length; i += 2) request.put((String) fields[i], fields[i + 1]);
        } catch (JSONException invalid) {
            throw new IllegalArgumentException(invalid);
        }
        return request;
    }

    protected final void submit(final JSONObject request) {
        mutate(new Request() {
            @Override public JSONObject run(CashClient api) throws IOException, JSONException {
                return api.submit(request);
            }
        });
    }

    protected final void mutate(Request request) {
        if (busy || pending != null || client == null) return;
        pending = request;
        execute(request, true);
    }

    private void readState() {
        execute(new Request() {
            @Override public JSONObject run(CashClient api) throws IOException, JSONException {
                return api.read();
            }
        }, false);
    }

    private void execute(final Request request, final boolean mutation) {
        if (busy || request == null || client == null) return;
        final CashClient active = client;
        busy = true;
        controls();
        status.setText("Đang xử lý…");
        new Thread(new Runnable() {
            @Override public void run() {
                JSONObject response = null;
                String message = "";
                boolean uncertain = false;
                try {
                    response = request.run(active);
                    if (mutation) message = "Đã lưu.";
                } catch (CashClient.ServerError error) {
                    message = error.getMessage();
                    uncertain = error.status >= 500;
                } catch (IOException error) {
                    uncertain = true;
                    message = "Lỗi kết nối máy chủ.";
                } catch (JSONException error) {
                    uncertain = true;
                    message = "Phản hồi máy chủ không hợp lệ.";
                }
                complete(response, message, mutation, uncertain);
            }
        }, "tcn-cash-api").start();
    }

    private void complete(final JSONObject response, final String message, final boolean mutation, final boolean uncertain) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (closed) return;
                busy = false;
                if (mutation && !uncertain) pending = null;
                if (response != null) {
                    lastState = response;
                    if (hardware()) {
                        client.saveMonitorSettings(getSharedPreferences(MONITOR_PREFERENCES, MODE_PRIVATE));
                    }
                }
                status.setText(mutation && uncertain ? message + " Dùng Gửi lại thao tác." : message);
                controls();
            }
        });
    }

    private void controls() {
        connect.setEnabled(!busy && pending == null);
        refresh.setEnabled(!busy && client != null);
        retry.setVisibility(pending == null ? View.GONE : View.VISIBLE);
        retry.setEnabled(!busy);
        actions.removeAllViews();
        if (!busy && pending == null && lastState != null) renderState(actions, lastState);
    }

    protected final TextView label(LinearLayout target, String value, int size) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        target.addView(text, new LinearLayout.LayoutParams(-1, -2));
        return text;
    }

    protected final EditText field(LinearLayout target, String hint, int inputType) {
        EditText text = new EditText(this);
        text.setSingleLine(true);
        text.setHint(hint);
        text.setContentDescription(hint);
        text.setInputType(inputType);
        target.addView(text, new LinearLayout.LayoutParams(-1, -2));
        return text;
    }

    protected final Button button(LinearLayout target, String label, final Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { action.run(); }
        });
        target.addView(button, new LinearLayout.LayoutParams(-1, -2));
        return button;
    }

    protected static String vnd(long amount) {
        return String.format(new Locale("vi", "VN"), "%,d ₫", amount);
    }
}
