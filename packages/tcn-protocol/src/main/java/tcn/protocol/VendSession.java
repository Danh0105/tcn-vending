package tcn.protocol;

import java.util.HashSet;
import java.util.Set;

/** Single-owner state machine. All timestamps use the same monotonic millisecond clock. */
public final class VendSession {
    public enum State { IDLE, SELECTING, SELECTED, VENDING, SUCCESS, FAILED, TIMEOUT, UNKNOWN }

    private final long selectionTimeoutMs;
    private final long vendTimeoutMs;
    private final Set<String> usedOrders = new HashSet<String>();
    private final Set<Integer> usedSlots = new HashSet<Integer>();
    private State state = State.IDLE;
    private int slot;
    private String price;
    private long startedAt;
    private boolean unavailable;

    public boolean unavailable() { return unavailable; }

    public VendSession(long selectionTimeoutMs, long vendTimeoutMs) {
        if (selectionTimeoutMs <= 0 || vendTimeoutMs <= 0) {
            throw new IllegalArgumentException("Timeouts must be positive");
        }
        this.selectionTimeoutMs = selectionTimeoutMs;
        this.vendTimeoutMs = vendTimeoutMs;
    }

    public State state() {
        return state;
    }

    public Frame begin(String orderId, int requestedSlot, String requestedPrice,
                       Commands.SelectionFormat format, long nowMs) {
        if (state != State.IDLE || usedOrders.contains(orderId) || usedSlots.contains(requestedSlot)) {
            throw new IllegalStateException("Active, duplicate, or previously vended slot in this session");
        }
        if (orderId == null || orderId.trim().isEmpty() || !Commands.validPrice(requestedPrice)) {
            throw new IllegalArgumentException("An order ID and Common price are required");
        }
        Frame command = Commands.select(requestedSlot, format);
        unavailable = false;
        usedOrders.add(orderId);
        slot = requestedSlot;
        price = requestedPrice;
        state = State.SELECTING;
        startedAt = nowMs;
        return command;
    }

    public Frame vendSelected(long nowMs) {
        tick(nowMs);
        if (state != State.SELECTED) {
            throw new IllegalStateException("A current matching response 27 is required");
        }
        Frame command = Commands.remoteVend(price, slot);
        usedSlots.add(slot);
        state = State.VENDING;
        startedAt = nowMs;
        return command;
    }

    public void receive(Response response, long nowMs) {
        tick(nowMs);
        if (response.machineStateSubtype() == 4 && (state == State.SELECTING || state == State.SELECTED
                || state == State.VENDING)) {
            unavailable = true;
            state = State.UNKNOWN;
            return;
        }
        if (state == State.SELECTING && response.kind == Response.Kind.SELECTED
                && response.slot() == slot && Commands.validPrice(response.price())) {
            state = State.SELECTED;
            return;
        }
        if (state == State.SELECTING || state == State.SELECTED || state == State.VENDING) {
            if (invalidatesSelection(response)) {
                state = State.UNKNOWN;
                return;
            }
        }
        if (state != State.VENDING || response.slot() != slot
                || (response.kind != Response.Kind.REMOTE_RESULT
                    && response.kind != Response.Kind.OTHER_PAYMENT_RESULT)) {
            return;
        }
        if (Commands.validPrice(response.price()) && !Commands.samePrice(price, response.price())) {
            return;
        }
        switch (response.vendResult()) {
            case SUCCESS: state = State.SUCCESS; break;
            case FAILED: state = State.FAILED; break;
            default: state = State.UNKNOWN;
        }
    }

    private boolean invalidatesSelection(Response response) {
        switch (response.kind) {
            case SELECTED:
                return response.slot() > 0 && response.slot() != slot && state != State.SELECTING;
            case CANCEL_PAYMENT:
                return response.slot() == slot;
            case DOOR:
                return response.field(1) != null && !"C".equals(response.field(1));
            case OPERATION_PROHIBITED:
                return "H".equals(response.field(1));
            case MACHINE_STATE:
                int subtype = response.machineStateSubtype();
                return subtype == 15 || subtype == 1 || subtype == 4;
            default:
                return false;
        }
    }

    public void tick(long nowMs) {
        long elapsed = nowMs - startedAt;
        if (((state == State.SELECTING || state == State.SELECTED) && elapsed >= selectionTimeoutMs)
                || (state == State.VENDING && elapsed >= vendTimeoutMs)) {
            state = State.TIMEOUT;
        }
    }

    public void transportLost() {
        if (state == State.SELECTING || state == State.SELECTED || state == State.VENDING) {
            state = State.UNKNOWN;
        }
    }

    public void clearResolved() {
        if (state != State.SUCCESS && state != State.FAILED) {
            throw new IllegalStateException("Session has no resolved vend to clear");
        }
        state = State.IDLE;
    }
}
