package tcn.protocol;

import java.math.BigDecimal;

/** Run under the same monitor as BoardPrices. No payout is ever replayed. */
public final class ManualRefund {
    public enum Action { NONE, QUERY, CANCEL, CLEAR }
    private enum State { IDLE, QUEUED, CHECK, ARMED, WAIT, VERIFY, REVIEW, CLEAR }
    private State state = State.IDLE;
    private BigDecimal expected, returned = BigDecimal.ZERO;
    private long due, limit, refresh, messageUntil;
    private String result = "";

    public ManualRefund(boolean interrupted, long now) {
        if (interrupted) {
            state = State.REVIEW;
            due = now + 35000;
        }
    }
    public boolean blocked() { return state != State.IDLE; }
    public boolean request(BigDecimal amount, long now) {
        if (blocked() || amount == null || amount.signum() <= 0) return false;
        expected = amount;
        returned = BigDecimal.ZERO;
        state = State.QUEUED;
        limit = now + 5000;
        return true;
    }
    private void finish(String message, long now) {
        state = State.IDLE;
        result = message;
        messageUntil = now + 9000;
        refresh = now + 20000;
    }
    public void fault(long now) {
        if (state == State.QUEUED || state == State.CHECK || state == State.ARMED)
            finish("Chưa gửi hoàn tiền • Kiểm tra lại số dư",now);
        else if (blocked()) {
            state = State.REVIEW;
            due = now + 10000;
        }
    }
    public String message(long now) {
        switch (state) {
            case IDLE: return now < messageUntil ? result : "";
            case QUEUED: case CHECK: case ARMED: return "Đang kiểm tra số dư trước khi hoàn";
            case REVIEW: return "Chưa xác minh được tiền trả • Không bấm lại, liên hệ nhân viên";
            default: return "Đang hoàn tiền • Chờ tại cửa trả tiền, không bấm thêm";
        }
    }
    public void receive(Response r,long now) {
        if (!blocked()) {
            if (r.kind == Response.Kind.BILL_INPUT || r.kind == Response.Kind.COIN_INPUT ||
                    r.kind == Response.Kind.SELECTED) messageUntil = 0;
            if (r.keyArg1()==11 || r.machineStateSubtype()==5) {
                expected = null;
                state = State.WAIT;
                due = now + 35000;
            }
            return;
        }
        CashPaymentAdapter.Observation o = CashPaymentAdapter.decode(r);
        if (state == State.CHECK || state == State.ARMED || state == State.QUEUED) {
            if (state == State.CHECK && r.kind == Response.Kind.BALANCE && o != null &&
                    now < limit && expected.compareTo(o.balance)==0) {
                state = State.ARMED;
                due = now + 250;
                limit = now + 1500;
            } else if (r.kind != Response.Kind.SLOT_INFO && r.kind != Response.Kind.CONFIG_INFO &&
                    !same(CashDisplay.statusBalance(r))) {
                fault(now);
                if (r.keyArg1()==11 || r.machineStateSubtype()==5) receive(r,now);
            }
            return;
        }
        if (state == State.WAIT && (r.kind == Response.Kind.BILL_CHANGE || r.kind == Response.Kind.COIN_CHANGE) && o != null) {
            returned = returned.add(o.amount);
            if (o.balance.signum()==0) due = now + 1000;
        }
        if (state == State.VERIFY && r.kind == Response.Kind.BALANCE) {
            if (o != null && o.balance.signum()==0 && now < limit) state = State.CLEAR;
            else fault(now);
        } else if (state == State.CLEAR && (r.kind == Response.Kind.BILL_INPUT ||
                r.kind == Response.Kind.COIN_INPUT || r.kind == Response.Kind.SELECTED)) fault(now);
    }
    private boolean same(BigDecimal b) { return expected != null && b != null && expected.compareTo(b)==0; }
    public Action tick(long now, boolean free) {
        switch (state) {
            case IDLE:
                if (free && now >= refresh) {
                    refresh = now + 20000;
                    return Action.QUERY;
                }
                break;
            case QUEUED: case CHECK: case ARMED:
                if (now >= limit) fault(now);
                else if (state == State.QUEUED && free) {
                    state = State.CHECK;
                    return Action.QUERY;
                } else if (state == State.ARMED && now >= due && free) {
                    state = State.WAIT;
                    due = now + 35000;
                    return Action.CANCEL;
                }
                break;
            case WAIT: case REVIEW:
                if (now >= due) {
                    state = State.VERIFY;
                    limit = now + 5000;
                    return Action.QUERY;
                }
                break;
            case VERIFY:
                if (now >= limit) fault(now);
                break;
            case CLEAR: return Action.CLEAR;
        }
        return Action.NONE;
    }
    public void cleared(long now) {
        if (state != State.CLEAR) return;
        finish(same(returned) ? "Bo báo đã hoàn tiền • Vui lòng nhận tiền" :
                "Số dư về 0 • Vui lòng kiểm tra tiền thực nhận",now);
    }
}
