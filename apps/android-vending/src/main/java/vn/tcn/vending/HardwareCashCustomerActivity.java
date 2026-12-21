package vn.tcn.vending;

import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import tcn.protocol.mdb.MdbCashEvent;
import tcn.protocol.mdb.MdbCashPaymentAdapter;
import tcn.protocol.mdb.MdbDiscoveryCapture;
import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;
import vn.tcn.cash.HardwareCashScreen;

public final class HardwareCashCustomerActivity extends HardwareCashScreen {
    private final MdbCashPaymentAdapter bridge = new MdbCashPaymentAdapter();
    private TextView bridgeStatus;

    @Override protected boolean customerOnly() { return true; }

    @Override protected void renderLocalHardware(LinearLayout page) {
        bridgeStatus = label(page, "", 16);
    }

    @Override protected void onResume() {
        super.onResume();
        String text = "Nhận tiền qua TCN MDB Bridge đang tắt.";
        try {
            MdbDiscoveryCapture capture = MdbDiscoveryCapture.parse(
                    MdbDiscoveryCapture.readTrace(new File(MdbDiscoveryCapture.DEVICE_RESULT)));
            if (capture.errno == 0 && capture.timestamp > 0) {
                for (Frame frame : capture.frames) {
                    if (frame.command() == 0x4B) bridge.observe(frame);
                }
                MdbCashEvent note = bridge.lastObservation();
                if (note != null && note.denomination != null) {
                    text += "\nQuan sát bridge gần nhất " + note.denomination.toPlainString()
                            + " đơn vị bo · Cần đối soát.";
                }
            }
        } catch (IOException unavailable) {
            // Discovery is optional. Common monitoring is independent of this observation.
        }
        bridgeStatus.setText(text);
    }
}
