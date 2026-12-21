package vn.tcn.diagnostic;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Queue;
import tcn.protocol.Frame;
import tcn.protocol.VendSession;
import tcn.protocol.Commands;
import vn.tcn.diagnostic.core.DiagnosticController;
import vn.tcn.diagnostic.core.ActiveCashDiscovery;
import vn.tcn.diagnostic.core.CashRunRequest;
import tcn.protocol.Response;
import vn.tcn.diagnostic.core.HardwareQuerySession;
import vn.tcn.diagnostic.transport.ConnectionState;
import vn.tcn.diagnostic.transport.HardwareQuery;
import vn.tcn.diagnostic.transport.NativeSerialTransport;
import vn.tcn.diagnostic.transport.SerialOwnershipGuard;
import vn.tcn.diagnostic.transport.TransportFactory;

/** Debug instrumentation helpers. The transport is exercised only with local sockets or fixtures. */
final class HardwareRuntimeTests {
    private static final Charset ASCII = Charset.forName("US-ASCII");

    static int run(Context context) throws IOException {
        int groups = 0;
        NativeSerialTransport.verifyLibrary();
        groups++;
        NativeSerialTransport nativeTransport = new NativeSerialTransport();
        require(nativeTransport.getConnectionState() == ConnectionState.HARDWARE_LOCKED
                && TransportFactory.simulationMode && !TransportFactory.enableHardwareQueries
                && !TransportFactory.enableHardwareCommands && !TransportFactory.enableMotorTest
                && !TransportFactory.allowRemoteVend, "Fresh process did not start locked");
        groups++;
        try {
            nativeTransport.openSerial(false);
            throw new AssertionError("Unapproved UART open");
        } catch (IOException denied) {
            require(denied.getMessage().contains("xác nhận"), "Unexpected rejection");
        }
        try {
            new SerialOwnershipGuard().requireMaintenance(true);
            throw new AssertionError("Ownership grant exists during MOCK tests");
        } catch (IOException denied) {
            require(denied.getMessage().contains("lease kiểm tra"), "Unexpected ownership error");
        }
        groups++;

        File path = File.createTempFile("serial-permission-", ".test", context.getCacheDir());
        try {
            require(path.setReadable(false, false), "Could not remove read permission on test fixture");
            int bits = NativeSerialTransport.verifyNativeIoOnLocalSockets(path.getAbsolutePath());
            require((bits & 64) != 0, "Native motor encoding or locked motor guard failed");
            require((bits & 1) != 0, "Native EACCES on app-private file fixture");
            require((bits & 2) != 0, "Native ENOENT path fixture");
            require((bits & 4) != 0, "Native read timeout");
            require((bits & 8) != 0, "Native partial write/read, EAGAIN and EINTR");
            require((bits & 16) != 0, "Native cancellation");
            require((bits & 32) != 0, "Native disconnect");
            groups += 6;
        } finally {
            path.delete();
        }
        nativeTransport.closeSerial();
        nativeTransport.closeSerial();
        require(nativeTransport.getConnectionState() == ConnectionState.HARDWARE_LOCKED,
                "Closing an unopened session changed its lock");
        groups++;

        require(HardwareQuery.values().length == 11 && "$$$|C|315%%%".equals(HardwareQuery.SLOTS.frame().wire)
                && "$$$|D|316%%%".equals(HardwareQuery.TEMPERATURE.frame().wire), "Query allowlist changed");
        for (HardwareQuery query : HardwareQuery.values()) {
            int id = query.ordinal();
            int phase = id <= 1 ? 2 : (id <= 3 ? 4 : 5);
            require(query.frame().wire.equals(NativeSerialTransport.verifyQueryFrame(id, phase)), "Native checksum " + query);
            if (id >= 2) require(NativeSerialTransport.verifyQueryFrame(id, 2) == null, "Classic lease allowed Cash query");
            if (id >= 4) require(NativeSerialTransport.verifyQueryFrame(id, 4) == null, "O query without permission");
        }
        require(NativeSerialTransport.verifyQueryFrame(-1, 5) == null && NativeSerialTransport.verifyQueryFrame(11, 5) == null
                && NativeSerialTransport.verifyQueryFrame(0, 5) == null, "Native allowlist accepted unknown or classic C");
        for (Frame blocked : new Frame[]{Commands.remoteVend("1", 11),
                Commands.select(11, Commands.SelectionFormat.SLOT_PREFIX), Frame.build("|P|96|11|"),
                Commands.networkStatus(true), Frame.build("|Z|")}) {
            try {
                nativeTransport.write(blocked.bytes());
                throw new AssertionError("Raw command accepted");
            } catch (IllegalStateException denied) {
                require(denied.getMessage().contains("lệnh thô"), "Wrong raw command failure");
            }
        }
        groups++;

        Fixture fixture = new Fixture();
        HardwareQuerySession session = new HardwareQuerySession(fixture, fixture);
        fixture.queue(Frame.build("|35|95|MOCK-SECRET|").wire);
        fixture.queue(Frame.build("|31|MOCK-TIME|16055.2.3|MOCK-ID|").wire);
        fixture.queue(Frame.build("|18|6.5|").wire);
        HardwareQuerySession.Capture result = session.query(HardwareQuery.TEMPERATURE);
        require("RESPONSE_RECEIVED".equals(result.result) && "[6.5]".equals(result.temperature)
                && result.firmware.contains("16055.2.3") && result.trace.contains("Counters before")
                && result.trace.contains("Counters after") && result.trace.contains("HEX")
                && result.trace.contains("payload withheld") && !result.trace.contains("MOCK-SECRET")
                && result.trace.contains(" +") && fixture.sent == 1, "Mock query capture or filtering failed");
        require(session.query(HardwareQuery.SLOTS).result.startsWith("Truy vấn bị chặn") && fixture.sent == 1,
                "Query spacing did not block");
        fixture.elapsed += 2000;
        fixture.queue(Frame.build("|25|2|11|12.50|8|4|0|1|4|50.00|MOCK-11|").wire);
        result = session.query(HardwareQuery.SLOTS);
        require("RESPONSE_RECEIVED".equals(result.result) && result.slots.contains("Slot 11")
                && fixture.sent == 2 && session.query(HardwareQuery.SLOTS).result.startsWith("Truy vấn bị chặn"),
                "Mock slots, quiet completion or query budget failed");
        groups++;

        Fixture timeout = new Fixture();
        timeout.queue("$$$|18|6.5|000%%%");
        HardwareQuerySession failed = new HardwareQuerySession(timeout, timeout);
        result = failed.query(HardwareQuery.TEMPERATURE);
        require("TIMEOUT".equals(result.result) && result.trace.contains("Rejected frames 1")
                && timeout.closed && failed.query(HardwareQuery.SLOTS).result.startsWith("Truy vấn bị chặn"),
                "Invalid-checksum timeout did not close session");
        groups++;
        verifyBoardEvents();
        groups++;
        verifyQueryConfiguration();
        groups++;
        verifyUnsolicitedAndUnknown();
        groups++;
        verifyCashQuery();
        groups++;
        verifyNestedHeaderMidQuery();
        groups++;
        verifyFrameTooLongAndMissingTerminator();
        groups++;
        verifyBaselineToQueryPartialFrameContinuity();
        groups++;
        verifyIndependentModes();
        groups++;
        verifyActiveBaselines();
        groups++;
        verifyActiveQueries();
        groups++;
        verifyCashRedaction();
        groups++;
        return groups;
    }

    private static void verifyIndependentModes() throws IOException {
        String request = "0123456789abcdef0123456789abcdef 15 60";
        require(CashRunRequest.parse(request).mode == CashRunRequest.Mode.FULL
                && CashRunRequest.parse(request + " FULL").independentQuery() == null, "Legacy/full request");
        require(CashRunRequest.parse(request + " UNKNOWN") == null, "Invalid mode accepted");
        require(!CashRunRequest.parse(request).ready(0, false, false)
                && !CashRunRequest.parse(request).ready(3, false, true)
                && CashRunRequest.parse(request).ready(3, false, false), "Lease or nonce eligibility");
        require(CashRunRequest.isIdleMachineState(Response.decode(Frame.build("|38|1|0|0|0|"))), "Idle RX38");
        require(!CashRunRequest.isIdleMachineState(Response.decode(Frame.build("|38|1|0|0|"))), "Truncated RX38");
        Fixture badBaseline = new Fixture();
        badBaseline.queue("$$$|38|1|0|0|0|1045%%%");
        HardwareQuerySession baselineSession = new HardwareQuerySession(badBaseline, badBaseline, true);
        baselineSession.pollBoardEvents();
        baselineSession.pollBoardEvents();
        require(baselineSession.validFrames() == 0 && baselineSession.rejectedFrames() == 1 && badBaseline.sent == 0,
                "Bad checksum RX38 accepted for baseline");
        require(!CashRunRequest.independentBaseline(false, false, 0, 0, 4)
                && !CashRunRequest.independentBaseline(true, false, 1, 0, 4)
                && !CashRunRequest.independentBaseline(true, true, 0, 4, 4)
                && CashRunRequest.independentBaseline(true, false, 0, 0, 4), "Baseline gate");
        for (String mode : new String[]{"PAYMENT", "BALANCE"}) {
            CashRunRequest parsed = CashRunRequest.parse(request + " " + mode);
            HardwareQuery expected = "PAYMENT".equals(mode) ? HardwareQuery.PAYMENT_INFO : HardwareQuery.BALANCE;
            Fixture fixture = new Fixture();
            HardwareQuerySession session = new HardwareQuerySession(fixture, fixture, true);
            require("TIMEOUT".equals(session.query(parsed.independentQuery(), 1000, null).result)
                    && fixture.sent == 1 && fixture.lastQuery == expected, "Independent query selection");
            session.close();
            require(fixture.closed, "Independent timeout did not close with session");
        }
        Fixture replacement = new Fixture();
        replacement.queue(Frame.build("|5|0|").wire);
        require("RESPONSE_RECEIVED".equals(new HardwareQuerySession(replacement, replacement, true)
                .query(HardwareQuery.BALANCE, 1000, null).result), "Fresh fixture session after timeout");
    }

    private static void verifyCashRedaction() {
        Fixture fixture = new Fixture();
        fixture.queue("$$$|35|95|CASH-SECRET|99999999999999%%%");
        fixture.queue("junk CASH-SECRET" + Frame.build("|22|PRIVATE|2|10|0|CASH-SECRET|1=1|2=2|3=3|4=4|5=5|6=6|").wire);
        String trace = new HardwareQuerySession(fixture, fixture, true)
                .query(HardwareQuery.PAYMENT_INFO, 3000, null).trace;
        require(trace.contains("RX rejected") && trace.contains("HEX redacted") && trace.contains("decimal=2")
                && !trace.contains("CASH-SECRET") && !trace.contains("PRIVATE") && !trace.contains("99999999999999"),
                "Sensitive rejected, mixed or production fields leaked");
        Fixture badTemperature = new Fixture();
        badTemperature.queue("$$$|18|1|-9|1|-9|2|-9|2667%%%");
        HardwareQuerySession.Capture result = new HardwareQuerySession(badTemperature, badTemperature, true)
                .query(HardwareQuery.TEMPERATURE, 1000, null);
        require("TIMEOUT".equals(result.result) && result.trace.contains("expectedChecksum=1551 actualChecksum=2667")
                && !result.trace.contains("|18|1|-9"), "Historical invalid RX18 must remain rejected and redacted");
    }

    private static void verifyActiveBaselines() throws IOException {
        CashRunRequest active = CashRunRequest.parse("0123456789abcdef0123456789abcdef 1 60 ACTIVE_PAYMENT");
        require(!active.ready(0, false, false) && !active.ready(3, false, false)
                && active.ready(6, false, false) && !active.ready(6, true, false)
                && !active.ready(6, false, true), "Active approval, exclusive session or consumed nonce");
        String[] wires = {"", Frame.build("|38|1|0|0|0|").wire, "$$$|38|1|0|0|0|1045%%%", "noise",
                Frame.build("|2|10|10|").wire};
        String[] outcomes = {"PASSIVE_SILENT", "PASSIVE_IDLE", "INVALID_CHECKSUM", "INVALID_BASELINE", "REVIEW_REQUIRED"};
        for (int i = 0; i < wires.length; i++) {
            Fixture fixture = new Fixture();
            if (!wires[i].isEmpty()) fixture.queue(wires[i]);
            HardwareQuerySession session = new HardwareQuerySession(fixture, fixture, true);
            session.pollBoardEvents();
            session.pollBoardEvents();
            String baseline = active.activeBaseline(session, i == 4, false, 7);
            require(outcomes[i].equals(baseline), "Active baseline misclassified " + baseline);
            require(i < 2 || ActiveCashDiscovery.query(active, session, baseline, 7, null) == null
                    && fixture.sent == 0 && fixture.closed, "Invalid baseline sent a query or left UART open");
            session.close();
        }
        Fixture expired = new Fixture();
        HardwareQuerySession session = new HardwareQuerySession(expired, expired, true);
        require(ActiveCashDiscovery.query(active, session, "PASSIVE_SILENT", 0, null) == null
                && expired.closed && expired.sent == 0, "Expired lease did not block active query");
        for (int id = 0; id <= 10; id++) {
            require((NativeSerialTransport.verifyQueryFrame(id, 7) != null) == (id == 2 || id == 3)
                    && NativeSerialTransport.verifyQueryFrame(id, 6) == null, "Active native allowlist id=" + id);
        }
    }

    private static void verifyActiveQueries() {
        for (String mode : new String[]{"ACTIVE_PAYMENT", "ACTIVE_BALANCE"}) {
            CashRunRequest active = CashRunRequest.parse("0123456789abcdef0123456789abcdef 1 60 " + mode);
            HardwareQuery expected = mode.equals("ACTIVE_PAYMENT") ? HardwareQuery.PAYMENT_INFO : HardwareQuery.BALANCE;
            String wire = expected == HardwareQuery.PAYMENT_INFO
                    ? Frame.build("|22|NA|2|10|0|2024-01-01|1=1|2=2|3=3|4=4|5=5|6=6|").wire
                    : Frame.build("|5|0010.00|").wire;
            for (String input : new String[]{"", wire, wire.replaceFirst("[0-9]+%%%$", "0%%%")}) {
                Fixture fixture = new Fixture();
                if (!input.isEmpty()) fixture.queue(input);
                HardwareQuerySession session = new HardwareQuerySession(fixture, fixture, true);
                HardwareQuerySession.Capture capture = ActiveCashDiscovery.query(active, session, "PASSIVE_SILENT", 7, null);
                String outcome = ActiveCashDiscovery.result(session, capture, false, false);
                require((input.isEmpty() ? "QUERY_TIMEOUT" : input.equals(wire) ? "RESPONSE_RECEIVED"
                        : "INVALID_CHECKSUM").equals(outcome), "Active query " + mode + ": " + outcome);
                ActiveCashDiscovery.query(active, session, "PASSIVE_SILENT", 7, null);
                require(fixture.closed && fixture.sent == 1 && fixture.lastQuery == expected, "Active retry or wrong query");
            }
        }
    }

    /** A header appearing before the previous candidate terminates must be rejected and recorded, not lose the frame after it. */
    private static void verifyNestedHeaderMidQuery() throws IOException {
        Fixture fixture = new Fixture();
        HardwareQuerySession session = new HardwareQuerySession(fixture, fixture);
        fixture.queue("$$$garbage" + Frame.build("|18|6.5|").wire);
        HardwareQuerySession.Capture capture = session.query(HardwareQuery.TEMPERATURE);
        require("RESPONSE_RECEIVED".equals(capture.result) && "[6.5]".equals(capture.temperature)
                && capture.trace.contains("RX rejected HEADER_RESYNC") && fixture.sent == 1,
                "A nested header mid-query must be rejected and recorded without losing the frame that follows");
    }

    /** An oversized candidate, and a frame that never terminates, must time the session out, not crash or falsely resolve it. */
    private static void verifyFrameTooLongAndMissingTerminator() throws IOException {
        StringBuilder overlong = new StringBuilder("$$$");
        for (int i = 0; i < 9000; i++) overlong.append('X');
        String overlongWire = overlong.toString();
        Fixture tooLong = new Fixture();
        HardwareQuerySession overlongSession = new HardwareQuerySession(tooLong, tooLong);
        for (int offset = 0; offset < overlongWire.length(); offset += 1000) {
            tooLong.queue(overlongWire.substring(offset, Math.min(overlongWire.length(), offset + 1000)));
        }
        HardwareQuerySession.Capture capture = overlongSession.query(HardwareQuery.TEMPERATURE, 5000, null);
        require("TIMEOUT".equals(capture.result) && capture.trace.contains("RX rejected FRAME_TOO_LONG")
                && tooLong.closed, "An oversized candidate mid-query must be rejected, not crash the session");

        Fixture noTerminator = new Fixture();
        HardwareQuerySession noTerminatorSession = new HardwareQuerySession(noTerminator, noTerminator);
        noTerminator.queue("$$$|18|6.5|NOTERM");
        HardwareQuerySession.Capture incomplete = noTerminatorSession.query(HardwareQuery.TEMPERATURE, 2000, null);
        require("TIMEOUT".equals(incomplete.result) && incomplete.trace.contains("Rejected frames 0")
                && noTerminator.closed, "A frame missing its %%% terminator must time out, not resolve or crash");
    }

    /** A frame split across the baseline/query boundary must still complete once the rest arrives inside the active query. */
    private static void verifyBaselineToQueryPartialFrameContinuity() throws IOException {
        Fixture fixture = new Fixture();
        HardwareQuerySession session = new HardwareQuerySession(fixture, fixture);
        String wire = Frame.build("|38|1|0|0|0|").wire;
        int split = wire.length() - 2;
        fixture.queue(wire.substring(0, split));
        session.pollBoardEvents();
        String secondPoll = session.pollBoardEvents();
        require(!secondPoll.contains("subtype 1") && fixture.sent == 0,
                "Idle polling must not report a frame that has not finished arriving");
        fixture.queue(wire.substring(split));
        HardwareQuerySession.Capture capture = session.query(HardwareQuery.TEMPERATURE, 2000, null);
        require(capture.trace.contains("RX board event 38 checksum OK subtype 1")
                && session.rejectedFrames() == 0 && fixture.sent == 1,
                "A frame split across the baseline/query boundary must still complete inside the active query");
    }

    private static void verifyCashQuery() {
        Fixture fixture = new Fixture();
        HardwareQuerySession session = new HardwareQuerySession(fixture, fixture);
        fixture.queue(Frame.build("|22|reserved|2|10|0|factory|1=1|2=2|3=3|4=4|5=5|6=6|").wire
                + Frame.build("|23|0|1|0|coin|1=1|2=2|").wire);
        HardwareQuerySession.Capture capture = session.query(HardwareQuery.PAYMENT_INFO, 4000, null);
        require("RESPONSE_RECEIVED".equals(capture.result) && capture.trace.contains("BILL_INFO")
                && capture.trace.contains("COIN_INFO") && capture.trace.contains("factory"), "B lost fragmented or joined frames");
        fixture.elapsed += 2000;
        fixture.queue(Frame.build("|38|1|900|0|0|").wire);
        fixture.queue(Frame.build("|5|0|").wire);
        require("RESPONSE_RECEIVED".equals(session.query(HardwareQuery.BALANCE, 3000, null).result),
                "G did not wait for RX5");
        fixture.elapsed += 2000;
        fixture.queue(Frame.build("|35|95|MOCK-SECRET|").wire);
        fixture.queue(Frame.build("|35|3|1|").wire);
        capture = session.query(HardwareQuery.BILL_ESCROW, 3000, null);
        require("RESPONSE_RECEIVED".equals(capture.result) && !capture.trace.contains("MOCK-SECRET")
                && capture.trace.contains("CONFIG_INFO"), "Wrong or sensitive parameter matched O3");
        Fixture idle = new Fixture();
        HardwareQuerySession only = new HardwareQuerySession(idle, idle);
        require("TIMEOUT".equals(only.query(HardwareQuery.PAYMENT_INFO, 1000, null).result) && !idle.closed,
                "B timeout should permit independent balance query");
        idle.elapsed += 2000;
        require("TIMEOUT".equals(only.query(HardwareQuery.BALANCE, 1000, null).result) && idle.closed,
                "G timeout should stop the session");
    }

    private static void verifyQueryConfiguration() {
        int[] measured = {38400, 8, 0, 1, 0, 0, 0, 0, 1, 0, 0};
        require(HardwareBench.matchesQueryConfiguration(measured), "Verified 38400/8N1 settings rejected");
        for (int field : new int[]{0, 1, 2, 3, 4, 5, 6, 7, 10}) {
            int[] changed = measured.clone();
            changed[field]++;
            require(!HardwareBench.matchesQueryConfiguration(changed), "Mismatched UART setting accepted " + field);
        }
    }

    static void verifyBoardEvents() throws IOException {
        Fixture fixture = new Fixture();
        HardwareQuerySession session = new HardwareQuerySession(fixture, fixture);
        fixture.queue("$$$|38|18|0|0|0|1100%%%");
        String firstChunk = session.pollBoardEvents();
        require(firstChunk.contains("RX chunk bytes=2") && !firstChunk.contains("subtype 18")
                && session.pollBoardEvents().contains("38 checksum OK subtype 18")
                && fixture.sent == 0, "Idle event dispatch must preserve fragmentation without sending");
        fixture.queue("$$$|38|1|0|0|0|1044%%%$$$|38|14|0|0|0|1096%%%"
                + "$$$|38|17|0|0|0|1099%%%$$$|20|16|0|745%%%");
        HardwareQuerySession.Capture capture = session.query(HardwareQuery.TEMPERATURE);
        require("TIMEOUT".equals(capture.result) && capture.temperature.isEmpty() && fixture.closed
                && capture.trace.contains("subtype 1 ") && capture.trace.contains("subtype 14 ")
                && capture.trace.contains("subtype 17 ") && capture.trace.contains("RX board event 20")
                && !capture.trace.contains("745%%%"), "Board events must not resolve D or disclose payloads");
    }

    /**
     * TCN161114 was observed sending response 25 (slot info) on its own ~35 s cycle with no C
     * query pending. Idle polling must not drop that, or any genuinely unknown code, silently.
     */
    static void verifyUnsolicitedAndUnknown() throws IOException {
        Fixture fixture = new Fixture();
        HardwareQuerySession session = new HardwareQuerySession(fixture, fixture);
        fixture.queue(Frame.build("|25|2|11|12.50|8|4|0|1|4|50.00|MOCK-11|").wire);
        session.pollBoardEvents();
        String trace = session.pollBoardEvents();
        require(trace.contains("RX unsolicited 25 kind SLOT_INFO checksum OK")
                && trace.contains("MOCK-11") && fixture.sent == 0,
                "Unsolicited response 25 with no pending query must be traced, not dropped");

        fixture.queue(Frame.build("|99|MOCK-UNKNOWN|").wire);
        session.pollBoardEvents();
        String unknownTrace = session.pollBoardEvents();
        require(unknownTrace.contains("RX unsolicited 99 kind UNKNOWN checksum OK")
                && !unknownTrace.contains("MOCK-UNKNOWN"),
                "An unrecognized code must be traced as UNKNOWN with its payload withheld");

        Fixture duringQuery = new Fixture();
        HardwareQuerySession querySession = new HardwareQuerySession(duringQuery, duringQuery);
        duringQuery.queue(Frame.build("|99|MOCK-UNKNOWN|").wire);
        duringQuery.queue("$$$|18|6.5|000%%%");
        HardwareQuerySession.Capture capture = querySession.query(HardwareQuery.TEMPERATURE);
        require("TIMEOUT".equals(capture.result) && capture.trace.contains("RX 99 checksum OK")
                && capture.trace.contains("payload withheld") && capture.trace.contains("kind UNKNOWN")
                && !capture.trace.contains("MOCK-UNKNOWN"),
                "A code outside the response table arriving mid-query must be labeled UNKNOWN, not disclosed");
    }

    private static void require(boolean value, String detail) {
        if (!value) throw new AssertionError(detail);
    }

    private static final class Fixture implements HardwareQuerySession.Link, DiagnosticController.Clock {
        private final Queue<byte[]> queue = new ArrayDeque<byte[]>();
        long elapsed;
        int sent;
        HardwareQuery lastQuery;
        boolean closed;

        void queue(String wire) {
            byte[] bytes = wire.getBytes(ASCII);
            queue.add(Arrays.copyOfRange(bytes, 0, 2));
            queue.add(Arrays.copyOfRange(bytes, 2, bytes.length));
        }

        @Override public void write(HardwareQuery query) { sent++; lastQuery = query; }
        @Override public int read(byte[] buffer, int wait) {
            elapsed += wait;
            byte[] data = queue.poll();
            if (data == null) return 0;
            System.arraycopy(data, 0, buffer, 0, data.length);
            return data.length;
        }
        @Override public String counters() { return "MOCK tx:" + sent + " rx:0"; }
        @Override public void close() { closed = true; }
        @Override public long elapsed() { return elapsed; }
        @Override public long wall() { return 1767225600000L + elapsed; }
    }
}
