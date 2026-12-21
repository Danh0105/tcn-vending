package vn.tcn.diagnostic.core;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import tcn.protocol.BoardEventDispatcher;
import tcn.protocol.CommonCashResponse;
import tcn.protocol.Frame;
import tcn.protocol.RejectedFrameEvent;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;
import vn.tcn.diagnostic.transport.HardwareQuery;

public final class HardwareQuerySession {
    private static final int MAX_CAPTURE_BYTES = 65536;
    private static final int MAX_FRAME_LENGTH = 8192;
    private static final int TIMEOUT_MS = 15000;
    private static final int SLOT_QUIET_MS = 6000;
    private static final int SPACING_MS = 2000;

    public interface Link {
        void write(HardwareQuery query) throws IOException;
        int read(byte[] buffer, int timeoutMs) throws IOException;
        String counters();
        void close();
    }

    public static final class Capture {
        public final String trace;
        public final String result;
        public final String slots;
        public final String temperature;
        public final String firmware;

        Capture(String trace, String result, String slots, String temperature, String firmware) {
            this.trace = trace;
            this.result = result;
            this.slots = slots;
            this.temperature = temperature;
            this.firmware = firmware;
        }
    }

    private final Link link;
    private final DiagnosticController.Clock clock;
    private final boolean cashTrace;
    private final EnumSet<HardwareQuery> used = EnumSet.noneOf(HardwareQuery.class);
    private final StreamingParser parser = new StreamingParser(MAX_FRAME_LENGTH);
    private final byte[] data = new byte[1024];
    private long previous = -SPACING_MS;
    private boolean closed;
    private long rxBytesTotal;
    private long framedBytes;
    private long validFrames;
    private long lastRxTimestampMillis;
    private Response lastResponse;
    private int nativeIoErrors;

    public HardwareQuerySession(Link link, DiagnosticController.Clock clock) {
        this(link, clock, false);
    }

    public HardwareQuerySession(Link link, DiagnosticController.Clock clock, boolean cashTrace) {
        this.link = link;
        this.clock = clock;
        this.cashTrace = cashTrace;
    }

    public Capture query(HardwareQuery query) {
        return query(query, TIMEOUT_MS, null);
    }

    public Capture query(HardwareQuery query, int timeoutMs, RxObserver observer) {
        long start = clock.elapsed();
        if (query == null || timeoutMs < 1000 || timeoutMs > TIMEOUT_MS
                || closed || used.contains(query) || start - previous < SPACING_MS) {
            return new Capture("", "Truy vấn bị chặn · đã đóng, đã gửi, hoặc trong khoảng giới hạn thời gian", "", "", "");
        }
        used.add(query);
        previous = start;
        StringBuilder trace = new StringBuilder();
        StringBuilder slots = new StringBuilder();
        String temperature = "", firmware = "", outcome = "TIMEOUT";
        Frame request = query.frame();
        trace.append(stamp()).append(" HARDWARE TX attempted ASCII ").append(request.wire)
                .append("\nHEX ").append(new SerialEvent(0, SerialEvent.Kind.TX, null, request.bytes()).hex)
                .append("\nChecksum ").append(Frame.checksum(request.payload))
                .append("\nCounters before ").append(link.counters()).append('\n');
        BoardEventDispatcher events = eventDispatcher(trace);
        long rejectedBefore = parser.rejectedFrames();
        long lastSlot = -1;
        long lastPaymentInfo = -1;
        boolean paperInfo = false, coinInfo = false;
        int bytes = 0;
        try {
            try {
                link.write(query);
            } catch (IOException writeFailure) {
                nativeIoErrors++;
                throw writeFailure;
            }
            trace.append("TX accepted by native transport\n");
            boolean complete = false;
            while (!complete && clock.elapsed() - start < timeoutMs) {
                int count = read((int)Math.min(200, Math.max(0, timeoutMs - (clock.elapsed() - start))));
                bytes += count;
                if (bytes > MAX_CAPTURE_BYTES) throw new IOException("Đã vượt giới hạn byte thu RX");
                if (count > 0) {
                    byte[] chunk = Arrays.copyOf(data, count);
                    List<Frame> decoded = parser.feed(chunk);
                    logChunk(trace, count);
                    for (Frame frame : decoded) {
                        Response response = Response.decode(frame);
                        framedBytes += frame.wire.length();
                        validFrames++;
                        lastResponse = response;
                        if (observer != null) observer.receive(response);
                        if (events.dispatch(response)) continue;
                        long elapsed = clock.elapsed() - start;
                        String code = response.code.matches("[0-9]{1,2}") ? response.code : "unknown";
                        trace.append(stamp()).append(" RX ").append(code)
                                .append(" checksum OK +").append(elapsed).append(" ms");
                        boolean cashMatch = query.matchesCash(response);
                        if (cashTrace) {
                            appendCashFrame(trace, response, cashMatch || response.kind == Response.Kind.TEMPERATURE);
                        } else if (safe(response) || cashMatch) {
                            trace.append(" ASCII ").append(frame.wire).append("\nHEX ")
                                    .append(new SerialEvent(0, SerialEvent.Kind.FRAME, null, frame.bytes()).hex)
                                    .append("\nParsed ").append(response.kind).append(' ').append(frame.fields);
                        } else {
                            trace.append(" payload withheld (").append(frame.wire.length()).append(" bytes)");
                            if (response.kind == Response.Kind.UNKNOWN) {
                                trace.append(" kind UNKNOWN");
                            }
                        }
                        trace.append('\n');
                        if (response.kind == Response.Kind.MACHINE_INFO && safe(response)) {
                            firmware = response.field(2) + " · " + response.field(3);
                        }
                        if (cashMatch) {
                            if (query == HardwareQuery.PAYMENT_INFO) {
                                lastPaymentInfo = clock.elapsed();
                                paperInfo |= response.kind == Response.Kind.BILL_INFO;
                                coinInfo |= response.kind == Response.Kind.COIN_INFO;
                                complete = paperInfo && coinInfo;
                            } else {
                                complete = true;
                            }
                            continue;
                        }
                        if (response.kind != query.expected || !safe(response)) continue;
                        if (query == HardwareQuery.SLOTS) {
                            lastSlot = clock.elapsed();
                            slots.append("Slot ").append(response.slot()).append(" · price ")
                                    .append(response.price()).append(" · stock ").append(response.field(5))
                                    .append(" · state ").append(response.field(6)).append('\n');
                        } else {
                            temperature = !cashTrace || numericTemperature(response)
                                    ? frame.fields.subList(1, frame.fields.size()).toString() : "[withheld]";
                            complete = true;
                        }
                    }
                }
                if (lastSlot >= 0 && clock.elapsed() - lastSlot >= SLOT_QUIET_MS) complete = true;
                if (lastPaymentInfo >= 0 && clock.elapsed() - lastPaymentInfo >= 800) complete = true;
                if (trace.length() > MAX_CAPTURE_BYTES * 8) throw new IOException("Đã vượt giới hạn kích thước trace");
            }
            if (complete || lastPaymentInfo >= 0) outcome = "RESPONSE_RECEIVED";
        } catch (IOException issue) {
            outcome = "IO_STOPPED" + errnoOnly(issue);
        } finally {
            trace.append("Counters after ").append(link.counters()).append("\nRejected frames ")
                    .append(parser.rejectedFrames() - rejectedBefore).append("\nResult ").append(outcome).append('\n');
            appendRejections(trace, rejectedBefore, cashTrace && query == HardwareQuery.PAYMENT_INFO);
            if (!"RESPONSE_RECEIVED".equals(outcome)
                    && !(query == HardwareQuery.PAYMENT_INFO && "TIMEOUT".equals(outcome))) close();
        }
        return new Capture(trace.toString(), outcome, slots.toString(), temperature, firmware);
    }

    /**
     * Polls for frames the board sends with no query in flight. Response 20 and 38 go through
     * {@link BoardEventDispatcher}. Everything else the board pushes unprompted — observed on
     * TCN161114 for response 25 on its own periodic cycle, and any future or malformed code —
     * previously vanished here with no trace entry; it is now logged as an unsolicited event
     * under the same redaction policy as {@link #query}, instead of being silently dropped.
     */
    public String pollBoardEvents() throws IOException {
        return pollBoardEvents(null);
    }

    public interface RxObserver { void receive(Response response); }

    public String pollBoardEvents(RxObserver observer) throws IOException {
        if (closed) return "";
        StringBuilder trace = new StringBuilder();
        BoardEventDispatcher events = eventDispatcher(trace);
        long rejectedBefore = parser.rejectedFrames();
        int count = read(0);
        if (count > 0) {
            byte[] chunk = Arrays.copyOf(data, count);
            List<Frame> decoded = parser.feed(chunk);
            logChunk(trace, count);
            for (Frame frame : decoded) {
                Response response = Response.decode(frame);
                framedBytes += frame.wire.length();
                validFrames++;
                lastResponse = response;
                if (observer != null) observer.receive(response);
                if (events.dispatch(response)) continue;
                traceUnsolicited(trace, response, frame);
            }
        }
        appendRejections(trace, rejectedBefore, false);
        return trace.toString();
    }

    private void traceUnsolicited(StringBuilder trace, Response response, Frame frame) {
        trace.append(stamp()).append(" RX unsolicited ").append(safeCode(response))
                .append(" kind ").append(response.kind).append(" checksum OK");
        if (cashTrace) {
            appendCashFrame(trace, response, true);
        } else if (safe(response)) {
            trace.append(" ASCII ").append(frame.wire);
        } else {
            trace.append(" payload withheld (").append(frame.wire.length()).append(" bytes)");
        }
        trace.append('\n');
    }

    private void logChunk(StringBuilder trace, int length) {
        trace.append(stamp()).append(" RX chunk bytes=").append(length).append(" content withheld\n");
    }

    private void appendRejections(StringBuilder trace, long rejectedBefore, boolean diagnosticBillQuery) {
        long delta = parser.rejectedFrames() - rejectedBefore;
        if (delta <= 0) {
            return;
        }
        List<RejectedFrameEvent> all = parser.rejectedFrameEvents();
        int from = Math.max(0, all.size() - (int) Math.min(delta, all.size()));
        for (RejectedFrameEvent rejected : all.subList(from, all.size())) {
            trace.append(stamp()).append(" RX rejected ").append(rejected.reason)
                    .append(" len=").append(rejected.frameLength)
                    .append(" expectedChecksum=").append(checksumMetadata(rejected.expectedChecksum))
                    .append(" actualChecksum=").append(checksumMetadata(rejected.actualChecksum)).append('\n');
            if (diagnosticBillQuery) {
                String hint = BillInfoDiagnostics.missingSeparator(rejected);
                if (hint != null) trace.append(hint).append('\n');
            }
        }
    }

    private static String checksumMetadata(String value) {
        return value != null && value.matches("[0-9]{1,7}") ? value : "-";
    }

    public static String errnoOnly(IOException error) {
        String message = error.getMessage();
        java.util.regex.Matcher match = java.util.regex.Pattern.compile("\\(errno ([0-9]{1,3})\\)$")
                .matcher(message == null ? "" : message);
        return match.find() ? " errno=" + match.group(1) : "";
    }

    public static String safeCode(Response response) {
        return response.code.matches("[0-9]{1,2}") ? response.code : "unknown";
    }

    private static boolean numericTemperature(Response response) {
        if (response.frame.fields.size() < 2 || response.frame.fields.size() > 16) return false;
        for (int i = 1; i < response.frame.fields.size(); i++) if (!numeric(response.field(i))) return false;
        return true;
    }

    private static boolean numeric(String value) {
        return value != null && value.matches("-?[0-9]{1,15}(\\.[0-9]{1,2})?");
    }

    private static void appendCashFrame(StringBuilder trace, Response response, boolean relevant) {
        String wire = null;
        boolean redacted = false;
        if (relevant && (response.kind == Response.Kind.TEMPERATURE && numericTemperature(response)
                || response.kind == Response.Kind.BALANCE && response.frame.fields.size() == 2 && numeric(response.field(1)))) {
            wire = response.frame.wire;
        } else if (relevant && (response.kind == Response.Kind.BILL_INFO || response.kind == Response.Kind.COIN_INFO)) {
            CommonCashResponse cash = CommonCashResponse.decode(response);
            if (cash != null) {
                int offset = response.kind == Response.Kind.BILL_INFO ? 2 : 1;
                if (response.kind == Response.Kind.BILL_INFO) {
                    String values = BillInfoDiagnostics.denominations(cash.denominationFields, false);
                    if (values != null) trace.append(" denominations=").append(values);
                }
                StringBuilder fields = new StringBuilder("$$$|");
                for (int i = 0; i < response.frame.fields.size(); i++) {
                    String value = response.field(i);
                    boolean allowed = i == 0 || i >= offset && i <= offset + 2 && numeric(value)
                            || i == offset + 3 && value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                            || i > offset + 3 && i <= offset + 9 && value.matches("[0-9]{1,8}=[0-9]{1,8}");
                    fields.append(allowed ? value : "[withheld]").append('|');
                    redacted |= !allowed;
                }
                wire = fields.append(Frame.checksum(response.frame.payload)).append("%%%").toString();
                trace.append(" decimal=").append(numeric(cash.decimalPoint) ? cash.decimalPoint : "[withheld]")
                        .append(" scale=").append(numeric(cash.scaleFactor) ? cash.scaleFactor : "[withheld]")
                        .append(" amount=").append(numeric(cash.reportedAmount) ? cash.reportedAmount : "[withheld]")
                        .append(" production=").append(cash.productionInfo.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                                ? cash.productionInfo : "[withheld]");
            }
        } else if (relevant && response.kind == Response.Kind.CONFIG_INFO) {
            CommonCashResponse config = CommonCashResponse.decode(response);
            if (config != null) trace.append(" parameter=").append(config.parameterId)
                    .append(" value=").append(config.parameterValue.matches("[0-9]{1,8}([.,][0-9]{1,8}){0,8}")
                            ? config.parameterValue : "[withheld]");
        }
        if (wire == null) {
            trace.append(" payload withheld");
        } else {
            trace.append(redacted ? " ASCII redacted " : " ASCII ").append(wire)
                    .append(redacted ? "\nHEX redacted " : "\nHEX ")
                    .append(new SerialEvent(0, SerialEvent.Kind.FRAME, null,
                            wire.getBytes(java.nio.charset.Charset.forName("US-ASCII"))).hex)
                    .append("\nOriginal checksum ").append(Frame.checksum(response.frame.payload));
        }
    }

    private int read(int timeoutMs) throws IOException {
        try {
            int count = link.read(data, timeoutMs);
            if (count < 0 || count > data.length) throw new IOException("Invalid I/O count");
            if (count > 0) {
                rxBytesTotal += count;
                lastRxTimestampMillis = clock.wall();
            }
            return count;
        } catch (IOException ioFailure) {
            nativeIoErrors++;
            throw ioFailure;
        }
    }

    private BoardEventDispatcher eventDispatcher(final StringBuilder trace) {
        return new BoardEventDispatcher(new BoardEventDispatcher.Listener() {
            @Override public void onBoardEvent(Response event) {
                trace.append(stamp()).append(" RX board event ").append(event.code).append(" checksum OK");
                if (event.kind == Response.Kind.MACHINE_STATE) {
                    trace.append(" subtype ").append(event.machineStateSubtype());
                }
                trace.append(" payload withheld\n");
            }
        });
    }

    public void close() {
        if (!closed) {
            closed = true;
            link.close();
        }
    }

    public long rejectedFrames() { return parser.rejectedFrames(); }

    public long rxBytesTotal() { return rxBytesTotal; }

    public long validFrames() { return validFrames; }

    public boolean cleanWire() { return rejectedFrames() == 0 && framedBytes == rxBytesTotal && !parser.hasPartialFrame(); }

    public long lastRxTimestampMillis() { return lastRxTimestampMillis; }

    public int nativeIoErrors() { return nativeIoErrors; }

    /** Null until a frame has been decoded this session. */
    public Response lastResponse() { return lastResponse; }

    /** Null until a frame has been rejected this session. */
    public RejectedFrameEvent lastRejectedFrame() {
        List<RejectedFrameEvent> events = parser.rejectedFrameEvents();
        return events.isEmpty() ? null : events.get(events.size() - 1);
    }

    private String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(new Date(clock.wall()));
    }

    private static boolean safe(Response response) {
        switch (response.kind) {
            case SLOT_INFO: return response.slot() > 0 && response.field(10) != null;
            case TEMPERATURE: return response.field(1) != null && !response.field(1).isEmpty();
            case MACHINE_INFO: return response.field(2) != null && response.field(3) != null;
            case SLOT_FAULT: return response.slot() > 0 && response.field(2) != null;
            default: return false;
        }
    }
}
