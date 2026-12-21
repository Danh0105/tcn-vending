package vn.tcn.vending;

import android.content.Context;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import tcn.protocol.Frame;

/** Reads the same board-evidence snapshot the Diagnostic tooling captures. Read-only, no UART access. */
final class SlotInventory {
    private static final String PATH = "/data/local/tmp/tcn-diagnostic-guard/motor-inventory";
    private static final String EVIDENCE = "/data/local/tmp/tcn-diagnostic-guard/slot-evidence.json";
    private static final String PREFS = "hardware-slot-inventory";
    private static final long STALE_MS = 24L * 60 * 60 * 1000;

    final String firmware;
    final Map<Integer, Integer> slots;
    private final Map<Integer, JSONObject> evidence;

    SlotInventory(String firmware, Map<Integer, Integer> slots) {
        this(firmware, slots, new LinkedHashMap<Integer, JSONObject>());
    }

    private SlotInventory(String firmware, Map<Integer, Integer> slots, Map<Integer, JSONObject> evidence) {
        this.firmware = firmware;
        this.slots = Collections.unmodifiableMap(slots);
        this.evidence = Collections.unmodifiableMap(evidence);
    }

    static SlotInventory read() throws IOException {
        BufferedReader input = new BufferedReader(new FileReader(PATH));
        try {
            String firmware = input.readLine();
            if (firmware == null || !firmware.matches("[0-9]{5}(\\.[0-9]+)+")) {
                throw new IOException("Dữ liệu firmware không hợp lệ");
            }
            Map<Integer, Integer> slots = new LinkedHashMap<Integer, Integer>();
            String line;
            while ((line = input.readLine()) != null) {
                if (!line.matches("[1-9][0-9]{0,2} [0-9]{1,3}")) {
                    throw new IOException("Dữ liệu khay không hợp lệ");
                }
                String[] fields = line.split(" ");
                slots.put(Integer.valueOf(fields[0]), Integer.valueOf(fields[1]));
            }
            return new SlotInventory(firmware, slots);
        } finally {
            input.close();
        }
    }

    static SlotInventory read(Context context) throws IOException {
        SlotInventory baseline = read();
        Map<Integer, JSONObject> rows = new LinkedHashMap<Integer, JSONObject>();
        try {
            BufferedReader input = new BufferedReader(new FileReader(EVIDENCE));
            try {
                String line = input.readLine();
                if (line != null) merge(rows, new JSONObject(line).optJSONArray("observations"));
            } finally {
                input.close();
            }
        } catch (IOException ignored) {
            // Existing devices have only the legacy inventory file.
        } catch (JSONException malformed) {
            android.util.Log.w("TcnInventory", "Invalid staged inventory evidence");
        }
        String storage = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("observations", "[]");
        try {
            merge(rows, new JSONArray(storage));
        } catch (JSONException malformed) {
            android.util.Log.w("TcnInventory", "Invalid local inventory evidence");
        }
        return baseline.withEvidence(rows);
    }

    private static void merge(Map<Integer, JSONObject> rows, JSONArray observations) {
        if (observations == null) return;
        for (int index = 0; index < observations.length(); index++) {
            JSONObject supplied = observations.optJSONObject(index);
            if (supplied == null || !InventoryQuery.SOURCE.equals(supplied.optString("source"))) continue;
            JSONObject row;
            try {
                row = InventoryQuery.decode(Frame.parse(supplied.optString("rawFrame")), supplied.optLong("verifiedAt"));
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            if (row == null) continue;
            int slot = row.optInt("slot");
            JSONObject previous = rows.get(slot);
            if (previous == null || row.optLong("verifiedAt") > previous.optLong("verifiedAt")) rows.put(slot, row);
        }
    }

    SlotInventory updated(Context context, JSONArray observations) {
        Map<Integer, JSONObject> rows = new LinkedHashMap<Integer, JSONObject>(evidence);
        merge(rows, observations);
        SlotInventory next = withEvidence(rows);
        if (!context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("observations", next.observations().toString()).commit()) {
            android.util.Log.w("TcnInventory", "Slot evidence could not be saved locally");
        }
        return next;
    }

    private SlotInventory withEvidence(Map<Integer, JSONObject> rows) {
        Map<Integer, Integer> status = new LinkedHashMap<Integer, Integer>(slots);
        for (Map.Entry<Integer, JSONObject> entry : rows.entrySet()) {
            status.put(entry.getKey(), entry.getValue().optInt("workStatus"));
        }
        return new SlotInventory(firmware, status, rows);
    }

    JSONArray observations() {
        return new JSONArray(evidence.values());
    }

    boolean outOfStock(int slot) {
        JSONObject row = evidence.get(slot);
        return row != null && row.optInt("quantity", -1) == 0;
    }

    boolean stale(int slot) {
        JSONObject row = evidence.get(slot);
        return slots.containsKey(slot) && (row == null || System.currentTimeMillis() - row.optLong("verifiedAt") >= STALE_MS);
    }

    JSONObject snapshot(ShelfLayout shelf, String state, int capturedRecords) {
        JSONArray configured = new JSONArray(shelf.configuredSlots());
        try {
            return new JSONObject().put("configuredSlots", configured).put("observations", observations())
                    .put("captureState", state).put("capturedRecords", capturedRecords);
        } catch (JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
    }
}
