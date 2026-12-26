package tcn.protocol;

import java.math.BigDecimal;

/** UI observations only. Never use this balance to authorize a vend or post revenue. */
public final class CashDisplay {
    public enum Event { BALANCE, INCREASE, DECREASE, NOTE, CHANGE, SOLD, FAILED, UNAVAILABLE }
    private BigDecimal balance;
    private long balanceAt;
    private Event event;
    private int slot;
    private BigDecimal amount;

    public static BigDecimal statusBalance(Response r) {
        if (r.kind != Response.Kind.MACHINE_STATE || !"1".equals(r.field(1))
                || r.frame.fields.size() != 5 || !r.field(2).matches("[0-9]{1,15}(\\.[0-9]{1,2})?")) return null;
        return new BigDecimal(r.field(2));
    }

    public BigDecimal balance(long now) {
        return balance != null && now >= balanceAt && now - balanceAt <= 30000 ? balance : null;
    }

    public Event event() { return event; }
    public int slot() { return slot; }
    public BigDecimal amount() { return amount; }

    public boolean observe(Response r, long now) {
        if (r.machineStateSubtype() == 4) {
            event = Event.UNAVAILABLE;
            slot = -1;
            amount = null;
            return true;
        }
        if (r.kind == Response.Kind.CASH_RESULT) {
            if (r.vendResult() == Response.VendResult.UNKNOWN) return false;
            event = r.vendResult() == Response.VendResult.SUCCESS ? Event.SOLD : Event.FAILED;
            slot = r.slot();
            amount = new BigDecimal(r.price());
            return true;
        }
        CashPaymentAdapter.Observation o = CashPaymentAdapter.decode(r);
        BigDecimal next = o == null ? statusBalance(r) : o.balance;
        if (next == null || now < balanceAt) return false;
        BigDecimal previous = balance(now);
        balance = next;
        balanceAt = now;
        slot = -1;
        amount = null;
        if (r.kind == Response.Kind.BILL_INPUT || r.kind == Response.Kind.COIN_INPUT) {
            amount = o.amount;
            event = Event.NOTE;
        } else if (r.kind == Response.Kind.BILL_CHANGE || r.kind == Response.Kind.COIN_CHANGE) {
            amount = o.amount;
            event = Event.CHANGE;
        } else if (previous != null && previous.compareTo(next) != 0) {
            amount = next.subtract(previous).abs();
            event = next.compareTo(previous) > 0 ? Event.INCREASE : Event.DECREASE;
        } else event = Event.BALANCE;
        return true;
    }
}
