package tcn.protocol;

import java.math.BigDecimal;

/** One local Cancel-key experiment on .94, limited to a newly observed 5-unit note. */
public final class CancelTrial {
    public enum Stage { START, ZERO, READY, NOTE, CHECK, ARMED, SENT, CHECK_END, RETURNED, STOP }
    public enum Action { NONE, QUERY, CANCEL }
    private Stage stage = Stage.START;
    private long due, expires;
    private boolean change;
    private BigDecimal balance;
    private final BigDecimal five = BigDecimal.valueOf(5);
    public Stage stage() { return stage; }
    public BigDecimal balance() { return balance; }
    public void stop() { stage = Stage.STOP; }

    public Action tick(long now, boolean pressed) {
        if ((stage == Stage.ZERO || stage == Stage.CHECK || stage == Stage.CHECK_END ||
                stage == Stage.NOTE || stage == Stage.ARMED) && now >= expires) stop();
        if (stage == Stage.START || (stage == Stage.NOTE && pressed) ||
                (stage == Stage.SENT && now >= due)) {
            stage = stage == Stage.START ? Stage.ZERO : stage == Stage.NOTE ? Stage.CHECK : Stage.CHECK_END;
            expires = now + 5000;
            return Action.QUERY;
        }
        if (stage == Stage.ARMED && now >= due) {
            stage = Stage.SENT;
            due = now + 35000;
            return Action.CANCEL;
        }
        return Action.NONE;
    }
    public void receive(Response r, long now) {
        CashPaymentAdapter.Observation o = CashPaymentAdapter.decode(r);
        BigDecimal b = o == null ? CashDisplay.statusBalance(r) : o.balance;
        if (b != null) balance = b;
        if (stage == Stage.RETURNED && b != null && b.signum()!=0) stop();
        if (stage == Stage.STOP || stage == Stage.RETURNED) return;
        if (stage == Stage.SENT || stage == Stage.CHECK_END) {
            if (r.kind == Response.Kind.BILL_CHANGE && o != null && five.compareTo(o.amount)==0 &&
                    b.signum()==0) {
                change = true;
                if (stage == Stage.SENT) due = now + 1000;
            }
            if (stage == Stage.CHECK_END && r.kind == Response.Kind.BALANCE)
                stage = change && b != null && b.signum()==0 ? Stage.RETURNED : Stage.STOP;
            return;
        }
        if (r.kind == Response.Kind.BILL_INPUT) {
            if (stage != Stage.READY || o == null || five.compareTo(o.amount)!=0 || five.compareTo(b)!=0) {
                stop();
                return;
            }
            stage = Stage.NOTE;
            expires = now + 120000;
            return;
        }
        if (r.kind == Response.Kind.BALANCE) {
            if (stage == Stage.ZERO && b != null && b.signum()==0 && now < expires) stage = Stage.READY;
            else if (stage == Stage.CHECK && b != null && five.compareTo(b)==0 && now < expires) {
                stage = Stage.ARMED;
                due = now + 250;
                expires = now + 1500;
            } else stop();
            return;
        }
        if (r.kind == Response.Kind.MACHINE_STATE && r.machineStateSubtype()==1) {
            boolean deposited = stage == Stage.NOTE || stage == Stage.CHECK || stage == Stage.ARMED;
            if (b == null || (deposited ? five.compareTo(b)!=0 : b.signum()!=0)) stop();
            return;
        }
        if (r.kind == Response.Kind.MACHINE_STATE && (r.machineStateSubtype()==14 ||
                r.machineStateSubtype()==17 || r.machineStateSubtype()==18)) return;
        if (r.kind != Response.Kind.SLOT_INFO) stop();
    }
}
