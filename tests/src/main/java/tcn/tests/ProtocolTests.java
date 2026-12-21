package tcn.tests;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import tcn.protocol.BoardEventDispatcher;
import tcn.mock.MockSerialTransport;
import tcn.protocol.Commands;
import tcn.protocol.Frame;
import tcn.protocol.MotorTestSession;
import tcn.protocol.MotorTestSession.MotorState;
import tcn.protocol.RejectedFrameEvent;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;
import tcn.protocol.VendSession;
import tcn.protocol.TcnMotorCommand;

public final class ProtocolTests {
    private static final Charset ASCII = Charset.forName("US-ASCII");

    public static void main(String[] args) {
        checksumAndCommands();
        versionAndPrice();
        fragmentedFrames();
        concatenatedFrames();
        invalidFrameRecovery();
        responseDecoding();
        observedBoardEvents();
        selectionAndResults();
        timeoutAndDuplicatePrevention();
        ambiguityAndStaleReplies();
        mockScenarios();
        motorTest();
        rejectedFrameDiagnostics();
        System.out.println("PASS: 13 protocol test groups");
    }

    private static void rejectedFrameDiagnostics() {
        StreamingParser parser = new StreamingParser();
        equal(true, parser.feed(ascii("$$$|B|")).isEmpty());
        equal(true, parser.hasPartialFrame());
        equal(1, parser.feed(ascii("314%%%")).size());
        equal(false, parser.hasPartialFrame());

        parser.feed(ascii("$$$broken$$$|C|315%%%"));
        RejectedFrameEvent resync = last(parser);
        equal(RejectedFrameEvent.Reason.HEADER_RESYNC, resync.reason);
        equal("$$$broken$$", resync.rawCandidate);
        equalNull(resync.expectedChecksum);
        equalNull(resync.actualChecksum);
        equalNull(resync.exceptionMessage);

        StreamingParser capped32 = new StreamingParser(32);
        capped32.feed(ascii("$$$1234567890123456789012345678901234567890$$$|G|319%%%"));
        RejectedFrameEvent tooLong = last(capped32);
        equal(RejectedFrameEvent.Reason.FRAME_TOO_LONG, tooLong.reason);
        equal(true, tooLong.frameLength > 32);
        equalNull(tooLong.expectedChecksum);
        equalNull(tooLong.actualChecksum);

        StreamingParser checksum = new StreamingParser();
        checksum.feed(ascii("$$$|B|315%%%"));
        RejectedFrameEvent badChecksum = last(checksum);
        equal(RejectedFrameEvent.Reason.INVALID_CHECKSUM, badChecksum.reason);
        equal("314", badChecksum.expectedChecksum);
        equal("315", badChecksum.actualChecksum);
        equal(true, badChecksum.exceptionMessage.contains("checksum"));

        StreamingParser noPipe = new StreamingParser();
        noPipe.feed(ascii("$$$ABC%%%"));
        RejectedFrameEvent missingPayload = last(noPipe);
        equal(RejectedFrameEvent.Reason.MALFORMED_FRAME, missingPayload.reason);
        equalNull(missingPayload.expectedChecksum);
        equalNull(missingPayload.actualChecksum);

        StreamingParser emptyField = new StreamingParser();
        emptyField.feed(ascii("$$$||%%%"));
        RejectedFrameEvent malformed = last(emptyField);
        equal(RejectedFrameEvent.Reason.MALFORMED_FRAME, malformed.reason);
        equal("248", malformed.expectedChecksum);
        equal("", malformed.actualChecksum);

        StreamingParser invalidAscii = new StreamingParser();
        invalidAscii.feed(new byte[]{36, 36, 36, 124, (byte) 0xff, 124, 49, 37, 37, 37});
        RejectedFrameEvent nonAscii = last(invalidAscii);
        equal(RejectedFrameEvent.Reason.INVALID_ASCII, nonAscii.reason);
        equal("503", nonAscii.expectedChecksum);
        equal("1", nonAscii.actualChecksum);

        StreamingParser capped = new StreamingParser(32, 3);
        capped.feed(ascii("$$$a$$$b$$$c$$$d$$$e$$$f"));
        equal(5L, capped.rejectedFrames());
        List<RejectedFrameEvent> kept = capped.rejectedFrameEvents();
        equal(3, kept.size());
        equal("$$$c$$", kept.get(0).rawCandidate);
        equal("$$$d$$", kept.get(1).rawCandidate);
        equal("$$$e$$", kept.get(2).rawCandidate);
        for (RejectedFrameEvent event : kept) {
            equal(RejectedFrameEvent.Reason.HEADER_RESYNC, event.reason);
        }
    }

    private static RejectedFrameEvent last(StreamingParser parser) {
        List<RejectedFrameEvent> events = parser.rejectedFrameEvents();
        return events.get(events.size() - 1);
    }

    private static void motorTest() {
        equal(true, TcnMotorCommand.supportsTest("17111.8"));
        equal(true, TcnMotorCommand.supportsTest("16055.2.3"));
        equal(false, TcnMotorCommand.supportsTest("16055.2.2"));
        equal(false, TcnMotorCommand.supportsTest("UNKNOWN"));
        equal("$$$|P|96|11|785%%%", TcnMotorCommand.test(11).wire);
        MotorTestSession session = new MotorTestSession();
        session.prepare(11,"17111.8",0);
        equal(MotorState.SELECTED, session.state());
        session.begin(0);
        session.sent();
        for (String payload : new String[]{"|20|16|0|", "|38|1|0|0|0|", "|25|2|11|", "|10|12.50|11|1|", "|36|95|"}) {
            session.receive(Response.decode(Frame.build(payload)), 100);
        }
        equal(false, session.acknowledged());
        session.receive(Response.decode(Frame.build("|36|96|")), 150);
        equal(true, session.acknowledged());
        equal(MotorState.WAITING_RESULT, session.state());
        session.observe(true, 200);
        equal(MotorState.SUCCESS, session.state());
        boolean blocked = false;
        try { session.prepare(12,"17111.8",0); } catch (IllegalStateException expected) { blocked = true; }
        equal(true, blocked);

        MotorTestSession expired = new MotorTestSession();
        expired.prepare(11,"17111.8",0);
        expired.begin(0);
        expired.sent();
        expired.receive(Response.decode(Frame.build("|36|96|")), 15000);
        expired.observe(true, 15001);
        equal(MotorState.TIMEOUT, expired.state());
        MotorTestSession observationFirst = new MotorTestSession();
        observationFirst.prepare(11,"17111.8",0);
        observationFirst.begin(0);
        observationFirst.sent();
        observationFirst.observe(false, 100);
        equal(MotorState.WAITING_RESULT, observationFirst.state());
        observationFirst.receive(Response.decode(Frame.build("|36|96|")), 200);
        equal(MotorState.FAILED, observationFirst.state());
        MotorTestSession lost = new MotorTestSession();
        lost.prepare(11,"17111.8",0);
        lost.begin(0);
        lost.transportLost();
        equal(MotorState.UNKNOWN, lost.state());
    }

    private static void observedBoardEvents() {
        String wire = "$$$|38|1|0|0|0|1044%%%$$$|38|14|0|0|0|1096%%%"
                + "$$$|38|17|0|0|0|1099%%%$$$|38|18|0|0|0|1100%%%$$$|20|16|0|745%%%";
        StreamingParser parser = new StreamingParser();
        final List<Response> events = new ArrayList<Response>();
        BoardEventDispatcher dispatcher = new BoardEventDispatcher(new BoardEventDispatcher.Listener() {
            @Override public void onBoardEvent(Response event) { events.add(event); }
        });
        for (byte value : ascii(wire)) {
            for (Frame frame : parser.feed(new byte[]{value})) {
                equal(true, dispatcher.dispatch(Response.decode(frame)));
            }
        }
        equal(5, events.size());
        equal(0L, parser.rejectedFrames());
        VendSession idle = new VendSession(100, 100);
        int[] subtypes = {1, 14, 17, 18};
        for (int index = 0; index < subtypes.length; index++) {
            Response event = events.get(index);
            equal(Response.Kind.MACHINE_STATE, event.kind);
            equal(subtypes[index], event.machineStateSubtype());
            equal("0", event.field(4));
        }
        Response key = events.get(4);
        equal(Response.Kind.KEY, key.kind);
        equal(16, key.keyArg1());
        equal(0, key.keyArg2());
        for (Response event : events) {
            equal(-1, event.slot());
            equal(Response.VendResult.UNKNOWN, event.vendResult());
            idle.receive(event, 0);
            equal(VendSession.State.IDLE, idle.state());
            VendSession active = new VendSession(100, 100);
            active.begin("fixture", 11, "12.50", Commands.SelectionFormat.LEGACY, 0);
            active.receive(Response.decode(Frame.build("|27|11|12.50|")), 1);
            active.vendSelected(2);
            active.receive(event, 3);
            equal(event.machineStateSubtype() == 1 ? VendSession.State.UNKNOWN : VendSession.State.VENDING,
                    active.state());
        }
        equal(false, dispatcher.dispatch(Response.decode(Frame.build("|18|6.5|"))));
    }

    private static void checksumAndCommands() {
        equal("314", Frame.checksum("|B|"));
        equal("547", Frame.checksum("|L|30|"));
        equal("233", Frame.checksum("\u00e9"));
        String[] expected = {"$$$|B|314%%%", "$$$|C|315%%%", "$$$|D|316%%%",
                "$$$|E|317%%%", "$$$|F|318%%%", "$$$|G|319%%%"};
        Commands.Query[] queries = {Commands.Query.PAYMENT, Commands.Query.SLOTS, Commands.Query.TEMPERATURE,
                Commands.Query.KEYS, Commands.Query.MACHINE_INFO, Commands.Query.BALANCE};
        for (int i = 0; i < queries.length; i++) {
            equal(expected[i], Commands.query(queries[i]).wire);
        }
        equal("$$$|L|30|547%%%", Commands.networkStatus(true).wire);
        equal("$$$|L|0|496%%%", Commands.networkStatus(false).wire);
        equal("$$$|H|11|542%%%", Commands.select(11, Commands.SelectionFormat.LEGACY).wire);
        equal("$$$|H|S|11|749%%%", Commands.select(11, Commands.SelectionFormat.SLOT_PREFIX).wire);
        Frame vend = Commands.remoteVend("12.50", 11);
        equal("$$$|A|12.50|11|16||1256%%%", vend.wire);
        equal("", Frame.parse(vend.wire).fields.get(4));
    }

    private static void versionAndPrice() {
        equal(Commands.SelectionFormat.LEGACY, Commands.stockSelectionFormat("16055.2.2"));
        equal(Commands.SelectionFormat.LEGACY, Commands.stockSelectionFormat("16055.2.1"));
        equal(Commands.SelectionFormat.SLOT_PREFIX, Commands.stockSelectionFormat("16055.2.3"));
        equal(Commands.SelectionFormat.SLOT_PREFIX, Commands.stockSelectionFormat("16055.invalid"));
        equal(Commands.SelectionFormat.SLOT_PREFIX, Commands.stockSelectionFormat(null));
        for (String price : new String[]{"0", "12.", "0012.5", "12.50", "1000000"}) {
            equal(true, Commands.validPrice(price));
            equal(price, Commands.remoteVend(price, 11).fields.get(1));
        }
        for (String price : new String[]{"", ".5", "12,5", "-1", "1.234", " 12", "1e2", "12|16"}) {
            equal(false, Commands.validPrice(price));
        }
    }

    private static void fragmentedFrames() {
        Frame sample = Frame.build("|27|011|12.50|");
        byte[] raw = sample.bytes();
        for (int split = 0; split < raw.length; split++) {
            StreamingParser parser = new StreamingParser();
            equal(0, parser.feed(Arrays.copyOfRange(raw, 0, split)).size());
            equal(sample.wire, parser.feed(Arrays.copyOfRange(raw, split, raw.length)).get(0).wire);
        }
        StreamingParser parser = new StreamingParser();
        List<Frame> parsed = new ArrayList<Frame>();
        for (byte value : raw) {
            parsed.addAll(parser.feed(new byte[]{value}));
        }
        equal(1, parsed.size());
        equal(sample.payload, parsed.get(0).payload);
    }

    private static void concatenatedFrames() {
        StreamingParser parser = new StreamingParser();
        List<Frame> frames = parser.feed(ascii("junk%%%$$|x|"
                + "$$$|B|314%%%$$$|C|315%%%$$$|D|316%%%"));
        equal(3, frames.size());
        equal("|B|", frames.get(0).payload);
        equal("|C|", frames.get(1).payload);
        equal("|D|", frames.get(2).payload);
        equal(0L, parser.rejectedFrames());
    }

    private static void invalidFrameRecovery() {
        StreamingParser parser = new StreamingParser(32);
        List<Frame> frames = parser.feed(ascii("$$$|B|315%%%$$$|B|0314%%%$$$|B|314%%%"
                + "$$$broken$$$|C|315%%%$$$$|D|316%%%"
                + "$$$1234567890123456789012345678901234567890$$$|G|319%%%"));
        equal(4, frames.size());
        equal(4L, parser.rejectedFrames());
        equal("|G|", frames.get(3).payload);
        try {
            Frame.parse("$$$|B|315%%%");
            throw new AssertionError("Bad checksum was accepted");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
        equal(0, parser.feed(new byte[]{36, 36, 36, 124, (byte) 0xff, 124, 49, 37, 37, 37}).size());
        equal(5L, parser.rejectedFrames());
    }

    private static void responseDecoding() {
        for (int code = 1; code <= 39; code++) {
            equal(code, response("|" + code + "|").kind.ordinal());
        }
        equal(Response.Kind.UNKNOWN, response("|040|x||").kind);
        equal("", response("|040|x||").field(2));
        Response slot = response("|25|2|011|12.50|8|4|0|1|4|50.00|MOCK-11|");
        equal(11, slot.slot());
        equal("12.50", slot.price());
        equal(Response.VendResult.SUCCESS, response("|10|12.5|011|1|").vendResult());
        equal(Response.VendResult.SUCCESS, response("|16|12.5|11|1|").vendResult());
        equal(Response.VendResult.FAILED, response("|16|12.5|11|01|").vendResult());
        equal(Response.VendResult.UNKNOWN, response("|16|12.5|11||").vendResult());
        equal(Response.VendResult.UNKNOWN, response("|10|12.5|2147483648|1|").vendResult());
        equal(Response.VendResult.UNKNOWN, response("|33|11|1|").vendResult());
    }

    private static void selectionAndResults() {
        VendSession session = begin();
        session.receive(response("|27|12|10.00|"), 1);
        equal(VendSession.State.SELECTING, session.state());
        session.receive(response("|10|12.5|11|1|"), 2);
        equal(VendSession.State.SELECTING, session.state());
        session.receive(response("|27|011|15.00|"), 3);
        equal(VendSession.State.SELECTED, session.state());
        equal("|A|12.50|11|16||", session.vendSelected(4).payload);
        session.receive(response("|27|11|12.50|"), 5);
        session.receive(response("|10|12.5|12|1|"), 6);
        session.receive(response("|10|13.0|11|1|"), 7);
        equal(VendSession.State.VENDING, session.state());
        session.receive(response("|10|12.5|011|1|"), 8);
        equal(VendSession.State.SUCCESS, session.state());
        session.receive(response("|16|12.50|11|0|"), 9);
        equal(VendSession.State.SUCCESS, session.state());
        session.clearResolved();
        session.begin("order-2", 12, "07.", Commands.SelectionFormat.LEGACY, 10);
        session.receive(response("|27|12|7|"), 11);
        session.vendSelected(12);
        session.receive(response("|16|7.00|12|0|"), 13);
        equal(VendSession.State.FAILED, session.state());
    }

    private static void timeoutAndDuplicatePrevention() {
        VendSession selection = begin();
        rejectVend(selection, 9);
        selection.receive(response("|27|11|12.50|"), 10);
        equal(VendSession.State.TIMEOUT, selection.state());
        rejectVend(selection, 11);
        rejectBegin(selection, "order-2", 12);

        VendSession vend = begin();
        vend.receive(response("|27|11|12.50|"), 1);
        vend.vendSelected(2);
        rejectVend(vend, 3);
        vend.receive(response("|16|12.50|11|1|"), 22);
        equal(VendSession.State.TIMEOUT, vend.state());
        rejectBegin(vend, "order-2", 12);

        VendSession resolved = begin();
        resolved.receive(response("|27|11|12.50|"), 1);
        resolved.vendSelected(2);
        resolved.receive(response("|16|12.50|11|1|"), 3);
        resolved.clearResolved();
        rejectBegin(resolved, "order-1", 12);
        rejectBegin(resolved, "order-2", 11);
        resolved.begin("order-2", 12, "12.50", Commands.SelectionFormat.SLOT_PREFIX, 30);

        VendSession expiredSelection = begin();
        expiredSelection.receive(response("|27|11|12.50|"), 9);
        rejectVend(expiredSelection, 10);
        equal(VendSession.State.TIMEOUT, expiredSelection.state());
    }

    private static void ambiguityAndStaleReplies() {
        VendSession session = begin();
        session.receive(response("|27|11|12.50|"), 1);
        session.receive(response("|19|O|"), 2);
        equal(VendSession.State.UNKNOWN, session.state());
        rejectVend(session, 3);

        VendSession interrupted = begin();
        interrupted.receive(response("|27|11|12.50|"), 1);
        interrupted.vendSelected(2);
        interrupted.transportLost();
        interrupted.receive(response("|10|12.50|11|1|"), 3);
        equal(VendSession.State.UNKNOWN, interrupted.state());
        rejectBegin(interrupted, "order-2", 12);
        try {
            interrupted.clearResolved();
            throw new AssertionError("Ambiguous state was cleared");
        } catch (IllegalStateException expected) {
            // Expected.
        }
    }

    private static void mockScenarios() {
        VendSession.State[] results = {
            VendSession.State.SUCCESS, VendSession.State.SUCCESS, VendSession.State.FAILED,
            VendSession.State.TIMEOUT, VendSession.State.TIMEOUT, VendSession.State.UNKNOWN
        };
        for (boolean legacy : new boolean[]{false, true}) {
            for (MockSerialTransport.Scenario scenario : MockSerialTransport.Scenario.values()) {
                MockSerialTransport mock = new MockSerialTransport(scenario, legacy);
                StreamingParser parser = new StreamingParser();
                VendSession session = new VendSession(10, 20);
                Frame select = session.begin("order-1", 11, "12.50", legacy
                        ? Commands.SelectionFormat.LEGACY : Commands.SelectionFormat.SLOT_PREFIX, 0);
                mock.write(select.bytes());
                drain(mock, parser, session, 1);
                if (session.state() == VendSession.State.SELECTED) {
                    mock.write(session.vendSelected(2).bytes());
                    rejectVend(session, 3);
                    drain(mock, parser, session, 4);
                }
                session.tick(30);
                equal(results[scenario.ordinal()], session.state());
                equal(scenario == MockSerialTransport.Scenario.SELECT_TIMEOUT ? 0 : 1, mock.vendRequests());
            }
        }
    }

    private static void drain(MockSerialTransport mock, StreamingParser parser, VendSession session, long now) {
        byte[] chunk;
        while ((chunk = mock.poll()) != null) {
            for (Frame frame : parser.feed(chunk)) {
                session.receive(Response.decode(frame), now);
            }
        }
    }

    private static VendSession begin() {
        VendSession session = new VendSession(10, 20);
        session.begin("order-1", 11, "12.50", Commands.SelectionFormat.SLOT_PREFIX, 0);
        return session;
    }

    private static void rejectVend(VendSession session, long now) {
        try {
            session.vendSelected(now);
            throw new AssertionError("Unexpected vend frame");
        } catch (IllegalStateException expected) {
            // Expected.
        }
    }

    private static void rejectBegin(VendSession session, String id, int slot) {
        try {
            session.begin(id, slot, "12.50", Commands.SelectionFormat.SLOT_PREFIX, 30);
            throw new AssertionError("Unexpected selection frame");
        } catch (IllegalStateException expected) {
            // Expected.
        }
    }

    private static Response response(String payload) {
        return Response.decode(Frame.build(payload));
    }

    private static byte[] ascii(String value) {
        return value.getBytes(ASCII);
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    private static void equalNull(Object actual) {
        if (actual != null) {
            throw new AssertionError("Expected null but got " + actual);
        }
    }
}
