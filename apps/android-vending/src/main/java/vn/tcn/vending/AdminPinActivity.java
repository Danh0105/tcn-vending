package vn.tcn.vending;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** PIN entry (or first-run PIN setup) gating entry into the internal admin area. Never reachable
 *  by a customer except through VendingActivity's 5-second hold on the logo. */
public final class AdminPinActivity extends Activity {
    private static final int INK = 0xFF102838;
    private static final int MUTED = 0xFF405867;
    private static final int PRIMARY = 0xFF087E72;
    private static final int ERROR = 0xFFB91C1C;
    private static final int WHITE = 0xFFFFFFFF;

    private LinearLayout page;
    private EditText pinField;
    private EditText confirmField;
    private TextView message;
    private boolean settingUp;
    private float density;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        density = getResources().getDisplayMetrics().density;
        settingUp = !AdminSession.hasPin(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setBackgroundColor(0xFFF1F5F8);
        int pad = dp(24);
        page.setPadding(pad, pad, pad, pad);
        setContentView(page);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        page.removeAllViews();
        TextView brand = text("KIDO   /   INBOX310", 16, PRIMARY, true);
        brand.setGravity(Gravity.CENTER);
        brand.setPadding(0, 0, 0, dp(16));
        page.addView(brand);
        TextView title = text(settingUp ? "Thiết lập PIN quản lý" : "Đăng nhập quản trị", 30, INK, true);
        title.setGravity(Gravity.CENTER);
        page.addView(title);

        if (!settingUp && AdminSession.isLockedOut()) {
            long sec = AdminSession.lockoutRemainingMs() / 1000 + 1;
            message = text("Nhập sai quá nhiều lần. Thử lại sau " + sec + " giây.", 15, ERROR, true);
            message.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.topMargin = dp(16);
            page.addView(message, params);
            Button back = button("Về màn hình bán hàng");
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { finish(); }
            });
            LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(dp(340), dp(58));
            backParams.topMargin = dp(20);
            page.addView(back, backParams);
            return;
        }

        pinField = pinInput("PIN (4-6 số)");
        page.addView(pinField, fieldParams());
        if (settingUp) {
            confirmField = pinInput("Nhập lại PIN");
            page.addView(confirmField, fieldParams());
        }
        message = text("", 14, ERROR, true);
        message.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(-2, -2);
        messageParams.topMargin = dp(8);
        page.addView(message, messageParams);

        Button submit = button(settingUp ? "Lưu PIN" : "Xác nhận");
        submit.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { submit(); }
        });
        LinearLayout.LayoutParams submitParams = new LinearLayout.LayoutParams(dp(340), dp(58));
        submitParams.topMargin = dp(16);
        page.addView(submit, submitParams);

        Button back = button("Về màn hình bán hàng");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { finish(); }
        });
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(dp(340), dp(58));
        backParams.topMargin = dp(10);
        page.addView(back, backParams);
    }

    private void submit() {
        String pin = pinField.getText().toString().trim();
        if (pin.length() < 4 || pin.length() > 6 || !pin.matches("[0-9]+")) {
            message.setText("PIN phải gồm 4-6 chữ số.");
            return;
        }
        if (settingUp) {
            String confirm = confirmField.getText().toString().trim();
            if (!pin.equals(confirm)) {
                message.setText("Hai lần nhập PIN không khớp.");
                return;
            }
            AdminSession.setPin(this, pin);
            AdminSession.markAuthenticated();
            openHome();
            return;
        }
        if (AdminSession.verifyPin(this, pin)) {
            openHome();
        } else {
            message.setText(AdminSession.isLockedOut() ? "Đã khóa tạm thời do nhập sai nhiều lần."
                    : "Sai PIN. Còn " + AdminSession.remainingAttempts() + " lần thử.");
            pinField.setText("");
            render();
        }
    }

    private void openHome() {
        startActivity(new Intent(this, AdminHomeActivity.class));
        finish();
    }

    private EditText pinInput(String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setTextSize(22);
        input.setGravity(Gravity.CENTER);
        return input;
    }

    private LinearLayout.LayoutParams fieldParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(340), dp(58));
        params.topMargin = dp(20);
        return params;
    }

    private Button button(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextColor(WHITE);
        button.setAllCaps(false);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(label.startsWith("Về") ? INK : PRIMARY);
        button.setBackground(bg);
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
