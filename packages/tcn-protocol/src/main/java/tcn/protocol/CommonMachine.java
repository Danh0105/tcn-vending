package tcn.protocol;

import java.math.BigDecimal;

/** Known Common transports. Never probe unknown device nodes. */
public final class CommonMachine {
    public static final int MAX_SLOTS = 999;
    public final int port;
    public final String path;
    private String firmware;
    private String boardId;
    private int count;
    private boolean conflict;

    public CommonMachine(String model) {
        port = "INBOX310".equalsIgnoreCase(model) ? 1 :
                "rk3399_mid_zj".equalsIgnoreCase(model) ? 2 : 0;
        path = port == 1 ? "/dev/ttymxc1" : port == 2 ? "/dev/ttysWK2" : "";
    }
    public void observe(Response r) {
        if (r.kind == Response.Kind.VERIFY && r.frame.fields.size() == 3 &&
                r.field(1).matches("[1-9][0-9]{0,2}") && r.field(2).matches("[0-9]{1,3}")) {
            int n = Integer.parseInt(r.field(1));
            if (count != 0 && count != n) conflict = true;
            count = n;
        } else if (r.kind == Response.Kind.MACHINE_INFO && r.frame.fields.size() == 4 &&
                r.field(2).matches("[0-9]{5}[.][0-9]{1,4}")) {
            if (firmware != null && (!firmware.equals(r.field(2)) || !boardId.equals(r.field(3)))) conflict = true;
            firmware = r.field(2);
            boardId = r.field(3);
        } else if (r.kind == Response.Kind.SLOT_INFO && count > 0 && r.slot() > count) {
            conflict = true;
        }
    }
    public boolean ready() { return port != 0 && count > 0 && firmware != null && !conflict; }
    public boolean conflict() { return conflict; }
    public int slots() { return count; }
    public String firmware() { return firmware; }
    public String boardId() { return boardId; }
    public String preferenceKey() {
        if (!ready()) throw new IllegalStateException("Board not identified");
        return port + "/" + firmware + "/" + count + "/" + boardId;
    }
    public boolean supported() {
        return ready() && ((port == 1 && "17111.8".equals(firmware)) ||
                (port == 2 && "16055.61".equals(firmware)));
    }
    public int defaultUnit() { return port == 1 && supported() && count == 49 ? 500 : 0; }
    // All live prices are represented in hundredths, without floating-point rounding.
    public static int encode(String raw) {
        if (raw == null || !raw.matches("[0-9]{1,7}([.][0-9]{1,2})?")) return -1;
        return new BigDecimal(raw).movePointRight(2).intValueExact();
    }
    public static BigDecimal decode(int amount) {
        if (amount < 0) throw new IllegalArgumentException("Negative price");
        return BigDecimal.valueOf(amount,2).stripTrailingZeros();
    }
    public static Long dong(BigDecimal amount, int unit) {
        if (amount == null || unit < 1 || unit > 1000000) return null;
        try { return amount.multiply(BigDecimal.valueOf(unit)).longValueExact(); }
        catch (ArithmeticException inexact) { return null; }
    }
}
