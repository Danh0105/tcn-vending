package vn.tcn.admin;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.widget.LinearLayout;
import android.widget.Toast;
import vn.tcn.cash.HardwareCashScreen;

public final class HardwareCashAdminActivity extends HardwareCashScreen {
    @Override protected void renderLocalHardware(LinearLayout page) {
        button(page, "Chẩn đoán tiền mặt Common", new Runnable() {
            @Override public void run() {
                Intent screen = new Intent();
                screen.setClassName("vn.tcn.diagnostic", "vn.tcn.diagnostic.CommonCashDiagnosticsActivity");
                try {
                    startActivity(screen);
                } catch (ActivityNotFoundException missing) {
                    Toast.makeText(HardwareCashAdminActivity.this, "Cần cài TCN Diagnostic 0.4.1", Toast.LENGTH_LONG).show();
                }
            }
        });
    }
}
