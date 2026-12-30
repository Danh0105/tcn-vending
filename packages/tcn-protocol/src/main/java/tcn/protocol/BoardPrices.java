package tcn.protocol;

/** INBOX310 firmware 17111.8. RX35 does not identify the slot. Only one query may be outstanding. */
public final class BoardPrices {
    private static final long ROUND_PAUSE_MS = 12000;
    private static final long PRICE_TTL_MS = 60000;
    private static final long QUIET_MS = 500;
    public interface Port {
        boolean send(int slot, int price); // zero = read, never write a zero price
        boolean select(int slot, int expectedPrice);
        void observed(int slot, int price); // -1 invalidates a previously displayed value
        void status(String message);
    }
    private enum Phase { IDLE, SCAN, CHECK, WRITE, ACK, VERIFY, READBACK, SELECT }
    private final Port port;
    private final int[] values;
    private final long[] seen;
    private final boolean scaled;
    public final int slots;
    private Phase phase = Phase.IDLE;
    private int cursor = 1, slot, old, target, confirmed;
    private int completedRounds;
    private boolean endOfRound;
    private long due, deadline, busyUntil, nextScan;
    private int retrySlot, failures, candidate = -1;
    private long retryAt;
    private boolean ack, stopped, choosing;
    private int awaitingSlot;
    private long selectionDeadline;
    public BoardPrices(Port port, long now) {
        this(port,now,49,false);
    }
    public BoardPrices(Port port, long now, int slots, boolean scaled) {
        if (slots < 1 || slots > CommonMachine.MAX_SLOTS) throw new IllegalArgumentException("Slot count");
        this.slots = slots;
        this.scaled = scaled;
        values = new int[slots+1];
        seen = new long[slots+1];
        this.port = port;
        due = now + 2500;
        java.util.Arrays.fill(values,-1);
    }

    public synchronized boolean change(int id, int expected, int next, long now) {
        return next >= 1 && next <= (scaled ? 99999999 : 9999) && next != expected && prepare(id,expected,next,now);
    }
    public synchronized boolean choose(int id, int expected, long now) {
        return expected > 0 && prepare(id,expected,0,now);
    }
    private boolean pending() { return target != 0 || choosing; }
    private ManualRefund refund;
    public synchronized void attachRefund(ManualRefund handler) { refund = handler; }
    public synchronized boolean refundFree(long now) {
        return !stopped && !pending() && awaitingSlot == 0 && now >= busyUntil && phase == Phase.IDLE;
    }
    public synchronized boolean requestRefund(java.math.BigDecimal amount,long now) {
        return refund != null && !pending() && !stopped && awaitingSlot == 0 &&
                (phase == Phase.IDLE || phase == Phase.SCAN) && refund.request(amount,now);
    }
    private boolean prepare(int id, int expected, int next, long now) {
        if (refund != null && refund.blocked()) return false;
        if (stopped || awaitingSlot != 0 || retrySlot != 0 || id < 1 || id > slots || expected < 0 || values[id] != expected ||
                now - seen[id] >= PRICE_TTL_MS ||
                pending() || now < busyUntil ||
                (phase != Phase.IDLE && phase != Phase.SCAN)) return false;
        choosing = next == 0;
        target = next;
        old = expected;
        editSlot = id;
        expiry = now + (choosing ? 4000 : 8000);
        port.status("Đang kiểm tra khay " + id);
        return true;
    }
    private int editSlot;
    private long expiry;
    private void cancel(String reason) {
        if (pending()) port.status(reason);
        choosing = false;
        target = 0;
        ack = false;
    }
    private void idle(long now) {
        phase = Phase.IDLE;
        due = now + 60;
    }
    private void invalidate(int id) {
        if (values[id] < 0) return;
        values[id] = -1;
        confirmed--;
        port.observed(id,-1);
    }
    public synchronized void fault(long now) {
        if (refund != null) refund.fault(now);
        boolean writing = phase == Phase.ACK || phase == Phase.VERIFY || phase == Phase.READBACK;
        if (slot > 0 && phase != Phase.IDLE) {
            invalidate(slot);
            retrySlot = slot;
            failures = Math.min(3,failures + 1);
            retryAt = now + Math.min(10000,3500 * failures);
        } else if (retrySlot != 0) {
            // A late RX35 has no slot number. Drain it before probing the same slot again.
            retryAt = now + QUIET_MS;
        }
        candidate = -1;
        if (!pending() && retrySlot != 0 && phase != Phase.IDLE)
            port.status("Mất phản hồi giá • Đang đọc lại khay " + retrySlot);
        cancel(choosing ? "Chưa gửi lựa chọn • Kiểm tra lại khay" :
                writing ? "Chưa xác minh giá khay " + editSlot + " • Kiểm tra trên bo" : "Đã hủy • Chưa ghi giá");
        idle(now);
        due = now + QUIET_MS;
    }
    private void publish(int id, int value, long now) {
        seen[id] = now;
        if (values[id] == -1) confirmed++;
        if (values[id] != value) {
            values[id] = value;
            port.observed(id,value);
        }
    }
    /** Read-only export: slot, encoded price, age. Unknown/expired prices remain -1. */
    public synchronized long[][] observations(long now) {
        long[][] rows = new long[slots][3];
        for (int id = 1; id <= slots; id++) {
            long age = now - seen[id];
            boolean fresh = !stopped && values[id] >= 0 && age >= 0 && age < PRICE_TTL_MS;
            rows[id-1] = new long[]{id, fresh ? values[id] : -1, fresh ? age : -1};
        }
        return rows;
    }
    private int number(String s) {
        if (scaled) return CommonMachine.encode(s);
        return s != null && s.matches("[0-9]{1,9}") ? Integer.parseInt(s) : -1;
    }
    private String display(int value) {
        return scaled ? CommonMachine.decode(value).toPlainString() : Integer.toString(value);
    }
    public synchronized void receive(Response r, long now) {
        if (stopped) return;
        if (refund != null) {
            refund.receive(r,now);
            if (refund.blocked() && choosing) cancel("Đã hủy lựa chọn");
        }
        if (awaitingSlot != 0) {
            if (r.kind == Response.Kind.SELECTED) {
                port.status(r.slot() == awaitingSlot && number(r.price()) == old ? ""
                        : "Bo báo khác khay hoặc giá • Kiểm tra trước khi mua tiếp");
                awaitingSlot = 0;
            } else if (r.kind == Response.Kind.SLOT_FAULT || r.machineStateSubtype() == 4 ||
                    r.kind == Response.Kind.BOARD_TIMEOUT || r.kind == Response.Kind.OPERATION_PROHIBITED ||
                    r.kind == Response.Kind.CASH_RESULT || r.kind == Response.Kind.REFUND) {
                awaitingSlot = 0;
                port.status("Kiểm tra kết quả trên máy • Không bấm lại");
                busyUntil = now + 4000;
            }
        }
        if (retrySlot != 0 && phase == Phase.IDLE && r.machineStateSubtype() == 1)
            retryAt = Math.min(retryAt,now + QUIET_MS);
        if (r.kind == Response.Kind.SLOT_INFO && r.frame.fields.size() >= 11 && "2".equals(r.field(1))
                && r.slot() >= 1 && r.slot() <= slots && number(r.price()) >= 0) {
            if (r.slot() == editSlot && pending() && number(r.price()) != old &&
                    (choosing || phase == Phase.IDLE || phase == Phase.SCAN || phase == Phase.CHECK || phase == Phase.WRITE)) {
                fault(now);
            }
            publish(r.slot(),number(r.price()),now);
        } else if (r.kind == Response.Kind.CONFIG_OK && "74".equals(r.field(1))) {
            if (phase != Phase.ACK) { fault(now); return; }
            ack = true;
            phase = Phase.VERIFY;
            due = now + 250;
        } else if (r.kind == Response.Kind.CONFIG_INFO && "74".equals(r.field(1))) {
            int value = number(r.field(2));
            if (r.frame.fields.size() != 3 || value < 0 || now >= deadline ||
                    (phase != Phase.SCAN && phase != Phase.CHECK && phase != Phase.READBACK)) {
                fault(now);
                return;
            }
            Phase completed = phase;
            idle(now);
            if (completed == Phase.SCAN && retrySlot != 0) {
                // One delayed reply cannot restore a price or move us to a different slot.
                if (candidate != value) {
                    candidate = value;
                    retryAt = now + QUIET_MS;
                    return;
                }
                candidate = -1;
                retrySlot = failures = 0;
                due = now + QUIET_MS;
                port.status("");
            }
            publish(slot,value,now);
            if (completed == Phase.CHECK) {
                if (value != old) cancel("Giá trên bo đã đổi • Hãy kiểm tra lại");
                else phase = choosing ? Phase.SELECT : Phase.WRITE;
            } else if (completed == Phase.READBACK) {
                cancel("Khay " + slot + (value != target ? " • Giá thực tế " + display(value) + " khác giá yêu cầu"
                        : ack ? " • Đã xác minh giá " + display(value) : " • Đọc lại đúng " + display(value) + " nhưng thiếu ACK"));
            } else if (endOfRound) {
                endOfRound = false;
                completedRounds++;
                nextScan = now + ROUND_PAUSE_MS;
            }
        } else if (r.kind == Response.Kind.SELECTED || r.kind == Response.Kind.OFFLINE_SELECTION
                || r.kind == Response.Kind.CASH_RESULT || r.kind == Response.Kind.COIN_INPUT
                || r.kind == Response.Kind.BILL_INPUT || r.kind == Response.Kind.REFUND
                || r.kind == Response.Kind.CANCEL_PAYMENT || r.machineStateSubtype() == 20
                || r.machineStateSubtype() == 15 || r.kind == Response.Kind.SLOT_FAULT
                || r.machineStateSubtype() == 4 || (choosing && (r.kind == Response.Kind.KEY ||
                r.kind == Response.Kind.OPERATION_PROHIBITED || r.kind == Response.Kind.BOARD_TIMEOUT))) {
            busyUntil = now + 4000;
            if (pending() && phase != Phase.ACK && phase != Phase.VERIFY && phase != Phase.READBACK)
                fault(now);
        }
    }
    public synchronized int count() { return confirmed; }
    public synchronized int rounds() { return completedRounds; }
    public synchronized boolean stopped() { return stopped; }
    public synchronized void tick(long now, boolean busy) {
        if (stopped) return;
        if (refund != null && refund.blocked()) busy = true;
        for (int id = 1; id <= slots; id++) {
            if (values[id] >= 0 && now - seen[id] >= PRICE_TTL_MS) invalidate(id);
        }
        if (phase == Phase.SCAN || phase == Phase.CHECK || phase == Phase.READBACK || phase == Phase.ACK) {
            if (now < deadline) return;
            if (phase != Phase.ACK) { fault(now); return; }
            phase = Phase.VERIFY;
            due = now + 250;
        }
        if (awaitingSlot != 0) {
            if (now < selectionDeadline) return;
            awaitingSlot = 0;
            busyUntil = now + 30000;
            port.status("Chưa có xác nhận từ bo • Không bấm lại");
        }
        if (pending() && phase != Phase.VERIFY && (busy || now >= expiry)) { fault(now); return; }
        if (busy || now < busyUntil || now < due) return;
        int write = 0;
        if (phase == Phase.SELECT) {
            if (!choosing || values[slot] != old) { fault(now); return; }
            choosing = false;
            idle(now);
            awaitingSlot = slot;
            selectionDeadline = now + 8000;
            port.status(port.select(slot,old) ? "Đã gửi khay " + slot + " • Chờ bo xác nhận"
                    : "Chưa xác nhận lựa chọn • Không bấm lại");
            return;
        } else if (phase == Phase.WRITE) {
            if (target == 0 || values[slot] != old) { fault(now); return; }
            phase = Phase.ACK;
            write = target;
            invalidate(slot);
        } else if (phase == Phase.VERIFY) {
            phase = Phase.READBACK;
        } else if (pending()) {
            phase = Phase.CHECK;
            slot = editSlot;
        } else if (retrySlot != 0) {
            if (now < retryAt) return;
            slot = retrySlot;
            phase = Phase.SCAN;
        } else {
            if (now < nextScan) return;
            phase = Phase.SCAN;
            slot = cursor;
            endOfRound = slot == slots;
            cursor = cursor % slots + 1;
        }
        deadline = now + 3000;
        if (!port.send(slot,write)) {
            fault(now);
            stopped = true;
            port.status("Lỗi cổng • Đang kết nối lại, kiểm tra giá trên bo");
        }
    }
}
