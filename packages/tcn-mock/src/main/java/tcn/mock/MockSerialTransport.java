package tcn.mock;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Queue;
import java.nio.charset.Charset;
import tcn.protocol.Frame;
import tcn.protocol.StreamingParser;

/** MOCK in-memory peer. There is no file, network, or device transport. */
public final class MockSerialTransport {
    public enum Scenario { SUCCESS_10, SUCCESS_16, FAILURE_16, SELECT_TIMEOUT, VEND_TIMEOUT, MALFORMED_16 }
    public enum SelectionReply { NORMAL, BAD_CHECKSUM, WRONG_SLOT }

    private static final Charset ASCII = Charset.forName("US-ASCII");
    private final Queue<byte[]> incoming = new ArrayDeque<byte[]>();
    private final StreamingParser outgoing = new StreamingParser();
    private final Scenario scenario;
    private final boolean legacy;
    private final SelectionReply selectionReply;
    private int selectedSlot = -1;
    private int vendRequests;

    public MockSerialTransport(Scenario scenario, boolean legacy) {
        this(scenario, legacy, SelectionReply.NORMAL);
    }

    public MockSerialTransport(Scenario scenario, boolean legacy, SelectionReply selectionReply) {
        this.scenario = scenario;
        this.legacy = legacy;
        this.selectionReply = selectionReply;
    }

    public void write(byte[] bytes) {
        for (Frame request : outgoing.feed(bytes)) {
            respond(request);
        }
    }

    public byte[] poll() {
        return incoming.poll();
    }

    public int vendRequests() {
        return vendRequests;
    }

    private void respond(Frame request) {
        String code = request.fields.get(0);
        if ("H".equals(code)) {
            select(request);
        } else if ("A".equals(code)) {
            vend(request);
        } else if ("C".equals(code)) {
            // MOCK: two records in one byte chunk to exercise concatenated frames.
            emit(Frame.build("|25|2|11|12.50|8|4|0|1|4|50.00|MOCK-11|").wire
                    + Frame.build("|25|2|12|12.50|8|0|0|1|8|100.00|MOCK-12|").wire);
        } else if ("F".equals(code)) {
            reply("|31|2026-01-01 00:00:00|" + (legacy ? "16055.2.2" : "16055.2.3") + "|MOCK-TCN|");
        } else if ("D".equals(code)) {
            reply("|18|6.5|");
        } else if ("B".equals(code)) {
            reply("|22|0|2|1|0|MOCK|*=0|*=0|*=0|*=0|*=0|*=0|");
            reply("|23|2|1|0|MOCK|*=0|*=0|");
        } else if ("G".equals(code)) {
            reply("|5|0.00|");
        } else if ("E".equals(code)) {
            reply("|30|~11|12.50|11~12|12.50|12|");
        }
    }

    private void select(Frame request) {
        if (scenario == Scenario.SELECT_TIMEOUT) {
            return;
        }
        if (legacy && request.fields.size() == 2) {
            selectedSlot = readSlot(request.fields.get(1));
        } else if (!legacy && request.fields.size() == 3 && "S".equals(request.fields.get(1))) {
            selectedSlot = readSlot(request.fields.get(2));
        } else {
            return;
        }
        if (selectedSlot > 0) {
            int replySlot = selectionReply == SelectionReply.WRONG_SLOT
                    ? (selectedSlot == 11 ? 12 : 11) : selectedSlot;
            byte[] reply = Frame.build("|27|" + replySlot + "|12.50|").bytes();
            if (selectionReply == SelectionReply.BAD_CHECKSUM) {
                int checksumDigit = reply.length - 4;
                reply[checksumDigit] = (byte) (reply[checksumDigit] == '9' ? '0' : reply[checksumDigit] + 1);
            }
            incoming.add(Arrays.copyOfRange(reply, 0, 2));
            incoming.add(Arrays.copyOfRange(reply, 2, reply.length - 2));
            incoming.add(Arrays.copyOfRange(reply, reply.length - 2, reply.length));
        }
    }

    private void vend(Frame request) {
        vendRequests++;
        if (request.fields.size() != 5 || !"16".equals(request.fields.get(3))
                || !request.fields.get(4).isEmpty() || selectedSlot <= 0
                || readSlot(request.fields.get(2)) != selectedSlot) {
            return;
        }
        int slot = selectedSlot;
        selectedSlot = -1;
        if (scenario == Scenario.VEND_TIMEOUT) {
            return;
        }
        String code = scenario == Scenario.SUCCESS_10 ? "10" : "16";
        // MOCK: "0" exercises the source's non-"1" branch; no specific fault is implied.
        String prefix = "|" + code + "|" + request.fields.get(1) + "|" + slot + "|";
        if (scenario == Scenario.MALFORMED_16) {
            reply(prefix);
            return;
        }
        String status = scenario == Scenario.FAILURE_16 ? "0" : "1";
        reply(prefix + status + "|");
    }

    private void reply(String payload) {
        incoming.add(Frame.build(payload).bytes());
    }

    private void emit(String wire) {
        // MOCK wire is ASCII.
        incoming.add(wire.getBytes(ASCII));
    }

    private static int readSlot(String field) {
        try {
            return Integer.parseInt(field);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }
}
