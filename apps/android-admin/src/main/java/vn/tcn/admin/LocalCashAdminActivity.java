package vn.tcn.admin;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Local navigation only. The Diagnostic process owns the approved UART session and its reports. */
public final class LocalCashAdminActivity extends AdminBaseActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(20 * getResources().getDisplayMetrics().density);
        page.setPadding(inset, inset, inset, inset);
        scroll.addView(page);
        setContentView(scroll);
        label(page, "Quản lý tiền mặt tại máy", 25);
        label(page, "Các truy vấn chỉ đọc cần phiên bảo trì do người vận hành phê duyệt. "
                + "Kết quả Mainboard, UART và số dư hiển thị trong Diagnostic.", 16);
        open(page, "Đọc thông tin bộ nhận tiền · B", "B");
        open(page, "Đọc số dư · G", "G");
        open(page, "Mainboard, UART và trạng thái bảo trì", null);
        open(page, "Nhật ký và điều khiển phiên", null);
    }

    private void open(LinearLayout page, String title, final String query) {
        Button button = new Button(this);
        button.setText(title);
        page.addView(button);
        button.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                Intent intent = new Intent();
                intent.setClassName("vn.tcn.diagnostic", "vn.tcn.diagnostic.CommonCashDiagnosticsActivity");
                if (query != null) intent.putExtra("cash_query", query);
                try {
                    startActivity(intent);
                } catch (ActivityNotFoundException missing) {
                    Toast.makeText(LocalCashAdminActivity.this, "Cần cài TCN Diagnostic", Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void label(LinearLayout page, String value, int size) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        page.addView(label);
    }
}
