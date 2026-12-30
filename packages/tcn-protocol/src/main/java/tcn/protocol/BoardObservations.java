package tcn.protocol;

import java.math.BigDecimal;
import java.util.Arrays;

/** A read-only mirror of validated UART frames. No product seed or local inventory is accepted. */
public final class BoardObservations {
    private final CommonMachine machine;
    private final CashDisplay cash = new CashDisplay();
    private final int[] stocks = new int[1000], works = new int[1000];
    private final long[] seen = new long[1000];
    private long lastRx = -1, balanceAt = -1;
    private BigDecimal balance;
    public BoardObservations(String model) {
        machine = new CommonMachine(model);
        Arrays.fill(stocks, -1);
        Arrays.fill(works, -1);
        Arrays.fill(seen, -1);
    }
    public synchronized void receive(Response r, long now) {
        if (r.kind == Response.Kind.UNKNOWN) return;
        lastRx = now;
        machine.observe(r);
        if (cash.observe(r, now) && cash.balance(now) != null &&
                cash.event() != CashDisplay.Event.SOLD && cash.event() != CashDisplay.Event.FAILED &&
                cash.event() != CashDisplay.Event.UNAVAILABLE) {
            balance = cash.balance(now);
            balanceAt = now;
        }
        if (r.kind == Response.Kind.SLOT_INFO && "2".equals(r.field(1)) && r.frame.fields.size() >= 11 &&
                r.slot() >= 1 && r.slot() <= 999 && r.field(5).matches("[0-9]{1,9}") &&
                r.field(6).matches("[0-9]{1,3}")) {
            stocks[r.slot()] = Integer.parseInt(r.field(5));
            works[r.slot()] = Integer.parseInt(r.field(6));
            seen[r.slot()] = now;
        }
    }
    public synchronized Snapshot snapshot() {
        return new Snapshot(machine.ready(), machine.conflict(), machine.firmware(), machine.boardId(),
                machine.slots(), machine.path, lastRx, balance, balanceAt, stocks.clone(), works.clone(), seen.clone());
    }
    public static final class Snapshot {
        public final boolean identified, conflict;
        public final String firmware, boardId, uart;
        public final int slotCount;
        public final long lastRx, balanceAt;
        public final BigDecimal balance;
        public final int[] stocks, works;
        public final long[] inventoryAt;
        private Snapshot(boolean identified, boolean conflict, String firmware, String boardId, int slots,
                String uart, long lastRx, BigDecimal balance, long balanceAt, int[] stocks, int[] works, long[] seen) {
            this.identified=identified; this.conflict=conflict; this.firmware=firmware; this.boardId=boardId;
            slotCount=slots; this.uart=uart; this.lastRx=lastRx; this.balance=balance; this.balanceAt=balanceAt;
            this.stocks=stocks; this.works=works; inventoryAt=seen;
        }
    }
}
