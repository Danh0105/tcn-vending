package tcn.protocol;

import java.math.BigDecimal;

public final class CheckoutRules {
    private CheckoutRules() {}
    public static long money(Object value) {
        if (value==null) throw new IllegalArgumentException("Missing amount");
        long amount=new BigDecimal(value.toString()).longValueExact();
        if (amount<0 || amount>1000000000000L) throw new IllegalArgumentException("Amount out of range");
        return amount;
    }
    public static boolean studentPaid(String action,String paymentStatus) {
        return "WAITING_FOR_PREPARATION".equals(action) && "PAID".equals(paymentStatus);
    }
    public static boolean debitPaid(String status) { return "SUCCESS".equals(status); }
    public static boolean uuid(String value) {
        return value!=null && value.matches("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}");
    }
}
