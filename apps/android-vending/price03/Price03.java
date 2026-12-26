package vn.tcn.vending.price03;

import android.app.ActivityManager;
import android.app.IntentService;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;

/** One maintenance operation for the INBOX310 .94; no arbitrary commands or prices. */
public final class Price03 extends IntentService {
    static { System.loadLibrary("price03"); }
    private static native int openPort();
    private static native int send(int fd, int command);
    private static native int readPort(int fd, byte[] bytes);
    private static native void closePort(int fd);
    private static final String TAG = "TcnPrice03";
    private static final String RESTORE = Frame.build("|P|74|3|3|5|").wire;
    private String reply;
    private final StreamingParser parser = new StreamingParser();
    private final byte[] bytes = new byte[512];
    private int fd;
    private boolean busy;
    public Price03() { super(TAG); }
    private void checkOwner() throws IOException {
        ActivityManager am = (ActivityManager)getSystemService(ACTIVITY_SERVICE);
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
            if (p.processName.startsWith("com.tcn.vending") || p.processName.startsWith("vn.tcn.vending.uartread"))
                throw new IOException("Another UART app is running");
    }
    private void transmit(int op) throws IOException {
        checkOwner();
        String wire = op == 74 ? RESTORE : Frame.build("|O|74|" + op + "|").wire;
        int n = send(fd, op);
        Log.i(TAG,"TX " + wire + " bytes=" + n);
        if (n != wire.length()) throw new IOException("Short write; do not repeat");
    }
    private void listen(int ms, int slot) throws IOException {
        long until = SystemClock.elapsedRealtime() + ms;
        reply = null;
        while (SystemClock.elapsedRealtime() < until) {
            int n = readPort(fd, bytes);
            if (n < 0) throw new IOException("Read failed " + n);
            if (n == 0 && reply != null) break;
            if (n == 0) continue;
            for (Frame f : parser.feed(Arrays.copyOf(bytes,n))) {
                Response r = Response.decode(f);
                if (r.kind == Response.Kind.SLOT_INFO) {
                    if (r.slot() == 3) Log.i(TAG,"RX " + f.wire);
                } else if (r.kind == Response.Kind.CONFIG_INFO && "74".equals(r.field(1))) {
                    Log.i(TAG,"RX " + f.wire);
                    if (slot == 0 || reply != null || !r.field(2).matches("[0-9]{1,9}"))
                        throw new IOException("Unexpected price reply");
                    reply = r.field(2);
                } else if (r.kind == Response.Kind.CONFIG_OK) Log.i(TAG,"RX " + f.wire);
                else if (r.kind == Response.Kind.SELECTED || r.kind == Response.Kind.CASH_RESULT
                        || r.kind == Response.Kind.BILL_INPUT || r.kind == Response.Kind.COIN_INPUT
                        || r.kind == Response.Kind.REFUND || r.kind == Response.Kind.CANCEL_PAYMENT
                        || r.machineStateSubtype() == 20) busy = true;
            }
        }
    }
    private Map<Integer,String> snapshot(String stage) throws IOException {
        Map<Integer,String> prices = new TreeMap<Integer,String>();
        // RX35 omits the slot number. Allow only one outstanding query and stop on timeout.
        for (int i = 0; i <= 49; i++) {
            int slot = i == 0 || i == 49 ? 3 : (i == 3 ? 49 : i);
            transmit(slot);
            listen(3000, slot);
            if (reply == null || busy || parser.rejectedFrames() != 0 || parser.hasPartialFrame())
                throw new IOException("Incomplete or busy at slot " + slot);
            String prior = prices.put(slot,reply);
            if (prior != null && !prior.equals(reply)) throw new IOException("Price changed during read");
        }
        Log.i(TAG,stage + " count=" + prices.size() + " prices=" + prices);
        return prices;
    }
    @Override protected void onHandleIntent(Intent intent) {
        fd = -1;
        try {
            Frame.parse(RESTORE);
            checkOwner();
            fd = openPort();
            if (fd < 0) throw new IOException("Open failed " + fd);
            listen(2500, 0);
            Map<Integer,String> before = snapshot("BEFORE");
            if (intent == null || !intent.getBooleanExtra("restore03",false)) return;
            if (busy || before.size() != 49 || !"6".equals(before.get(3))
                    || parser.rejectedFrames() != 0 || parser.hasPartialFrame())
                throw new IOException("Precondition not met; no price write");
            if (getSharedPreferences("once",0).contains("attempted")
                    || !getSharedPreferences("once",0).edit().putBoolean("attempted",true).commit())
                throw new IOException("Write already attempted or marker unavailable");
            transmit(74);
            listen(2000,0);
            Map<Integer,String> after = snapshot("AFTER");
            before.put(3,"5");
            Log.i(TAG, "VERIFIED=" + (before.equals(after) && !busy && parser.rejectedFrames()==0 && !parser.hasPartialFrame()));
        } catch (Exception e) { Log.e(TAG,"STOP " + e); }
        finally {
            if (fd >= 0) closePort(fd);
            Log.i(TAG,"CLOSED rejected=" + parser.rejectedFrames());
        }
    }
}
