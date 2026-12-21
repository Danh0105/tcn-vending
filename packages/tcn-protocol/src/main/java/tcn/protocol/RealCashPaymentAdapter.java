package tcn.protocol;

import java.math.BigDecimal;
import java.util.UUID;

/** Read-only reconciliation for an already-owned Common stream. */
public final class RealCashPaymentAdapter {
    public static final long FRESHNESS_MS = 30_000;
    public static final class Snapshot {
        public final CashDeviceState state;
        public final BigDecimal balance;
        public final BigDecimal lastDenomination;
        public final boolean reviewRequired;
        public final String sessionId;
        public final long balanceAt;
        public final long lastObservedAt;
        public final boolean balanceFresh;
        public final boolean balanceConflict;

        private Snapshot(BigDecimal balance, BigDecimal denomination, boolean reviewRequired,
                         String sessionId, long balanceAt, long lastObservedAt, long now, boolean conflict) {
            this.balanceConflict = conflict;
            this.balanceFresh = !conflict && balance != null && balanceAt > 0 && now >= balanceAt
                    && now - balanceAt <= FRESHNESS_MS;
            this.state = balanceFresh && balance.signum() > 0
                    ? CashDeviceState.CREDIT_AVAILABLE : CashDeviceState.UNKNOWN;
            this.balance = balance;
            this.lastDenomination = denomination;
            this.reviewRequired = reviewRequired;
            this.sessionId = sessionId;
            this.balanceAt = balanceAt;
            this.lastObservedAt = lastObservedAt;
        }
    }

    private BigDecimal balance;
    private BigDecimal denomination;
    private boolean review;
    private boolean conflict;
    private final String sessionId = UUID.randomUUID().toString();
    private long balanceAt, lastObservedAt, denominationAt;

    public Snapshot observe(CashPaymentAdapter.Observation event) {
        return observe(event, System.currentTimeMillis());
    }

    public synchronized Snapshot observe(CashPaymentAdapter.Observation event, long observedAt) {
        if (event == null || observedAt <= 0) return snapshot();
        lastObservedAt = Math.max(lastObservedAt, observedAt);
        if (event.balance != null && observedAt >= balanceAt) {
            if (observedAt == balanceAt && balance.compareTo(event.balance) != 0) {
                review = true;
                conflict = true;
            } else {
                if (observedAt > balanceAt) conflict = false;
                balance = event.balance;
                balanceAt = observedAt;
            }
        }
        if (event.kind == Response.Kind.BILL_INPUT && observedAt > denominationAt) {
            denomination = event.amount;
            denominationAt = observedAt;
        }
        if (event.kind == Response.Kind.BILL_INPUT || event.kind == Response.Kind.BILL_CHANGE
                || event.kind == Response.Kind.CASH_RESULT) review = true;
        return snapshot();
    }

    public Snapshot snapshot() {
        return snapshot(System.currentTimeMillis());
    }

    public synchronized Snapshot snapshot(long now) {
        return new Snapshot(balance, denomination, review, sessionId, balanceAt, lastObservedAt, now, conflict);
    }
}
