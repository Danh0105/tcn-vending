package vn.tcn.vending;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import vn.tcn.admin.CashPaymentConfigActivity;

/** "Cài đặt": the few settings a non-technical staff member needs day to day. Screen brightness,
 *  volume, network and software update are not implemented yet — this covers PIN, QR payment
 *  toggle (reused from the existing screen) and a one-tap data backup. */
public final class SettingsActivity extends vn.tcn.admin.AdminBaseActivity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroller = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        page.setPadding(pad, pad, pad, pad);
        scroller.addView(page);
        setContentView(scroller);

        Button back = new Button(this);
        back.setText("Về màn hình bán hàng");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { AdminSession.lock(); finish(); }
        });
        page.addView(back);

        TextView title = new TextView(this);
        title.setText("Cài đặt");
        title.setTextSize(22);
        page.addView(title);

        button(page, "Đổi PIN quản lý", new View.OnClickListener() {
            @Override public void onClick(View view) { showChangePin(); }
        });
        button(page, "Thanh toán QR VietinBank", new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(SettingsActivity.this, CashPaymentConfigActivity.class));
            }
        });
        button(page, "Sao lưu dữ liệu ra bộ nhớ ngoài", new View.OnClickListener() {
            @Override public void onClick(View view) { backupNow(); }
        });
    }

    private void button(LinearLayout page, String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(10);
        page.addView(button, params);
    }

    private void showChangePin() {
        final EditText current = new EditText(this);
        current.setHint("PIN hiện tại");
        current.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        final EditText next = new EditText(this);
        next.setHint("PIN mới (4-6 số)");
        next.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(8);
        box.setPadding(pad, pad, pad, pad);
        box.addView(current);
        box.addView(next);
        new AlertDialog.Builder(this)
                .setTitle("Đổi PIN quản lý")
                .setView(box)
                .setPositiveButton("Lưu", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dialog, int which) {
                        String currentPin = current.getText().toString().trim();
                        String newPin = next.getText().toString().trim();
                        if (!AdminSession.verifyPin(SettingsActivity.this, currentPin)) {
                            Toast.makeText(SettingsActivity.this, "PIN hiện tại không đúng", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (newPin.length() < 4 || newPin.length() > 6 || !newPin.matches("[0-9]+")) {
                            Toast.makeText(SettingsActivity.this, "PIN mới phải gồm 4-6 chữ số", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        AdminSession.setPin(SettingsActivity.this, newPin);
                        AdminSession.markAuthenticated();
                        Toast.makeText(SettingsActivity.this, "Đã đổi PIN", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void backupNow() {
        File dbFile = getDatabasePath("tcn-local-cash.db");
        File dir = Environment.getExternalStorageDirectory();
        boolean ok = copy(dbFile, new File(dir, "tcn-vending-export.db"));
        File journal = getDatabasePath("tcn-local-cash.db-journal");
        if (journal.exists()) copy(journal, new File(dir, "tcn-vending-export.db-journal"));
        Toast.makeText(this, ok ? "Đã sao lưu ra bộ nhớ ngoài" : "Sao lưu thất bại", Toast.LENGTH_SHORT).show();
    }

    private static boolean copy(File source, File dest) {
        if (!source.exists()) return false;
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new FileInputStream(source);
            out = new FileOutputStream(dest);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return true;
        } catch (IOException trouble) {
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { /* best-effort */ }
            if (out != null) try { out.close(); } catch (IOException ignored) { /* best-effort */ }
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
