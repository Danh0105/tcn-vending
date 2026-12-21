package vn.tcn.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import vn.tcn.cash.local.CashTransaction;
import vn.tcn.cash.local.TransactionStore;

/** Local transaction history and confirmed revenue. Revenue counts only confirmed deliveries. */
public final class TransactionHistoryActivity extends AdminBaseActivity {
    private TransactionStore store;
    private LinearLayout page;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new TransactionStore(this);
        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        page.setPadding(inset, inset, inset, inset);
        scroll.addView(page);
        setContentView(scroll);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        store.sweepStalePaid(5 * 60 * 1000L);
        page.removeAllViews();
        Button back = new Button(this);
        back.setText("Quay lại");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { finish(); }
        });
        page.addView(back);
        TextView title = new TextView(this);
        title.setText("Lịch sử giao dịch và doanh thu");
        title.setTextSize(22);
        page.addView(title);
        TextView revenue = new TextView(this);
        revenue.setText("Doanh thu đã xác nhận (chỉ tính giao dịch LIVE/QR thật): " + vnd(store.confirmedRevenue()));
        revenue.setTextSize(18);
        page.addView(revenue);

        List<CashTransaction> rows = store.recent(200);
        if (rows.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Chưa có giao dịch nào.");
            page.addView(empty);
        }
        for (final CashTransaction row : rows) {
            page.addView(row(row));
        }
    }

    private View row(final CashTransaction row) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Math.round(10 * getResources().getDisplayMetrics().density), 0, 0);

        TextView line1 = new TextView(this);
        line1.setText(DateFormat.getDateTimeInstance().format(new Date(row.ts)) + " · Khay " + row.slot
                + " · " + row.productName);
        box.addView(line1);
        TextView line2 = new TextView(this);
        line2.setText("Giá " + vnd(row.price) + " · Nhận " + vnd(row.received)
                + " · Trạng thái " + label(row.status) + " · " + row.source
                + (row.revenueConfirmed ? " · Đã tính doanh thu" : ""));
        box.addView(line2);
        if (row.changeDue > 0) {
            TextView owed = new TextView(this);
            owed.setText("Nợ khách tiền thừa: " + vnd(row.changeDue));
            owed.setTextColor(0xFFB3261E);
            box.addView(owed);
        }
        if (CashTransaction.REVIEW_REQUIRED.equals(row.status)) {
            Button reconcile = new Button(this);
            reconcile.setText("Đối soát · Xác nhận đã giao hàng");
            reconcile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    new AlertDialog.Builder(TransactionHistoryActivity.this)
                            .setTitle("Xác nhận đã giao hàng cho khách?")
                            .setMessage("Chỉ xác nhận sau khi kiểm tra thực tế khách đã nhận hàng và/hoặc tiền thừa đã xử lý.")
                            .setNegativeButton("Hủy", null)
                            .setPositiveButton("Xác nhận", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface dialog, int which) {
                                    store.reconcile(row.id);
                                    render();
                                }
                            }).show();
                }
            });
            box.addView(reconcile);
        }
        return box;
    }

    private static String label(String status) {
        if (CashTransaction.PAID.equals(status)) return "Đã thu tiền, chờ kết quả giao hàng";
        if (CashTransaction.DELIVERED.equals(status)) return "Đã giao hàng";
        if (CashTransaction.REVIEW_REQUIRED.equals(status)) return "Cần đối soát";
        if (CashTransaction.CANCELLED.equals(status)) return "Đã hủy";
        return status;
    }

    private static String vnd(long amount) {
        return String.format(new Locale("vi", "VN"), "%,d ₫", amount);
    }
}
