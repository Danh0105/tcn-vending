package vn.tcn.vending;

import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import tcn.protocol.Commands;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;
import vn.tcn.vending.transport.NativeSerialTransport;

/** Read-only inventory exchange. Called on the same worker as vending. */
final class InventoryQuery {
    static final String SOURCE = "TCN_COMMON_RX25";
    private static final String TAG = "TcnInventory";
    private static final int WINDOW_MS = 15_000;
    private static final int PASSIVE_WINDOW_MS = 30_000;
    private static final int QUIET_MS = 6_000;
    private static final int MAX_RX = 65_536;

    static final class Result {
        final LinkedHashMap<Integer, JSONObject> rows = new LinkedHashMap<Integer, JSONObject>();
        String state = "TIMEOUT";

        JSONArray observations() {
            return new JSONArray(rows.values());
        }
    }

    interface Observer { void onFrame(Response response); }

    static Result read(NativeSerialTransport uart, Set<Integer> configuredSlots, Observer observer) {
        Result result = new Result();
        Set<Integer> postQuery = new HashSet<Integer>();
        StreamingParser parser = new StreamingParser();
        byte[] buffer = new byte[NativeSerialTransport.MAX_IO];
        int totalBytes = 0;
        int txBytes = 0;
        boolean openedHere = !uart.isOpen();
        try {
            if (openedHere) uart.openSerial();
            int probeBytes = uart.readSerial(buffer, 100);
            totalBytes += probeBytes;
            if (probeBytes > 0) collect(result, parser, buffer, probeBytes, null, null);
            Frame request = Commands.query(Commands.Query.SLOTS);
            uart.querySlots();
            txBytes = request.bytes().length;
            Log.i(TAG, "TX " + request.wire + " preflight_rx=" + probeBytes);
            long started = SystemClock.elapsedRealtime();
            long lastSlot = started;
            while (SystemClock.elapsedRealtime() - started < WINDOW_MS + PASSIVE_WINDOW_MS) {
                int length = uart.readSerial(buffer, 200);
                totalBytes += length;
                if (totalBytes > MAX_RX) throw new IOException("RX byte limit exceeded");
                if (length > 0) {
                    int count = collect(result, parser, buffer, length, postQuery, observer);
                    if (count > 0) {
                        lastSlot = SystemClock.elapsedRealtime();
                    }
                }
                if (!postQuery.isEmpty() && postQuery.containsAll(configuredSlots)
                        && SystemClock.elapsedRealtime() - lastSlot >= QUIET_MS) break;
            }
            if (!postQuery.isEmpty()) result.state = postQuery.containsAll(configuredSlots) ? "COMPLETE" : "PARTIAL";
        } catch (IOException failure) {
            result.state = "IO_ERROR";
            Log.w(TAG, failure.getMessage());
        } finally {
            if (openedHere) uart.closeSerial();
            Log.i(TAG, result.state + " tx_bytes=" + txBytes + " rx_bytes=" + totalBytes
                    + " rx25_slots=" + result.rows.size() + " parser_rejected=" + parser.rejectedFrames());
        }
        return result;
    }

    private static int collect(Result result, StreamingParser parser, byte[] buffer, int length,
                               Set<Integer> postQuery, Observer observer) {
        int count = 0;
        for (Frame frame : parser.feed(Arrays.copyOf(buffer, length))) {
            if (observer != null && !"25".equals(frame.fields.get(0))) observer.onFrame(Response.decode(frame));
            JSONObject row = decode(frame, System.currentTimeMillis());
            if (row != null) {
                result.rows.put(row.optInt("slot"), row);
                if (postQuery != null) postQuery.add(row.optInt("slot"));
                Log.i(TAG, "RX25 slot=" + row.optInt("slot") + " checksum=" + row.optInt("checksum"));
                count++;
            }
        }
        return count;
    }

    static JSONObject decode(Frame frame, long verifiedAt) {
        Response response = Response.decode(frame);
        if (response.kind != Response.Kind.SLOT_INFO || frame.fields.size() < 11
                || response.slot() < 1 || response.slot() > 999 || verifiedAt <= 0
                || !response.field(2).matches("[0-9]{1,3}") || !response.field(5).matches("[0-9]{1,9}")) return null;
        String status = response.field(6).trim();
        if (!status.matches("[0-9]{1,3}(\\.0+)?")) return null;
        String integerStatus = status.split("\\.")[0];
        try {
            return new JSONObject().put("slot", response.slot()).put("workStatus", Integer.parseInt(integerStatus))
                    .put("quantity", Integer.parseInt(response.field(5))).put("rawFrame", frame.wire)
                    .put("verifiedAt", verifiedAt).put("checksum", Integer.parseInt(Frame.checksum(frame.payload)))
                    .put("source", SOURCE);
        } catch (JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
    }
}
