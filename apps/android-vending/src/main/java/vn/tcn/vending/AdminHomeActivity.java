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
    private static final int INK = 0xFF142735, PRIMARY = 0xFF087E72, WHITE = 0xFFFFFFFF;
    private TextView balance, cash, revenue, count, qr;
    private final android.os.Handler timer = new android.os.Handler();
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            balance.setText(VendingActivity.adminBalance());
            timer.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFFF1F5F8);
        LinearLayout page = column(24);
        scroll.addView(page);
        setContentView(scroll);
        LinearLayout hero = column(24);
        hero.setBackground(panel(INK));
        hero.addView(text("KIDO   /   INBOX310", 15, 0xFF86DFCD, true));
        hero.addView(text("Quản lý máy bán hàng", 30, WHITE, true));
        balance = text("", 20, WHITE, true);
        balance.setPadding(0,dp(18),0,0);
        hero.addView(balance);
        page.addView(hero);
        LinearLayout metrics = row(page);
        revenue = metric(metrics, "Doanh thu đã xác nhận");
        count = metric(metrics, "Sản phẩm trên máy");
        heading(page,"Thanh toán");
        LinearLayout methods = row(page);
        cash = metric(methods, "Tiền mặt");
        qr = metric(methods, "VietQR");
        LinearLayout payments = row(page);
        tile(payments,"Cấu hình thanh toán","Tiền mặt, QR và bảo trì",vn.tcn.admin.CashPaymentConfigActivity.class);
        tile(payments,"Kiểm tra bo mạch","Đọc trạng thái bo và CBA9",null);
        heading(page,"Vận hành");
        LinearLayout stock = row(page);
        tile(stock,"Sản phẩm & tiếp hàng","Giá, hình ảnh và tồn kho",ProductCatalogActivity.class);
        tile(stock,"Giao dịch & doanh thu","Lịch sử và đối soát",TransactionHistoryActivity.class);
        LinearLayout tools = row(page);
        tile(tools,"Quảng cáo","Đổi banner trên máy",BannerConfigActivity.class);
        tile(tools,"Cài đặt","PIN, thanh toán và sao lưu",SettingsActivity.class);
        LinearLayout end = row(page);
        tile(end,"Kỹ thuật nâng cao","Chẩn đoán phần cứng",AdminActivity.class);
        Button back = new Button(this);
        back.setText("Khóa và về bán hàng");
        back.setAllCaps(false);
        back.setTextColor(WHITE);
        back.setBackground(panel(PRIMARY));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { AdminSession.lock(); finish(); }
        });
        cell(end,back);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!AdminSession.isUnlocked() || isFinishing()) return;
        vn.tcn.cash.local.CashConfigStore config = new vn.tcn.cash.local.CashConfigStore(this);
        vn.tcn.cash.local.TransactionStore ledger = new vn.tcn.cash.local.TransactionStore(this);
        revenue.setText(String.format(new java.util.Locale("vi","VN"), "%,d ₫", ledger.confirmedRevenue()));
        count.setText(String.valueOf(new vn.tcn.cash.local.ProductStore(this).all().size()));
        cash.setText(config.cashMaintenance() ? "Đang bảo trì" : !config.liveEnabled() ? "Đã tắt"
                : ledger.hasUnresolvedReview() ? "Cần đối soát" : "Tự mở khi chọn món");
        qr.setText(!config.qrEnabled() ? "Đã tắt" : !getFileStreamPath("payment-device-token").isFile()
                ? "Thiếu cấu hình" : ledger.hasUnresolvedReview() ? "Cần đối soát" : "Đã bật");
        timer.post(refresh);
    }

    private android.graphics.drawable.GradientDrawable panel(int color) {
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(color); bg.setCornerRadius(dp(16)); return bg;
    }
    private LinearLayout column(int padding) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(padding); box.setPadding(p,p,p,p);
        return box;
    }
    private LinearLayout row(LinearLayout page) {
        LinearLayout box = new LinearLayout(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2);
        params.topMargin = dp(14);
        page.addView(box,params);
        return box;
    }
    private void cell(LinearLayout parent,View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,-1,1);
        if (parent.getChildCount() > 0) params.leftMargin = dp(14);
        parent.addView(view,params);
    }
    private void heading(LinearLayout page,String title) {
        TextView label = text(title,22,INK,true);
        label.setPadding(0,dp(24),0,0); page.addView(label);
    }
    private TextView metric(LinearLayout parent,String title) {
        LinearLayout box = column(18); box.setBackground(panel(WHITE));
        box.addView(text(title,15,0xFF536878,false));
        TextView value = text("",21,PRIMARY,true); value.setPadding(0,dp(6),0,0);
        box.addView(value); cell(parent,box); return value;
    }
    private void tile(LinearLayout parent,String title,String subtitle,final Class<?> target) {
        LinearLayout box = column(20);
        box.setBackground(panel(WHITE));
        box.setMinimumHeight(dp(100));
        box.setFocusable(true);
        box.addView(text(title + "   ›",20,INK,true));
        TextView sub = text(subtitle,15,0xFF536878,false);
        sub.setPadding(0,dp(6),0,0); box.addView(sub);
        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!AdminSession.isUnlocked()) return;
                if (target == null) inspectBoard();
                else startActivity(new Intent(AdminHomeActivity.this,target));
            }
        });
        cell(parent,box);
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
        timer.removeCallbacks(refresh);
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
