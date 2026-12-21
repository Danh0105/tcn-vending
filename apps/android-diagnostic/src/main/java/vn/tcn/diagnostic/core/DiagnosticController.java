package vn.tcn.diagnostic.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tcn.mock.MockSerialTransport;
import tcn.protocol.Commands;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;
import tcn.protocol.VendSession;
import vn.tcn.diagnostic.transport.ConnectionState;
import vn.tcn.diagnostic.transport.SerialTransport;
import vn.tcn.diagnostic.transport.TransportFactory;

/** Model confined to a single worker or a test thread. */
public final class DiagnosticController {
    public static final long SELECT_MS = 3000;
    public static final long VEND_MS = 15000;

    public interface Clock {
        long elapsed();
        long wall();
    }

    public enum Scenario {
        SUCCESS_10("Thành công · phản hồi 10", MockSerialTransport.Scenario.SUCCESS_10),
        SUCCESS_16("Thành công · phản hồi 16", MockSerialTransport.Scenario.SUCCESS_16),
        FAILURE("Nhả hàng thất bại · phản hồi 16", MockSerialTransport.Scenario.FAILURE_16),
        SELECT_TIMEOUT("Hết giờ chọn hàng", MockSerialTransport.Scenario.SELECT_TIMEOUT),
        VEND_TIMEOUT("Hết giờ nhả hàng", MockSerialTransport.Scenario.VEND_TIMEOUT),
        UNKNOWN("Kết quả không rõ · thiếu trạng thái", MockSerialTransport.Scenario.MALFORMED_16),
        BAD_CHECKSUM("Checksum không hợp lệ", MockSerialTransport.Scenario.SUCCESS_10),
        WRONG_SLOT("Sai khay trong phản hồi 27", MockSerialTransport.Scenario.SUCCESS_10);

        public final String label;
        final MockSerialTransport.Scenario peerScenario;

        Scenario(String label, MockSerialTransport.Scenario peerScenario) {
            this.label = label;
            this.peerScenario = peerScenario;
        }
    }

    public static final class Slot {
        public final int number;
        public final String product;
        public final String price;
        public final String stock;
        public final String state;

        Slot(int number, String product, String price, String stock, String state) {
            this.number = number;
            this.product = product;
            this.price = price;
            this.stock = stock;
            this.state = state;
        }
    }

    public static final class Snapshot {
        public final ConnectionState connection;
        public final VendSession.State state;
        public final int vendFrames;
        public final long rejectedFrames;
        public final String firmware;
        public final String machineId;
        public final String boardTime;
        public final String temperature;
        public final String message;
        public final boolean legacy;
        public final boolean paused;
        public final boolean motorFault;
        public final boolean emptySlot;
        public final List<Slot> slots;
        public final List<SerialEvent> visibleEvents;

        Snapshot(DiagnosticController model) {
            connection = model.transport.state();
            state = model.session.state();
            vendFrames = model.transport.vendFramesSent();
            rejectedFrames = model.rejectedFrames;
            firmware = model.firmware;
            machineId = model.machineId;
            boardTime = model.boardTime;
            temperature = model.temperature;
            message = model.message;
            legacy = model.legacy;
            paused = model.frozenEvents != null;
            motorFault = model.motorFault;
            emptySlot = model.emptySlot;
            List<Slot> current = new ArrayList<Slot>();
            for (Slot slot : model.slots.values()) {
                current.add(model.applySlotFixture(slot));
            }
            slots = Collections.unmodifiableList(current);
            visibleEvents = Collections.unmodifiableList(paused ? model.frozenEvents : model.logger.snapshot());
        }
    }

    private final Clock clock;
    private final DiagnosticLogger logger = new DiagnosticLogger();
    private final Map<Integer, Slot> slots = new LinkedHashMap<Integer, Slot>();
    private List<SerialEvent> frozenEvents;
    private VendSession session;
    private StreamingParser parser;
    private SerialTransport transport;
    private long nextDeadline;
    private long orderNumber;
    private long rejectedFrames;
    private boolean legacy;
    private boolean motorFault;
    private boolean emptySlot;
    private String firmware = "Đang chờ phản hồi GIẢ LẬP";
    private String machineId = "Đang chờ phản hồi GIẢ LẬP";
    private String boardTime = "Đang chờ phản hồi GIẢ LẬP";
    private String temperature = "Đang chờ phản hồi GIẢ LẬP";
    private String message = "Sẵn sàng chọn khay GIẢ LẬP";

    public DiagnosticController(Clock clock) {
        this.clock = clock;
        newSession(false);
        refresh();
    }

    public Snapshot snapshot() { return new Snapshot(this); }

    public void refresh() {
        exchange(Commands.query(Commands.Query.MACHINE_INFO));
        exchange(Commands.query(Commands.Query.SLOTS));
        exchange(Commands.query(Commands.Query.TEMPERATURE));
    }

    public void newSession(boolean useLegacy) {
        legacy = useLegacy;
        session = new VendSession(SELECT_MS, VEND_MS);
        parser = new StreamingParser();
        transport = TransportFactory.mock(MockSerialTransport.Scenario.SUCCESS_10, legacy,
                MockSerialTransport.SelectionReply.NORMAL);
        nextDeadline = 0;
        message = "Phiên GIẢ LẬP mới độc lập";
        event(SerialEvent.Kind.STATE, "IDLE · " + (legacy ? "cũ" : "mới"), null);
    }

    public void select(Scenario scenario, int slotNumber, boolean useLegacy) {
        tick();
        if (session.state() != VendSession.State.IDLE) {
            blocked("Chọn hàng bị chặn · hãy bắt đầu phiên GIẢ LẬP mới");
            return;
        }
        Slot fixture = slots.get(slotNumber);
        if (fixture == null || "0".equals(applySlotFixture(fixture).stock)) {
            blocked("Chọn hàng bị chặn · khay GIẢ LẬP đã hết hàng");
            return;
        }
        legacy = useLegacy;
        MockSerialTransport.SelectionReply reply = MockSerialTransport.SelectionReply.NORMAL;
        if (scenario == Scenario.BAD_CHECKSUM) {
            reply = MockSerialTransport.SelectionReply.BAD_CHECKSUM;
        } else if (scenario == Scenario.WRONG_SLOT) {
            reply = MockSerialTransport.SelectionReply.WRONG_SLOT;
        }
        MockSerialTransport.Scenario peerScenario = scenario.peerScenario;
        if (slotNumber == 11 && motorFault
                && (scenario == Scenario.SUCCESS_10 || scenario == Scenario.SUCCESS_16)) {
            peerScenario = MockSerialTransport.Scenario.FAILURE_16;
        }
        transport = TransportFactory.mock(peerScenario, legacy, reply);
        parser = new StreamingParser();
        long now = clock.elapsed();
        Frame command = session.begin("MOCK-" + (++orderNumber), slotNumber, fixture.price,
                legacy ? Commands.SelectionFormat.LEGACY : Commands.SelectionFormat.SLOT_PREFIX, now);
        nextDeadline = now + SELECT_MS;
        transition(VendSession.State.IDLE);
        exchange(command);
    }

    public void vend() {
        long now = clock.elapsed();
        tickAt(now);
        if (session.state() != VendSession.State.SELECTED) {
            blocked("Nhả hàng bị chặn · cần phản hồi 27 khớp, hoặc phiên đang khóa");
            return;
        }
        Frame command = session.vendSelected(now);
        nextDeadline = now + VEND_MS;
        transition(VendSession.State.SELECTED);
        exchange(command);
    }

    public void tick() {
        tickAt(clock.elapsed());
    }

    private void tickAt(long now) {
        VendSession.State before = session.state();
        session.tick(now);
        transition(before);
    }

    public long deadline() { return nextDeadline; }

    public void setMotorFault(boolean enabled) { motorFault = enabled; }

    public void setEmptySlot(boolean enabled) { emptySlot = enabled; }

    public void togglePause() {
        frozenEvents = frozenEvents == null ? logger.snapshot() : null;
    }

    public void clearLog() {
        logger.clear();
        if (frozenEvents != null) {
            frozenEvents = logger.snapshot();
        }
        rejectedFrames = 0;
    }

    public String exportLog() { return DiagnosticLogger.format(logger.snapshot(), true); }

    private Slot applySlotFixture(Slot slot) {
        if (slot.number == 11 && emptySlot) {
            return new Slot(slot.number, slot.product, slot.price, "0", "Hết hàng (dữ liệu GIẢ LẬP)");
        }
        if (slot.number == 11 && motorFault) {
            return new Slot(slot.number, slot.product, slot.price, slot.stock, "Lỗi motor (dữ liệu GIẢ LẬP)");
        }
        return slot;
    }

    private void exchange(Frame request) {
        byte[] sent = request.bytes();
        event(SerialEvent.Kind.TX, null, sent);
        transport.write(sent);
        byte[] chunk;
        while ((chunk = transport.poll()) != null) {
            event(SerialEvent.Kind.RX_CHUNK, null, chunk);
            long beforeRejected = parser.rejectedFrames();
            for (Frame frame : parser.feed(chunk)) {
                receive(Response.decode(frame));
            }
            long rejected = parser.rejectedFrames() - beforeRejected;
            if (rejected > 0) {
                rejectedFrames += rejected;
                event(SerialEvent.Kind.REJECTED, "Invalid frame or checksum · " + rejected, null);
            }
        }
    }

    private void receive(Response response) {
        event(SerialEvent.Kind.FRAME, "Checksum OK · " + response.kind + " " + response.frame.fields, null);
        switch (response.kind) {
            case MACHINE_INFO:
                boardTime = response.field(1);
                firmware = response.field(2);
                machineId = response.field(3);
                break;
            case SLOT_INFO:
                if (response.slot() > 0 && response.field(10) != null) {
                    String stock = response.field(5);
                    String condition = "0".equals(stock) ? "Hết hàng" : "Còn hàng";
                    slots.put(response.slot(), new Slot(response.slot(), response.field(10),
                            response.price(), stock, condition));
                }
                break;
            case TEMPERATURE:
                temperature = response.field(1);
                break;
            default:
                break;
        }
        VendSession.State before = session.state();
        session.receive(response, clock.elapsed());
        transition(before);
    }

    private void transition(VendSession.State before) {
        VendSession.State after = session.state();
        if (before == after) {
            return;
        }
        message = before + " → " + after;
        event(SerialEvent.Kind.STATE, message, null);
        switch (after) {
            case TIMEOUT: case UNKNOWN: case FAILED: case SUCCESS:
                nextDeadline = 0;
                break;
            default:
                break;
        }
    }

    private void blocked(String detail) {
        message = detail;
        event(SerialEvent.Kind.INFO, detail, null);
    }

    private void event(SerialEvent.Kind kind, String detail, byte[] bytes) {
        logger.record(new SerialEvent(clock.wall(), kind, detail, bytes));
    }
}
