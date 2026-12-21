package vn.tcn.vending;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import vn.tcn.admin.AdminActivity;
import vn.tcn.admin.ProductCatalogActivity;
import vn.tcn.admin.TransactionHistoryActivity;

/** "Quản lý máy bán hàng": the simple staff-facing admin home, reached only through AdminPinActivity.
 *  Technical/UART/hardware tools live one tap further in, under "Kỹ thuật nâng cao". */
public final class AdminHomeActivity extends vn.tcn.admin.AdminBaseActivity {
    private static final int INK = 0xFF111827;
    private static final int PRIMARY = 0xFF003D99;
    private static final int BORDER = 0xFF94A3B8;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int SURFACE = 0xFFF1F5F9;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroller = new ScrollView(this);
        scroller.setBackgroundColor(WHITE);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        page.setPadding(pad, pad, pad, pad);
        scroller.addView(page);
        setContentView(scroller);

        TextView title = text("Quản lý máy bán hàng", 26, INK, true);
        page.addView(title);
        Button board = new Button(this);
        board.setText("Kiểm tra Mainboard & CBA9");
        board.setTextColor(WHITE);
        board.setBackgroundColor(PRIMARY);
        board.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { inspectBoard(); }
        });
        page.addView(board, new LinearLayout.LayoutParams(-1, -2));
        page.addView(text("Chỉ đọc · Không đưa tiền vào máy khi kiểm tra", 14, INK, false));


        tile(page, "Sản phẩm", "Thêm, sửa sản phẩm, giá, ảnh và tồn kho", ProductCatalogActivity.class);
        tile(page, "Bổ sung hàng", "Cập nhật số lượng tồn kho theo khay", ProductCatalogActivity.class);
        tile(page, "Giao dịch", "Lịch sử bán hàng, tìm theo ngày/sản phẩm", TransactionHistoryActivity.class);
        tile(page, "Doanh thu", "Doanh thu đã xác nhận, số giao dịch", TransactionHistoryActivity.class);
        tile(page, "Quảng cáo", "Banner hiển thị trên màn hình bán hàng", BannerConfigActivity.class);
        tile(page, "Cài đặt", "Mật khẩu, thanh toán QR, sao lưu dữ liệu", SettingsActivity.class);

        Button advanced = new Button(this);
        advanced.setText("Kỹ thuật nâng cao");
        advanced.setTextColor(PRIMARY);
        LinearLayout.LayoutParams advancedParams = new LinearLayout.LayoutParams(-1, -2);
        advancedParams.topMargin = dp(24);
        advanced.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { startActivity(new Intent(AdminHomeActivity.this, AdminActivity.class)); }
        });
        page.addView(advanced, advancedParams);

        Button back = new Button(this);
        back.setText("Về màn hình bán hàng");
        back.setTextColor(WHITE);
        back.setBackgroundColor(PRIMARY);
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(-1, -2);
        backParams.topMargin = dp(12);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { AdminSession.lock(); finish(); }
        });
        page.addView(back, backParams);
    }

    private void tile(LinearLayout page, String title, String subtitle, final Class<?> target) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(16), dp(16), dp(16), dp(16));
        row.setBackgroundColor(SURFACE);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { startActivity(new Intent(AdminHomeActivity.this, target)); }
        });
        row.addView(text(title, 19, INK, true));
        TextView sub = text(subtitle, 14, 0xFF374151, false);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-1, -2);
        subParams.topMargin = dp(2);
        row.addView(sub, subParams);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(12);
        page.addView(row, rowParams);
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
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private VendController.BoardProbe probe;
    private android.app.AlertDialog boardDialog;
    @Override protected void onPause() {
        if (probe != null) probe.stopped = true;
        if (boardDialog != null) boardDialog.dismiss();
        super.onPause();
    }

    private void inspectBoard() {
        if (!AdminSession.isUnlocked() || probe != null) return;
        final TextView output = text("Đang đọc bo, tối đa khoảng 18 giây. Không đưa tiền vào máy.", 16, INK, false);
        output.setPadding(dp(18), dp(12), dp(18), dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(output);
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("Mainboard & CBA9").setView(scroll).setNegativeButton("Đóng", null).create();
        boardDialog = dialog;
        final VendController.BoardProbe current = new VendController.BoardProbe();
        probe = current;
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) {
                current.stopped = true;
                if (boardDialog == dialog) boardDialog = null;
            }
        });
        dialog.show();
        BoardErrorUi.inspect(AdminHomeActivity.this, current, new VendController.BoardResult() {
            @Override public void show(String report) {
                probe = null;
                if (dialog.isShowing() && !isFinishing() && AdminSession.isUnlocked()) {
                    output.setText(report + "\nO42/43 · Checksum xu/giấy\nO63/64 · Giao tiếp/mã lỗi\nO65/66 · Cho phép giấy/xu\nO68 · Giới hạn theo đơn vị bo\nChỉ đọc Mainboard. Chưa xác minh trực tiếp đầu nhận tiền.");
                }
            }
        });
    }
}
