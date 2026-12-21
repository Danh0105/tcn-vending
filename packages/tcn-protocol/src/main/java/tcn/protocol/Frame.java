package tcn.protocol;

import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class Frame {
    static final String START = "$$$";
    static final String END = "%%%";
    private static final Charset ASCII = Charset.forName("US-ASCII");
    public final String payload;
    public final String wire;
    public final List<String> fields;

    private Frame(String payload, String wire) {
        this.payload = payload;
        this.wire = wire;
        String[] tokens = payload.substring(1, payload.length() - 1).split("\\|", -1);
        fields = Collections.unmodifiableList(Arrays.asList(tokens));
    }

    public static String checksum(String payload) {
        if (payload == null || payload.length() == 0) {
            return "";
        }
        int sum = 0;
        for (int i = 0; i < payload.length(); i++) {
            sum += payload.charAt(i);
        }
        return Integer.toString(sum);
    }

    public static Frame build(String payload) {
        if (!validPayload(payload)) {
            throw new IllegalArgumentException("Invalid Common payload");
        }
        return new Frame(payload, START + payload + checksum(payload) + END);
    }

    /** Validates the full envelope and canonical decimal checksum. */
    public static Frame parse(String wire) {
        if (wire == null || !wire.startsWith(START) || !wire.endsWith(END)) {
            throw new IllegalArgumentException("Invalid Common envelope");
        }
        int separator = wire.lastIndexOf('|');
        if (separator < START.length()) {
            throw new IllegalArgumentException("Missing Common payload");
        }
        String payload = wire.substring(START.length(), separator + 1);
        String received = wire.substring(separator + 1, wire.length() - END.length());
        if (!validPayload(payload) || !checksum(payload).equals(received)) {
            throw new IllegalArgumentException("Invalid Common payload or checksum");
        }
        return new Frame(payload, wire);
    }

    private static boolean validPayload(String payload) {
        if (payload == null || payload.length() < 3 || payload.charAt(0) != '|'
                || payload.charAt(1) == '|' || !payload.endsWith("|")
                || payload.contains(START) || payload.contains(END)) {
            return false;
        }
        for (int i = 0; i < payload.length(); i++) {
            char c = payload.charAt(i);
            if (c < ' ' || c > '~') {
                return false;
            }
        }
        return true;
    }

    public byte[] bytes() {
        return wire.getBytes(ASCII);
    }
}
