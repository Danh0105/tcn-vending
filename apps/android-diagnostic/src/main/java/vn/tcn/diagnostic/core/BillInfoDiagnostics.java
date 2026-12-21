package vn.tcn.diagnostic.core;

import java.util.Arrays;
import java.util.List;
import tcn.protocol.Frame;
import tcn.protocol.RejectedFrameEvent;

/** Trace only. No reconstructed frame, balance, scaling factor or payment event leaves this class. */
final class BillInfoDiagnostics {
    private BillInfoDiagnostics() {}

    /** TCN161114 may put the checksum immediately after the final denomination's count. */
    static String missingSeparator(RejectedFrameEvent event) {
        String wire = event.rawCandidate;
        if (event.reason != RejectedFrameEvent.Reason.INVALID_CHECKSUM || wire.length() > 512
                || !wire.startsWith("$$$|22|") || !wire.endsWith("%%%")) return null;
        String body = wire.substring(3, wire.length() - 3);
        // At most 512 printable ASCII bytes, hence at most five decimal checksum digits.
        String result = null;
        for (int digits = 1; digits <= 5; digits++) {
            int split = body.length() - digits;
            if (split <= 0 || body.charAt(split - 1) == '|') break;
            String payload = body.substring(0, split);
            String checksum = body.substring(split);
            if (!Frame.checksum(payload).equals(checksum)) continue;
            String[] fields = payload.substring(1).split("\\|", -1);
            if (fields.length < 12 || fields.length > 22 || !fields[1].matches("[0-9]{1,3}")
                    || !fields[2].matches("[0-9]{1,2}") || !fields[3].matches("[1-9][0-9]{0,7}")
                    || !fields[4].matches("[0-9]{1,15}(\\.[0-9]{1,2})?") || fields[5].length() > 64) continue;
            String values = denominations(Arrays.asList(fields).subList(6, fields.length), true);
            if (values == null) continue;
            if (result != null) return null;
            result = "RX22 DIAGNOSTIC_ONLY missing_separator checksum=" + checksum
                    + " denominations=" + values + " · Chưa xác nhận các mệnh giá được phép nhận.";
        }
        return result;
    }

    /** Print only the face values. Never copy counters or arbitrary fields into the trace. */
    static String denominations(List<String> pairs, boolean requireStar) {
        if (pairs.size() < 6 || pairs.size() > 16) return null;
        StringBuilder values = new StringBuilder();
        for (String pair : pairs) {
            if (!pair.matches("[1-9][0-9]{0,7}[*=][0-9]{1,8}")) return null;
            int separator = pair.indexOf('*');
            if (separator < 0) {
                if (requireStar) return null;
                separator = pair.indexOf('=');
            }
            if (values.length() > 0) values.append(',');
            values.append(pair.substring(0, separator));
        }
        return values.toString();
    }
}
