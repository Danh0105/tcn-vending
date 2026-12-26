package tcn.protocol;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Arrays;

/** One Common session, owned by the serial worker. No motor or refund commands. */
public final class CashAcceptanceSession {
    public interface Port {
        long nowMs();
        void write(Frame frame) throws IOException;
        int read(byte[] buffer, int timeoutMs) throws IOException;
        void observed(Response response);
        void ready(long limitVnd);
        void log(String message);
    }

    public enum End { PAID, CHECKED, STOPPED, BOARD_SELECTION, TIMEOUT, BALANCE_PENDING, LIMIT, CONFIG, IO, REVIEW }
    private enum Mode { STANDARD, VERIFY_OFF, INSPECT }

    private final Port port;
    private final StreamingParser parser = new StreamingParser();
    private final byte[] buffer = new byte[256];
    private final BigDecimal unit;
    private volatile boolean cancelled;
    private boolean accepting, started, disarmed, uncertain;
    // MB_DIAG_V1. No new transmit path in normal checkout.
    private boolean inspecting;
    private int info22, info23;
    private boolean watchSelection, boardSelection;
    private boolean verifyingOff, conflictingInputState;
    private long amount, limit;
    private int bills;
    private String before, after;
    private End end = End.CONFIG;

    public CashAcceptanceSession(Port port, BigDecimal vndPerUnit) {
        if (vndPerUnit == null || vndPerUnit.signum() <= 0) throw new IllegalArgumentException("scale");
        this.port = port;
        unit = vndPerUnit;
    }

    public void cancel() { cancelled = true; }
    public boolean cancelled() { return cancelled; }
    public boolean disarmed() { return disarmed; }
    public long amountVnd() { return amount; }
    public long limitVnd() { return limit; }
    public End end() { return end; }
    public boolean canVend() { return end == End.PAID && disarmed && !cancelled && !uncertain && !boardSelection; }
    public String diagnostics() {
        return "RX2=" + bills + " O68=" + limit + " O63/64=" + (before == null ? "?" : before)
                + (after == null ? "" : " -> " + after) + " invalid=" + parser.rejectedFrames();
    }

    public void run(long price, long timeoutMs) {
        run(price, timeoutMs, Mode.STANDARD);
    }

    /** CBA9 trial. Keep the 0.2.7 enable writes, but never discard queued money or skip balance checks. */
    public void runFromVerifiedOff(long price, long timeoutMs) {
        run(price, timeoutMs, Mode.VERIFY_OFF);
    }

    /** Operator check. Only inhibit writes, never enable, modify escrow or clear a fault. */
    public void disableAndInspect() {
        run(0, 0, Mode.INSPECT);
    }

    private void run(long price, long timeoutMs, Mode mode) {
        boolean checkOnly = mode == Mode.INSPECT;
        inspecting = checkOnly;
        if (!checkOnly && (price <= 0 || timeoutMs <= 0)) throw new IllegalArgumentException("invalid session");
        if (started) throw new IllegalStateException("already used");
        started = true;
        watchSelection = !checkOnly;
        verifyingOff = mode == Mode.VERIFY_OFF;
        try {
            if (verifyingOff) {
                port.log("CBA9 trial: verify both inputs off before 0.2.7 enable sequence");
                // Only skip the initial inhibit writes. Leave disarmed false so finally
                // still inhibits both inputs on every exit, even a failed precheck.
                if (!"0".equals(query(Commands.Query.BILL_TYPE_ENABLE))
                        || startBlocked()
                        || !"0".equals(query(Commands.Query.COIN_TYPE_ENABLE))
                        || startBlocked()) {
                    port.log("CBA9 trial: precheck failed, inhibiting both inputs");
                    return;
                }
            } else if (!disable()) return;
            if (cancelled || boardSelection) return;
            String balance = exchange(Commands.query(Commands.Query.BALANCE), Response.Kind.BALANCE, 0);
            if (balance == null) return;
            boolean pending = new BigDecimal(balance).signum() != 0 || uncertain;
            if (pending && !checkOnly) {
                end = End.BALANCE_PENDING;
                return;
            }
            String max = query(Commands.Query.MAX_ACCEPT_MONEY);
            if (max == null) return;
            limit = vnd(new BigDecimal(max));
            if (checkOnly) {
                // Existing INSPECT has already inhibited both inputs and read G and O68.
                if (pending || cancelled) { end = pending ? End.BALANCE_PENDING : End.STOPPED; return; }
                boolean complete = true;
                String e63 = null, e64 = null;
                for (Commands.Query q : new Commands.Query[] {
                        Commands.Query.PAYMENT_COMMUNICATION_ERROR, Commands.Query.PAYMENT_ERROR_CODE,
                        Commands.Query.BILL_ESCROW, Commands.Query.LOW_CHANGE_DISABLE_BILL,
                        Commands.Query.COIN_CHECK_ERROR, Commands.Query.BILL_CHECK_ERROR }) {
                    if (cancelled || uncertain) return;
                    String v = query(q);
                    if (v == null) { complete = false; port.log("MB O" + q.parameter + " UNKNOWN"); }
                    if (q.parameter == 63) e63 = v;
                    if (q.parameter == 64) e64 = v;
                    if (v != null && (q.parameter == 63 || q.parameter == 64)) {
                        long number = Long.parseLong(v);
                        port.log("MB parameter " + q.parameter + " " + (number <= 0xffffffffL
                                ? String.format(java.util.Locale.US, "0x%08X", number) : "outside uint32"));
                    }
                }
                before = e63 + "/" + e64;
                if (cancelled || uncertain) return;
                info22 = info23 = 0;
                port.write(Commands.query(Commands.Query.PAYMENT_INFO));
                long until = port.nowMs() + 3000L;
                while (!cancelled && !uncertain && port.nowMs() < until) receive(until, null, 0);
                port.log("MB B window RX22=" + info22 + " RX23=" + info23 + " counts only");
                end = complete && info22 > 0 && info23 > 0 && parser.rejectedFrames() == 0
                        && !parser.hasPartialFrame() ? End.CHECKED : End.CONFIG;
                return;
            }
            if (limit <= 0 || price > limit) { end = End.LIMIT; return; }
            before = errors();
            if (startBlocked() || !set(Commands.setBillEscrowEnable(false), Commands.Query.BILL_ESCROW, false)
                    || startBlocked()) return;
            disarmed = false;
            if (!confirmCoinOff() || startBlocked()) return;
            verifyingOff = false;
            // Preserve every input frame, including credit in the same read as the enable ACK.
            accepting = true;
            if (!set(Commands.setBillTypeEnable(true), Commands.Query.BILL_TYPE_ENABLE, true)
                    || cancelled || uncertain || boardSelection) return;
            if (!confirmCoinOff() || cancelled || uncertain || boardSelection) return;
            port.log("TCN_PAPER_ONLY_V1 P65=on O66=0");
            if (!cancelled && !uncertain && !boardSelection && amount < price) port.ready(limit);
            long deadline = port.nowMs() + timeoutMs;
            while (!cancelled && !uncertain && !boardSelection && amount < price && port.nowMs() < deadline) {
                receive(deadline, null, 0);
            }
            // Overpayment still vends; the caller records the excess as change owed to the customer.
            end = cancelled ? End.STOPPED : uncertain ? End.REVIEW
                    : amount >= price ? End.PAID : End.TIMEOUT;
        } catch (IOException error) {
            port.log("Cash I/O: " + error.getMessage());
            end = End.IO;
        } finally {
            accepting = false;
            verifyingOff = false;
            if (!disarmed) disable();
            if (cancelled) end = End.STOPPED;
            if (boardSelection) end = End.BOARD_SELECTION;
            if (!checkOnly && disarmed && before != null && end != End.PAID) {
                try {
                    after = errors();
                    // A post-stop balance is evidence for reconciliation only. Never trigger delivery from it.
                    if (amount == 0 && (end == End.TIMEOUT || end == End.STOPPED || boardSelection)) {
                        String remaining = exchange(Commands.query(Commands.Query.BALANCE), Response.Kind.BALANCE, 0);
                        if (remaining != null) amount = Math.max(amount, vnd(new BigDecimal(remaining)));
                    }
                } catch (IOException error) { port.log("Diagnostic read failed"); }
            }
            if ((uncertain && end != End.BALANCE_PENDING) || (amount > 0 && (!disarmed || end != End.PAID))) end = End.REVIEW;
            port.log("Cash end=" + end + " disabled=" + disarmed + " " + diagnostics());
        }
    }

    private boolean confirmCoinOff() throws IOException {
        if ("0".equals(query(Commands.Query.COIN_TYPE_ENABLE))) return true;
        port.log("Paper only: O66 off not confirmed, stopping");
        return false;
    }

    private boolean startBlocked() {
        return cancelled || uncertain || boardSelection || (verifyingOff
                && (conflictingInputState || parser.rejectedFrames() != 0 || parser.hasPartialFrame()));
    }

    private boolean disable() {
        // Both writes must be attempted even when one fails or its ACK times out.
        boolean paper = false, coin = false;
        try { paper = set(Commands.setBillTypeEnable(false), Commands.Query.BILL_TYPE_ENABLE, false); }
        catch (IOException e) { port.log("Bill disable failed: " + e.getMessage()); }
        try { coin = set(Commands.setCoinTypeEnable(false), Commands.Query.COIN_TYPE_ENABLE, false); }
        catch (IOException e) { port.log("Coin disable failed: " + e.getMessage()); }
        disarmed = paper && coin;
        return disarmed;
    }

    private boolean set(Frame frame, Commands.Query parameter, boolean on) throws IOException {
        String ack = exchange(frame, Response.Kind.CONFIG_OK, parameter.parameter);
        String value = query(parameter);
        return ack != null && (on ? "1" : "0").equals(value);
    }

    private String errors() throws IOException {
        return query(Commands.Query.PAYMENT_COMMUNICATION_ERROR) + "/" + query(Commands.Query.PAYMENT_ERROR_CODE);
    }

    private String query(Commands.Query parameter) throws IOException {
        return exchange(Commands.query(parameter), Response.Kind.CONFIG_INFO, parameter.parameter);
    }

    private String exchange(Frame command, Response.Kind expected, int id) throws IOException {
        port.write(command);
        long deadline = port.nowMs() + 1500;
        while (port.nowMs() < deadline) {
            String result = receive(deadline, expected, id);
            if (result != null) return result;
        }
        port.log("Timeout " + expected + " id=" + id);
        return null;
    }

    private long vnd(BigDecimal raw) {
        try { return raw.multiply(unit).longValueExact(); }
        catch (ArithmeticException invalid) { uncertain = true; return -1; }
    }

    private String receive(long deadline, Response.Kind expected, int id) throws IOException {
        int count = port.read(buffer, (int)Math.max(1, Math.min(150, deadline - port.nowMs())));
        if (count <= 0) return null;
        String match = null;
        long rejected = parser.rejectedFrames();
        for (Frame frame : parser.feed(Arrays.copyOf(buffer, count))) {
            if (inspecting && !frame.fields.isEmpty()) {
                String code = String.valueOf(frame.fields.get(0));
                if ("22".equals(code)) info22++;
                if ("23".equals(code)) info23++;
                if ("22".equals(code) || "23".equals(code) || "35".equals(code))
                    port.log("MB RX" + code + " fields=" + frame.fields.size());
            }
            Response r = Response.decode(frame);
            // A later zero in the same read must not hide an unexpected enabled input.
            if (verifyingOff && r.kind == Response.Kind.CONFIG_INFO
                    && ("65".equals(r.field(1)) || "66".equals(r.field(1)))
                    && (frame.fields.size() != 3 || !"0".equals(r.field(2)))) {
                conflictingInputState = true;
            }
            // This payment flow sends no slot selection until after payment. A selection,
            // cancellation or cash vend reported here belongs to another board operation.
            // Consume the whole read (including any credits) and still verify both inhibit writes.
            if (watchSelection && (r.kind == Response.Kind.SELECTED || r.kind == Response.Kind.OFFLINE_SELECTION
                    || r.kind == Response.Kind.CANCEL_PAYMENT || r.kind == Response.Kind.CASH_RESULT
                    || r.machineStateSubtype() == 4)) {
                boardSelection = true;
                port.log("Board operation during cash session RX" + r.code + " slot=" + r.slot());
            }
            if (r.kind == Response.Kind.COIN_INPUT) {
                uncertain = true;
                port.log("Unexpected RX1: review required");
            }
            if (accepting && r.kind == Response.Kind.CONFIG_INFO && "66".equals(r.field(1))
                    && (frame.fields.size()!=3 || !"0".equals(r.field(2)))) uncertain = true;
            port.observed(r);
            BigDecimal status = CashDisplay.statusBalance(r);
            if (status != null && amount > 0 && vnd(status) < amount) uncertain = true;
            CashPaymentAdapter.Observation cash = CashPaymentAdapter.decode(r);
            if (cash != null && cash.balance != null) {
                if (r.kind == Response.Kind.BILL_INPUT) bills++;
                if (expected == Response.Kind.BALANCE && r.kind == expected) {
                    match = cash.balance.toPlainString();
                    port.log("G balance=" + match);
                    if (cash.balance.signum() != 0) uncertain = true;
                } else {
                    long next = vnd(cash.balance);
                    port.log("RX" + r.code + " balanceVnd=" + next);
                    if (next < amount || (!accepting && next != amount)
                            || r.kind == Response.Kind.BILL_CHANGE || r.kind == Response.Kind.COIN_CHANGE) uncertain = true;
                    if (next > amount) amount = next;
                }
            }
            if (r.kind != expected || !Integer.toString(id).equals(r.field(1))) continue;
            if (expected == Response.Kind.CONFIG_OK && frame.fields.size() == 2) match = "ok";
            if (expected == Response.Kind.CONFIG_INFO && frame.fields.size() == 3
                    && r.field(2).matches("[0-9]{1,15}")) {
                match = r.field(2);
                port.log("O" + id + "=" + match);
            }
        }
        if (parser.rejectedFrames() != rejected) port.log("Invalid frame count=" + parser.rejectedFrames());
        return match;
    }
}
