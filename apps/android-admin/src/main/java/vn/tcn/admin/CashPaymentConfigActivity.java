package vn.tcn.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import vn.tcn.cash.local.CashConfigStore;

/** Cash-method configuration. LIVE stays locked until the operator explicitly confirms hardware is verified. */
public final class CashPaymentConfigActivity extends AdminBaseActivity {
    private CashConfigStore config;
    private Switch liveSwitch;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        config = new CashConfigStore(this);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        page.setPadding(inset, inset, inset, inset);
        scroll.addView(page);
        setContentView(scroll);

        Button back = new Button(this);
        back.setText("Quay lại");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { finish(); }
        });
        page.addView(back);
        TextView title = new TextView(this);
        title.setText("Cấu hình thanh toán tiền mặt");
        title.setTextSize(22);
        page.addView(title);

        Switch mockSwitch = new Switch(this);
        mockSwitch.setText("Bật mô phỏng thanh toán (MOCK) trên giao diện khách hàng");
        mockSwitch.setChecked(config.mockEnabled());
        page.addView(mockSwitch);
        mockSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                config.setMockEnabled(checked);
            }
        });

        TextView liveNote = new TextView(this);
        liveNote.setText("\nNhận tiền thật qua Mainboard (RX2/RX5). Chỉ bật khi đã xác minh phần cứng "
                + "(Query B và Query G) thành công trên máy thật. Khi tắt, giao diện khách hàng hiển thị "
                + "trạng thái khóa rõ ràng và không gửi lệnh bật nhận tiền.");
        page.addView(liveNote);
        liveSwitch = new Switch(this);
        liveSwitch.setText("Bật nhận tiền thật (LIVE)");
        liveSwitch.setChecked(config.liveEnabled());
        page.addView(liveSwitch);
        liveSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                if (!checked) {
                    config.setLiveEnabled(false);
                    return;
                }
                liveSwitch.setChecked(false);
                confirmLive();
            }
        });

        TextView modeTitle = new TextView(this);
        modeTitle.setText("\nChế độ vận hành");
        modeTitle.setTextSize(18);
        page.addView(modeTitle);
        Switch localOnlySwitch = new Switch(this);
        localOnlySwitch.setText("LOCAL_ONLY · Chặn toàn bộ lệnh xuất hàng từ xa (VPS)");
        localOnlySwitch.setChecked(config.localOnly());
        page.addView(localOnlySwitch);
        localOnlySwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                config.setLocalOnly(checked);
            }
        });
        Switch maintenanceSwitch = new Switch(this);
        maintenanceSwitch.setText("CASH_MAINTENANCE · Đang bảo trì tiền mặt, chặn lệnh xuất hàng từ xa");
        maintenanceSwitch.setChecked(config.cashMaintenance());
        page.addView(maintenanceSwitch);
        maintenanceSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                config.setCashMaintenance(checked);
            }
        });

        final TextView status = new TextView(this);
        page.addView(status);
        refreshStatus(status);
    }

    private void refreshStatus(TextView status) {
        status.setText("\nTrạng thái hiện tại: " + (config.liveEnabled() ? "LIVE đang bật (chỉ giám sát)" : "LIVE đang khóa")
                + " · " + (config.mockEnabled() ? "MOCK đang bật" : "MOCK đang tắt")
                + " · " + (config.localOnly() ? "LOCAL_ONLY" : "Cho phép lệnh từ xa")
                + " · " + (config.cashMaintenance() ? "Đang bảo trì tiền mặt" : "Không bảo trì"));
    }

    private void confirmLive() {
        new AlertDialog.Builder(this)
                .setTitle("Xác nhận bật giám sát nhận tiền thật?")
                .setMessage("LIVE chỉ mở màn hình lắng nghe UART (RX2/RX5) để theo dõi số dư bo, không dùng để "
                        + "thanh toán: chưa có bằng chứng xác minh CBA9 và hệ số quy đổi đơn vị sang VND, nên "
                        + "không có nút xác nhận thủ công thay thế. Chỉ bật khi muốn giám sát telemetry bo trong "
                        + "lúc chờ xác minh phần cứng; không gửi lệnh bật nhận tiền tới Mainboard.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Đã hiểu, bật giám sát", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        config.setLiveEnabled(true);
                        liveSwitch.setChecked(true);
                    }
                }).show();
    }
}
