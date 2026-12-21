package vn.tcn.vendingsim;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

public final class SimulationActivity extends Activity {
    static final int NAVY = 0xFF142735;
    static final int INK = 0xFF162936;
    static final int MUTED = 0xFF526977;
    static final int LIGHT = 0xFFB6C9D2;
    static final int MINT = 0xFF9EE7D6;
    static final int SURFACE = 0xFFF2F5F7;
    static final int BORDER = 0xFFD8E3E8;
    static final int TEAL = 0xFF087E72;
    static final int PALE = 0xFFD9F2EC;

    private static final int WIDTH = 720;
    private static final int HEIGHT = 1280;
    private static final int WHITE = Color.WHITE;
    private static final long SPIN_MS = 2500;
    private static final long DROP_MS = 700;
    private static final Product[] PRODUCTS = {
        new Product("A01", "Coca Cola 330ml", "12.000 ₫", 8, PALE),
        new Product("A02", "Pepsi 330ml", "12.000 ₫", 6, 0xFFE3EFFB),
        new Product("A03", "Sting 330ml", "10.000 ₫", 2, 0xFFFFF0D7),
        new Product("A04", "Aquafina 500ml", "7.000 ₫", 10, 0xFFEAE6FA)
    };

    private final Handler handler = new Handler();
    private final int[] stock = new int[PRODUCTS.length];
    private FrameLayout stage;
    private Button back;
    private Button purchase;
    private TextView vendStatus;
    private TextView vendHint;
    private SimulationArtwork.Motor motor;
    private int selected = -1;
    private long startedAt = -1;
    private boolean delivered;
    private boolean resumed;
    private final Runnable updateMotor = new Runnable() {
        @Override public void run() { renderMotorFrame(); }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        for (int i = 0; i < PRODUCTS.length; i++) stock[i] = PRODUCTS[i].stock;
        if (saved != null) {
            int[] previousStock = saved.getIntArray("stock");
            if (previousStock != null && previousStock.length == stock.length) {
                System.arraycopy(previousStock, 0, stock, 0, stock.length);
            }
            selected = saved.getInt("selected", -1);
            startedAt = Math.min(saved.getLong("startedAt", -1), SystemClock.elapsedRealtime());
            delivered = saved.getBoolean("delivered");
        }
        stage = new FrameLayout(this);
        stage.setBackgroundColor(SURFACE);
        setContentView(new StageHost(this));
        if (startedAt >= 0) showDispensing();
        else showShop();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (motor != null) renderMotorFrame();
    }

    @Override protected void onPause() {
        resumed = false;
        handler.removeCallbacks(updateMotor);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putIntArray("stock", stock.clone());
        outState.putInt("selected", selected);
        outState.putLong("startedAt", startedAt);
        outState.putBoolean("delivered", delivered);
        super.onSaveInstanceState(outState);
    }

    @Override public void onBackPressed() {
        if (startedAt >= 0) {
            if (delivered) returnToShop();
        } else if (selected >= 0) {
            selected = -1;
            showShop();
        } else {
            super.onBackPressed();
        }
    }

    private void showShop() {
        stage.removeAllViews();
        drawHeader("Máy bán hàng", "Trường Tiểu học A");

        FrameLayout banner = panel(stage, 36, 231, 648, 293, NAVY, 0, 20);
        add(banner, new SimulationArtwork.Banner(this), 0, 0, 648, 293);
        badge(banner, "QUẢNG CÁO", 27, 29, 146, 36, 0xFF1C3443, MINT);
        putText(banner, "Mát lạnh\nmỗi ngày", 28, 72, 405, 140, 52, WHITE, true, Gravity.LEFT);
        putText(banner, "Nước giải khát và đồ ăn nhẹ", 29, 225, 380, 33, 18, LIGHT, true, Gravity.LEFT);

        putText(stage, "Chọn sản phẩm", 36, 560, 648, 36, 26, INK, true, Gravity.LEFT);
        for (int i = 0; i < PRODUCTS.length; i++) drawProduct(i);

        putText(stage, "Mô phỏng mua hàng", 36, 976, 648, 32, 18, MUTED, true, Gravity.LEFT);
        final boolean ready = selected >= 0 && stock[selected] > 0;
        String action = ready ? "Tiếp tục · " + PRODUCTS[selected].price : "Chọn một sản phẩm để tiếp tục";
        purchase = action(stage, action, 36, 1114, 648, 64, new View.OnClickListener() {
            @Override public void onClick(View view) { startDispensing(); }
        });
        purchase.setEnabled(ready);
        if (!ready) purchase.setTextColor(MUTED);
        drawFooter();
    }

    private void drawProduct(final int index) {
        Product product = PRODUCTS[index];
        int x = index % 2 == 0 ? 36 : 370;
        int y = index < 2 ? 624 : 791;
        boolean active = selected == index;
        FrameLayout card = panel(stage, x, y, 314, 147, active ? 0xFFEFF8F6 : WHITE, active ? TEAL : BORDER, 18);
        if (Build.VERSION.SDK_INT >= 19) {
            card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        FrameLayout icon = panel(card, 17, 19, 45, 45, product.color, 0, 12);
        add(icon, new SimulationArtwork.PackageIcon(this), 9, 9, 27, 27);
        badge(card, product.slot, 224, 22, 70, 36, SURFACE, MUTED);
        putText(card, product.name, 18, 75, 278, 30, 21, INK, true, Gravity.LEFT);
        String price = stock[index] > 0 ? product.price : "Hết hàng";
        putText(card, price, 18, 111, 278, 26, 20, stock[index] > 0 ? TEAL : MUTED, true, Gravity.LEFT);

        String description = product.name + ", ô " + product.slot + ", " + price
                + (active ? ", đã chọn" : "");
        Button target = button("", 20, INK);
        target.setContentDescription(description);
        target.setBackground(buttonFill(Color.TRANSPARENT, 0x16087E72, Color.TRANSPARENT, 18));
        target.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                selected = index;
                showShop();
            }
        });
        target.setEnabled(stock[index] > 0);
        target.setSelected(active);
        add(stage, target, x, y, 314, 147);
    }

    private void startDispensing() {
        if (startedAt >= 0 || selected < 0 || stock[selected] <= 0) return;
        startedAt = SystemClock.elapsedRealtime();
        showDispensing();
        renderMotorFrame();
    }

    private void showDispensing() {
        stage.removeAllViews();
        Product product = PRODUCTS[selected];
        drawHeader("Xuất hàng", "Lượt mua mô phỏng");
        back.setEnabled(false);

        FrameLayout details = panel(stage, 36, 241, 648, 105, WHITE, BORDER, 20);
        putText(details, product.name, 18, 12, 485, 40, 30, INK, true, Gravity.LEFT);
        putText(details, product.price, 18, 56, 450, 31, 21, TEAL, true, Gravity.LEFT);
        badge(details, product.slot, 538, 32, 91, 41, PALE, TEAL);

        motor = new SimulationArtwork.Motor(this);
        add(stage, motor, 126, 368, 468, 490);
        vendStatus = putText(stage, "Đang quay motor ô " + product.slot, 36, 880, 648, 53,
                32, INK, true, Gravity.CENTER_HORIZONTAL);
        if (Build.VERSION.SDK_INT >= 19) {
            vendStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
        vendHint = putText(stage, "Vui lòng chờ sản phẩm rơi xuống khay nhận", 36, 942, 648, 55,
                22, MUTED, false, Gravity.CENTER_HORIZONTAL);
        purchase = action(stage, "Đang xuất hàng…", 36, 1114, 648, 64, new View.OnClickListener() {
            @Override public void onClick(View view) { returnToShop(); }
        });
        purchase.setEnabled(false);
        purchase.setTextColor(MUTED);
        drawFooter();
    }

    private void renderMotorFrame() {
        handler.removeCallbacks(updateMotor);
        long elapsed = Math.max(0L, SystemClock.elapsedRealtime() - startedAt);
        if (elapsed >= SPIN_MS + DROP_MS && !delivered) {
            stock[selected]--;
            delivered = true;
        }
        float rotation = Math.min(elapsed, SPIN_MS) * 1080f / SPIN_MS;
        float drop = delivered ? 1f : Math.max(0f, (elapsed - SPIN_MS) / (float) DROP_MS);
        motor.setProgress(rotation, drop);
        if (delivered) {
            vendStatus.setText("Xuất hàng thành công");
            vendHint.setText("Sản phẩm đã vào khay nhận mô phỏng");
            purchase.setText("Chọn sản phẩm khác");
            purchase.setTextColor(WHITE);
            purchase.setEnabled(true);
            back.setEnabled(true);
        } else {
            if (elapsed >= SPIN_MS && !vendStatus.getText().equals("Sản phẩm đang rơi")) {
                vendStatus.setText("Sản phẩm đang rơi");
            }
            if (resumed) handler.postDelayed(updateMotor, 16);
        }
    }

    private void returnToShop() {
        if (!delivered) return;
        handler.removeCallbacks(updateMotor);
        motor = null;
        selected = -1;
        startedAt = -1;
        delivered = false;
        showShop();
    }

    private void drawHeader(String title, String subtitle) {
        panel(stage, 0, 0, WIDTH, 211, NAVY, 0, 0);
        panel(stage, 0, 0, WIDTH, 6, 0xFF5BD2BB, 0, 0);
        back = button("‹", 39, MINT);
        back.setContentDescription("Quay lại");
        back.setBackground(buttonFill(0xFF1C3443, 0xFF395361, 0xFF1C3443, 14));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { onBackPressed(); }
        });
        add(stage, back, 36, 44, 53, 53);
        putText(stage, title, 105, 38, 442, 64, 47, WHITE, true, Gravity.LEFT);
        putText(stage, subtitle, 36, 113, 648, 36, 23, LIGHT, false, Gravity.LEFT);
        badge(stage, "VM001", 565, 47, 119, 42, 0xFF1C3443, MINT);
    }

    private void drawFooter() {
        panel(stage, 0, 1202, WIDTH, 78, WHITE, 0, 0);
        panel(stage, 0, 1202, WIDTH, 2, BORDER, 0, 0);
        putText(stage, "VM001  /  Trường Tiểu học A", 36, 1224, 490, 34, 18, MUTED, true, Gravity.LEFT);
        putText(stage, "TCN", 532, 1224, 152, 34, 18, MUTED, true, Gravity.RIGHT);
    }

    private Button action(FrameLayout parent, String title, int x, int y, int width, int height,
                          View.OnClickListener listener) {
        Button button = button(title, 23, WHITE);
        button.setBackground(buttonFill(TEAL, 0xFF00665D, BORDER, 15));
        button.setOnClickListener(listener);
        add(parent, button, x, y, width, height);
        return button;
    }

    private Button button(String value, int size, int color) {
        Button button = new Button(this);
        styleText(button, value, size, color, true, Gravity.CENTER_HORIZONTAL);
        button.setAllCaps(false);
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private TextView putText(FrameLayout parent, String value, int x, int y, int width, int height,
                             int size, int color, boolean bold, int gravity) {
        TextView text = new TextView(this);
        styleText(text, value, size, color, bold, gravity);
        add(parent, text, x, y, width, height);
        return text;
    }

    private void styleText(TextView view, String value, int size, int color, boolean bold, int gravity) {
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL | gravity);
        view.setIncludeFontPadding(false);
        view.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    private void badge(FrameLayout parent, String label, int x, int y, int width, int height,
                       int background, int foreground) {
        TextView text = putText(parent, label, x, y, width, height, 17, foreground, true, Gravity.CENTER_HORIZONTAL);
        text.setBackground(shape(background, 0, 18));
    }

    private FrameLayout panel(FrameLayout parent, int x, int y, int width, int height,
                              int color, int stroke, int radius) {
        FrameLayout panel = new FrameLayout(this);
        panel.setBackground(shape(color, stroke, radius));
        add(parent, panel, x, y, width, height);
        return panel;
    }

    private static void add(FrameLayout parent, View child, int x, int y, int width, int height) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height, Gravity.TOP | Gravity.LEFT);
        params.leftMargin = x;
        params.topMargin = y;
        parent.addView(child, params);
    }

    private static GradientDrawable shape(int color, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        if (stroke != 0) shape.setStroke(stroke == TEAL ? 3 : 1, stroke);
        return shape;
    }

    private static StateListDrawable buttonFill(int normal, int pressed, int disabled, int radius) {
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {-android.R.attr.state_enabled}, shape(disabled, 0, radius));
        background.addState(new int[] {android.R.attr.state_pressed}, shape(pressed, 0, radius));
        background.addState(new int[] {android.R.attr.state_focused}, shape(normal, MINT, radius));
        background.addState(new int[0], shape(normal, 0, radius));
        return background;
    }

    private final class StageHost extends FrameLayout {
        StageHost(Context context) {
            super(context);
            setBackgroundColor(NAVY);
            addView(stage, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
            stage.setPivotX(0);
            stage.setPivotY(0);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            float scale = Math.min(width / (float) WIDTH, height / (float) HEIGHT);
            stage.setScaleX(scale);
            stage.setScaleY(scale);
            stage.setTranslationX((width - WIDTH * scale) / 2);
            stage.setTranslationY((height - HEIGHT * scale) / 2);
        }
    }

    private static final class Product {
        final String slot;
        final String name;
        final String price;
        final int stock;
        final int color;

        Product(String slot, String name, String price, int stock, int color) {
            this.slot = slot;
            this.name = name;
            this.price = price;
            this.stock = stock;
            this.color = color;
        }
    }
}
