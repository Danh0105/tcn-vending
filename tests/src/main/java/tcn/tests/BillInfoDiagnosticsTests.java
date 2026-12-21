package tcn.tests;

import java.nio.charset.Charset;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import vn.tcn.diagnostic.core.ActiveCashDiscovery;
import vn.tcn.diagnostic.core.CashRunRequest;
import vn.tcn.diagnostic.core.DiagnosticController;
import vn.tcn.diagnostic.core.HardwareQuerySession;
import vn.tcn.diagnostic.transport.HardwareQuery;

/** In-memory Android diagnostic session. No Android service or serial port is opened. */
public final class BillInfoDiagnosticsTests {
    // Synthetic production field and counts, matching the observed length and both additive sums.
    private static final String PAYLOAD = "|22|1|0|1000|0|TEST999999920000000000000000000|"
            + "1000*0|2000*0|5000*0|10000*0|20000*0|50000*0|100000*0|200000*0";
    private static final String VALUES = "denominations=1000,2000,5000,10000,20000,50000,100000,200000";
    private static final class Link implements HardwareQuerySession.Link, DiagnosticController.Clock,
            HardwareQuerySession.RxObserver {
        final byte[] bytes;
        final int limit;
        int start, writes, observed;
        boolean closed;
        long time;
        Link(String input, int limit) {
            bytes = input.getBytes(Charset.forName("US-ASCII"));
            this.limit = limit;
        }
        @Override public long elapsed() { return time; }
        @Override public long wall() { return time; }
        @Override public String counters() { return "fixture"; }
        @Override public void write(HardwareQuery query) { require(++writes == 1); }
        @Override public void receive(Response response) { observed++; }
        @Override public void close() { closed = true; }
        @Override public int read(byte[] dst, int timeoutMs) {
            int size = Math.min(Math.min(dst.length, limit), bytes.length - start);
            System.arraycopy(bytes, start, dst, 0, size);
            start += size;
            time += size == 0 ? timeoutMs : 1;
            return size;
        }
    }

    private static void require(boolean ok) { if (!ok) throw new AssertionError(); }
    private static String joined(String payload) { return "$$$" + payload + Frame.checksum(payload) + "%%%"; }
    private static String capture(String wire, int chunk, boolean payment, boolean cashTrace, int accepted) {
        Link link = new Link(wire, chunk);
        HardwareQuerySession session = new HardwareQuerySession(link, link, cashTrace);
        CashRunRequest request = CashRunRequest.parse("0123456789abcdef0123456789abcdef 3 45 "
                + (payment ? "ACTIVE_PAYMENT" : "ACTIVE_BALANCE"));
        HardwareQuerySession.Capture result = ActiveCashDiscovery.query(request, session, "PASSIVE_SILENT", 7, link);
        require(link.closed && link.writes == 1 && link.observed == accepted && session.validFrames() == accepted);
        String outcome = ActiveCashDiscovery.result(session, result, false, false);
        require((session.rejectedFrames() > 0 ? "INVALID_CHECKSUM" : "RESPONSE_RECEIVED").equals(outcome));
        require(!result.trace.contains("TEST99999") && !result.trace.contains("SECRET")
                && !result.trace.contains("7654321"));
        return result.trace;
    }

    public static void main(String[] args) {
        String wire = joined(PAYLOAD);
        require(wire.length() == 119 && wire.endsWith("200000*06466%%%"));
        String hint = "RX22 DIAGNOSTIC_ONLY missing_separator checksum=6466 " + VALUES;
        for (int chunk : new int[]{1, 3, 17, 118, 1024}) {
            String trace = capture(wire, chunk, true, true, 0);
            require(trace.contains(hint) && trace.contains("expectedChecksum=6086 actualChecksum=-"));
        }
        String coin = Frame.build("|23|0|1|0|SECRET|1=0|2=0|").wire;
        require(capture(wire + coin, 1024, true, true, 1).contains(hint));
        String valid = capture(Frame.build(PAYLOAD + "|").wire, 3, true, true, 1);
        require(valid.contains(VALUES) && !valid.contains("DIAGNOSTIC_ONLY"));
        require(capture(joined(PAYLOAD.replace("20000*0", "20000*7654321")), 7, true, true, 0).contains(VALUES));
        for (String bad : new String[]{wire.replace("6466%%%", "6467%%%"), wire.replace("20000*", "30000*"),
                joined(PAYLOAD.replace("20000*", "SECRET*")), joined(PAYLOAD.replace("|22|", "|23|")),
                joined(PAYLOAD.replace("|22|", "|2|")), joined(PAYLOAD.replace("200000*0", "200000*")),
                joined(PAYLOAD.replace("*", "="))}) {
            require(!capture(bad, 5, true, true, 0).contains("denominations="));
        }
        require(!capture(wire, 8, false, true, 0).contains("denominations="));
        require(!capture(wire, 8, true, false, 0).contains("denominations="));
        System.out.println("PASS: RX22 diagnostic hints, framing, redaction and credit isolation");
    }
}
