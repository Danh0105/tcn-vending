package vn.tcn.diagnostic;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class MotorInventory {
    final String firmware;
    final Map<Integer, Integer> slots;

    MotorInventory(String firmware, Map<Integer, Integer> slots) {
        this.firmware = firmware;
        this.slots = Collections.unmodifiableMap(slots);
    }

    static MotorInventory read() throws IOException {
        BufferedReader input = new BufferedReader(new FileReader("/data/local/tmp/tcn-diagnostic-guard/motor-inventory"));
        try {
            String firmware = input.readLine();
            if (firmware == null || !firmware.matches("[0-9]{5}(\\.[0-9]+)+")) throw new IOException("Invalid board firmware evidence");
            Map<Integer, Integer> slots = new LinkedHashMap<Integer, Integer>();
            String line;
            while ((line = input.readLine()) != null) {
                if (!line.matches("[1-9][0-9]{0,2} [0-9]{1,3}")) throw new IOException("Invalid board slot evidence");
                String[] fields = line.split(" ");
                slots.put(Integer.valueOf(fields[0]), Integer.valueOf(fields[1]));
            }
            return new MotorInventory(firmware, slots);
        } finally {
            input.close();
        }
    }
}
