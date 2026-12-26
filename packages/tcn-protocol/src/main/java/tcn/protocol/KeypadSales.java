package tcn.protocol;

import java.math.BigDecimal;
import java.util.UUID;

/** Tracks physical keypad sales on the INBOX310 Common stream. No serial access. */
public final class KeypadSales {
    public enum State { SELECTED, DISPENSING, SOLD, FAILED, UNAVAILABLE, REVIEW }
    public interface Sink { void save(Sale sale); }
    public static final class Sale {
        public final String id;
        public final int slot;
        public final BigDecimal price;
        public final State state;
        public final long at;
        private Sale(String id, int slot, BigDecimal price, State state, long now) {
            this.id = id;
            this.slot = slot;
            this.price = price;
            this.state = state;
            at = now;
        }
        public boolean pending() { return state == State.SELECTED || state == State.DISPENSING; }
    }

    private final Sink sink;
    private Sale current;
    private int motorSlot = -1;
    private long motorAt;
    public KeypadSales(Sink sink) { this.sink = sink; }
    public Sale current() { return current; }
    private boolean active() { return current != null && current.pending(); }

    private void start(int slot, BigDecimal price, State state, long now) {
        if (active()) finish(State.REVIEW, now);
        current = new Sale(UUID.randomUUID().toString(), slot, price, state, now);
        sink.save(current);
    }
    private void finish(State state, long now) {
        current = new Sale(current.id, current.slot, current.price, state, now);
        sink.save(current);
    }
    private boolean matches(int slot, BigDecimal price) {
        return current != null && slot == current.slot && current.price != null
                && current.price.compareTo(price) == 0;
    }
    public void tick(long now) {
        if (now - motorAt > 3000) motorSlot = -1;
        if (active() && now - current.at >= (current.state == State.SELECTED ? 120000 : 30000))
            finish(State.REVIEW, now);
    }
    public void close(long now) {
        motorSlot = -1;
        if (active()) finish(State.REVIEW, now);
    }
    public static BigDecimal price(String text) {
        return text != null && text.matches("[0-9]{1,9}(\\.[0-9]{1,2})?") ? new BigDecimal(text) : null;
    }
    public void receive(Response r, long now) {
        tick(now);
        int slot = r.slot();
        int subtype = r.machineStateSubtype();
        if (subtype == 4 || r.kind == Response.Kind.SLOT_FAULT) {
            motorSlot = -1;
            if (active() && (slot <= 0 || slot == current.slot)) finish(State.UNAVAILABLE, now);
            else if (current == null || current.state != State.UNAVAILABLE || now - current.at > 1500)
                start(slot, null, State.UNAVAILABLE, now);
            return;
        }
        if (subtype == 20) {
            motorSlot = r.field(2) != null && r.field(2).matches("[0-9]{1,3}") ? Integer.parseInt(r.field(2)) : -1;
            motorAt = now;
            if (active() && motorSlot == current.slot && current.state == State.SELECTED)
                finish(State.DISPENSING, now);
            return;
        }
        if (r.kind == Response.Kind.REFUND || r.kind == Response.Kind.BOARD_TIMEOUT) {
            close(now);
            return;
        }
        if (r.kind != Response.Kind.SELECTED && r.kind != Response.Kind.CANCEL_PAYMENT
                && r.kind != Response.Kind.CASH_RESULT) return;
        BigDecimal price = price(r.kind == Response.Kind.CANCEL_PAYMENT ? r.field(2) : r.price());
        if (slot < 1 || slot > 999 || price == null) { close(now); return; }
        if (r.kind == Response.Kind.SELECTED) {
            motorSlot = -1;
            if (!active() || !matches(slot, price)) start(slot, price, State.SELECTED, now);
        } else if (r.kind == Response.Kind.CANCEL_PAYMENT) {
            // On this board RX28 follows RX38/20 before RX6, including successful sales.
            if (current == null && motorSlot == slot) start(slot, price, State.DISPENSING, now);
            else if (active() && !matches(slot, price)) close(now);
            motorSlot = -1;
        } else {
            motorSlot = -1;
            if (!active()) {
                if (!matches(slot, price)) start(slot, price, State.REVIEW, now);
                return;
            }
            if (!matches(slot, price) || r.frame.fields.size() != 4) { close(now); return; }
            if ("1".equals(r.field(3)) && current.state == State.DISPENSING)
                finish(State.SOLD, now);
            else finish("0".equals(r.field(3)) ? State.FAILED : State.REVIEW, now);
        }
    }
}
