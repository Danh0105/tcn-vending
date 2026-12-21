package tcn.protocol;

import java.math.BigDecimal;

/** Decodes stock Common telemetry. Common does not supply a durable note identity. */
public final class CashPaymentAdapter {
    public static final class Observation {
        public final Response.Kind kind;
        public final BigDecimal amount;
        public final BigDecimal balance;
        public final Response response;

        private Observation(Response response, BigDecimal amount, BigDecimal balance) {
            this.kind = response.kind;
            this.response = response;
            this.amount = amount;
            this.balance = balance;
        }
    }

    private CashPaymentAdapter() {}

    public static Observation decode(Response response) {
        switch (response.kind) {
            case BILL_INPUT: case COIN_INPUT: case BILL_CHANGE: case COIN_CHANGE:
                if ((response.kind == Response.Kind.BILL_INPUT || response.kind == Response.Kind.COIN_INPUT)
                        && response.frame.fields.size() != 3) return null;
                BigDecimal amount = money(response.field(1));
                BigDecimal balance = money(response.field(2));
                return amount == null || balance == null ? null : new Observation(response, amount, balance);
            case BALANCE:
                return response.frame.fields.size() == 2 ? snapshot(response, 1) : null;
            case BILL_INFO: case COIN_INFO:
                return CommonCashResponse.decode(response) == null ? null : new Observation(response, null, null);
            case CASH_RESULT:
                return new Observation(response, null, null);
            default:
                return null;
        }
    }

    private static Observation snapshot(Response response, int field) {
        BigDecimal balance = money(response.field(field));
        return balance == null ? null : new Observation(response, null, balance);
    }

    private static BigDecimal money(String value) {
        return value != null && value.matches("[0-9]{1,15}(\\.[0-9]{1,2})?") ? new BigDecimal(value) : null;
    }
}
