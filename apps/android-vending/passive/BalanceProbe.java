package vn.tcn.vending.passive;

import android.app.IntentService;
import android.content.Intent;
import android.os.Environment;
import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import tcn.protocol.CashDisplay;

/** Diagnostic build. Only follow newly appended stock log lines. */
public final class BalanceProbe extends IntentService {
    private static final String TAG = "TcnPassive";
    private static final String MARKER = "commondAnalyse() replyData: ";

    public BalanceProbe() { super(TAG); }

    @Override protected void onHandleIntent(Intent intent) {
        File file = new File(Environment.getExternalStorageDirectory(), "microlog.txt");
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            input.seek(input.length());
            boolean deposit = intent != null && intent.getBooleanExtra("deposit", false);
            long deadline = SystemClock.elapsedRealtime() + (deposit ? 300000 : 90000);
            Log.i(TAG, "Listening for new stock frames deposit=" + deposit);
            int samples = 0;
            CashDisplay display = new CashDisplay();
            StringBuilder line = new StringBuilder();
            byte[] buf = new byte[4096];
            while (SystemClock.elapsedRealtime() < deadline) {
                int count = input.read(buf);
                if (count < 0) { SystemClock.sleep(500); continue; }
                for (int i = 0; i < count; i++) {
                    if (buf[i] == '\n') {
                        if (report(line.toString(), display)) samples++;
                        line.setLength(0);
                    } else if (line.length() < 2048) line.append((char) buf[i]);
                }
                if (!deposit && samples >= 3) break;
            }
            Log.i(TAG, "Stopped samples=" + samples);
        } catch (IOException e) { Log.e(TAG, "Stock log unavailable", e); }
    }

    private static boolean report(String line, CashDisplay display) {
        int pos = line.indexOf(MARKER);
        if (pos < 0 || !line.contains("CommunicationCommon--Tcn--")) return false;
        String wire = line.substring(pos + MARKER.length()).trim();
        try {
            Response r = Response.decode(Frame.parse(wire));
            long now = SystemClock.elapsedRealtime();
            if (!display.observe(r, now)) return false;
            Log.i(TAG, "RX" + r.code + " " + display.event() + " balance=" + display.balance(now)
                    + " amount=" + display.amount() + " slot=" + display.slot());
            return true;
        } catch (IllegalArgumentException ignored) { /* Ignore partial or invalid frames. */ }
        return false;
    }
}
