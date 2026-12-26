package tcn.tests;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import tcn.protocol.CashAcceptanceSession;
import tcn.protocol.CashAcceptanceSession.End;
import tcn.protocol.Frame;
import tcn.protocol.Response;

/** Deterministic board and clock, no Android or serial access. */
public final class CashAcceptanceTests {
    private static final class Board implements CashAcceptanceSession.Port {
        final CashAcceptanceSession session = new CashAcceptanceSession(this, BigDecimal.ONE);
        final List<String> writes = new ArrayList<String>();
        long clock;
        boolean ready;
        String bill = "1", coin = "1", event = "", pending = "";
        String mode = "";
        int fragment = 256;

        @Override public void log(String message) {}
        @Override public long nowMs() { return clock; }
        @Override public void observed(Response r) {}
        @Override public void ready(long limit) {
            require(limit == 60000 && "1".equals(bill) && "0".equals(coin));
            ready = true;
            pending += event;
        }
        @Override public void write(Frame request) throws IOException {
            writes.add(request.payload);
            if ("earlyBoard".equals(mode) && writes.size() == 1) pending += wire("27|25|5000");
            String op = request.fields.get(0);
            if ("B".equals(op)) {
                require(!ready && "0".equals(bill) && "0".equals(coin));
                if (!"noInfo".equals(mode)) pending += wire("22|0|0|1|0|TEST|1|2|3|4|5|6") + wire("23|0|1|0|TEST|1|2");
                return;
            }
            if ("G".equals(op)) {
                boolean positive = "stale".equals(mode) || ("late".equals(mode) && ready);
                if (!"missing".equals(mode)) pending += wire(positive ? "5|10000" : "5|0");
                return;
            }
            String id = request.fields.get(1);
            if ("P".equals(op)) {
                String value = request.fields.get(2);
                if ("65".equals(id)) {
                    if ("disableFail".equals(mode) && ready) throw new IOException("test");
                    bill = value;
                } else if ("66".equals(id)) coin = value;
                else require("3".equals(id) && "0".equals(value));
                boolean enabling = "65".equals(id) && "1".equals(value);
                pending += wire("36|" + (enabling && "wrongAck".equals(mode) ? "66" : id));
                if (enabling && "duringEnable".equals(mode)) pending += wire("27|25|5000");
                if (ready && "65".equals(id) && "duringDisable".equals(mode)) pending += wire("28|25|5000");
                if (enabling && "combined".equals(mode)) pending += wire("2|10000|10000");
                if (enabling && "stopEarly".equals(mode)) session.cancel();
                return;
            }
            require("O".equals(op));
            if (writes.size() == 1) {
                if ("precheckMissing".equals(mode)) return;
                if ("precheckIo".equals(mode)) throw new IOException("trial read failure");
                if ("precheckCredit".equals(mode)) pending += wire("2|10000|10000");
                if ("precheckConflict".equals(mode)) pending += wire("35|65|1");
                if ("precheckBad".equals(mode)) pending += wire("35|65|0").replace("65", "64");
                if ("precheckCancel".equals(mode)) session.cancel();
            }
            if ("3".equals(id) && "lateEnable".equals(mode)) pending += wire("35|66|1");
            String value = "65".equals(id) ? bill : "66".equals(id) ? coin : "68".equals(id) ? "60000"
                    : "63".equals(id) ? "50528256" : "0";
            if ("escrow".equals(mode) && "3".equals(id)) value = "1";
            if ("badValue".equals(mode) && "65".equals(id) && "1".equals(bill)) value = "bad";
            pending += wire("35|" + id + "|" + value);
        }
        @Override public int read(byte[] bytes, int timeout) throws IOException {
            if (pending.isEmpty()) {
                if (ready && "stop".equals(mode)) session.cancel();
                if (ready && "io".equals(mode)) throw new IOException("test");
                clock += timeout;
                return 0;
            }
            int size = Math.min(fragment, pending.length());
            System.arraycopy(pending.getBytes("US-ASCII"), 0, bytes, 0, size);
            pending = pending.substring(size);
            clock++;
            return size;
        }
    }
    private static String wire(String payload) { return Frame.build("|" + payload + "|").wire; }
    private static void require(boolean test) { if (!test) throw new AssertionError(); }

    private static Board run(String mode, String event, long price, End expected) {
        return run(mode, event, price, expected, false);
    }
    private static Board run(String mode, String event, long price, End expected, boolean trial) {
        Board b = new Board();
        b.mode = mode;
        b.event = event;
        if ("fragment".equals(mode)) b.fragment = 1;
        if (trial) {
            b.bill = "billOn".equals(mode) ? "1" : "0";
            b.coin = "coinOn".equals(mode) ? "1" : "0";
            b.session.runFromVerifiedOff(price, 120000);
            require(b.writes.get(0).equals("|O|65|"));
            require(b.writes.contains("|P|65|0|") && b.writes.contains("|P|66|0|"));
        } else b.session.run(price, 120000);
        if (b.session.end() != expected) throw new AssertionError(mode + " " + b.session.end() + " " + b.writes);
        require(b.session.canVend() == (expected == End.PAID));
        if (!"disableFail".equals(mode)) require(b.session.disarmed() && b.bill.equals("0") && b.coin.equals("0"));
        if (expected == End.PAID) require(b.clock < 1000 && b.session.amountVnd() >= price);
        return b;
    }
    private static void blockedTrial(String mode, End expected) {
        Board b = run(mode, "", 10000, expected, true);
        require(!b.ready && !b.writes.contains("|P|65|1|1|1|") && !b.writes.contains("|P|66|1|"));
    }
    private static void verifyTrial(String ten, String keypad) {
        Board paid = run("exact", ten, 10000, End.PAID, true);
        require(paid.ready && paid.writes.equals(Arrays.asList(
                "|O|65|", "|O|66|", "|G|", "|O|68|", "|O|63|", "|O|64|",
                "|P|3|0|", "|O|3|", "|O|66|", "|P|65|1|1|1|", "|O|65|", "|O|66|",
                "|P|65|0|", "|O|65|", "|P|66|0|", "|O|66|")));
        blockedTrial("billOn", End.CONFIG);
        blockedTrial("coinOn", End.CONFIG);
        blockedTrial("precheckMissing", End.CONFIG);
        blockedTrial("precheckBad", End.CONFIG);
        blockedTrial("precheckIo", End.IO);
        blockedTrial("precheckConflict", End.CONFIG);
        blockedTrial("precheckCancel", End.STOPPED);
        blockedTrial("lateEnable", End.CONFIG);
        blockedTrial("precheckCredit", End.REVIEW);
        blockedTrial("earlyBoard", End.BOARD_SELECTION);
        blockedTrial("stale", End.BALANCE_PENDING);
        blockedTrial("missing", End.CONFIG);
        blockedTrial("escrow", End.CONFIG);
        require(!run("limit", "", 70000, End.LIMIT, true).writes.contains("|P|65|1|1|1|"));
        require(!run("wrongAck", "", 10000, End.CONFIG, true).ready);
        require(!run("combined", "", 10000, End.PAID, true).ready);
        run("fragment", ten, 10000, End.PAID, true);
        run("stop", "", 10000, End.STOPPED, true);
        run("io", "", 10000, End.IO, true);
        run("keypad", keypad + ten, 10000, End.REVIEW, true);
        require(!run("disableFail", ten, 10000, End.REVIEW, true).session.disarmed());
        Board timeout = run("timeout", wire("38|1|0|0|0"), 10000, End.TIMEOUT, true);
        require(timeout.ready && timeout.clock >= 120000 && timeout.writes.get(timeout.writes.size()-1).equals("|G|"));
    }
    public static void main(String[] args) {
        String ten = wire("2|10000|10000");
        Board paid = run("exact", ten + wire("5|10000"), 10000, End.PAID);
        require(paid.writes.indexOf("|P|65|0|") < paid.writes.indexOf("|P|65|1|1|1|"));
        require(paid.writes.indexOf("|G|") < paid.writes.indexOf("|P|65|1|1|1|"));
        run("combined", "", 10000, End.PAID);
        run("fragment", ten + wire("2|10000|20000"), 20000, End.PAID);
        require(run("over", wire("2|20000|20000"), 10000, End.PAID).session.amountVnd() == 20000);
        require(run("over20", wire("2|20000|20000"), 2000, End.PAID).session.amountVnd() == 20000);
        String keypad = wire("20|2|0") + wire("20|5|0") + wire("20|0|25")
                + wire("27|25|5000") + wire("37|480");
        Board conflict = run("keypad", keypad, 2000, End.BOARD_SELECTION);
        require(conflict.clock < 1000 && conflict.writes.lastIndexOf("|G|") > conflict.writes.lastIndexOf("|P|66|0|"));
        run("cancel", wire("28|25|5000"), 2000, End.BOARD_SELECTION);
        run("offline", wire("37|480"), 2000, End.BOARD_SELECTION);
        run("cashResult", wire("6|5000|25|1"), 2000, End.BOARD_SELECTION);
        require(run("creditConflict", ten + keypad, 10000, End.REVIEW).session.amountVnd() == 10000);
        require(run("conflictCredit", keypad + ten, 10000, End.REVIEW).session.amountVnd() == 10000);
        require(!run("earlyBoard", "", 2000, End.BOARD_SELECTION).writes.contains("|P|65|1|1|1|"));
        Board enabling = run("duringEnable", "", 2000, End.BOARD_SELECTION);
        require(!enabling.ready && !enabling.writes.contains("|P|66|1|"));
        run("duringDisable", ten, 10000, End.REVIEW);
        run("refund", ten + wire("4|10000|0"), 10000, End.REVIEW);
        run("unavailable", wire("38|4|0|0|0"), 10000, End.BOARD_SELECTION);
        run("paidUnavailable", ten + wire("38|4|0|0|0"), 10000, End.REVIEW);
        run("lowerBalance", ten + wire("38|1|0|0|0"), 10000, End.REVIEW);
        run("partial", ten, 20000, End.REVIEW);
        require(!run("stale", "", 10000, End.BALANCE_PENDING).ready);
        require(!run("missing", "", 10000, End.CONFIG).ready);
        require(!run("escrow", "", 10000, End.CONFIG).writes.contains("|P|65|1|1|1|"));
        require(!run("limit", "", 70000, End.LIMIT).ready);
        require(!run("wrongAck", "", 10000, End.CONFIG).ready);
        require(!run("badValue", "", 10000, End.CONFIG).ready);
        require(!run("stopEarly", "", 10000, End.STOPPED).ready);
        run("stop", "", 10000, End.STOPPED);
        run("io", "", 10000, End.IO);
        run("late", "", 10000, End.REVIEW);
        Board fail = run("disableFail", ten, 10000, End.REVIEW);
        require(!fail.session.disarmed() && "0".equals(fail.coin));
        Board idle = run("noCredit", wire("38|1|0|0|0"), 10000, End.TIMEOUT);
        require(idle.clock >= 120000 && idle.session.diagnostics().contains("50528256/0 -> 50528256/0"));
        require(run("badFrame", ten.replace("10000", "20000"), 10000, End.TIMEOUT)
                .session.diagnostics().contains("invalid=1"));
        for (String mode : new String[]{"idle", "stale", "missing", "noInfo"}) {
            Board board = new Board();
            board.mode = mode;
            board.session.disableAndInspect();
            require(board.session.disarmed() && !board.ready && !board.session.canVend());
            for (String command : board.writes) {
                require(command.equals("|P|65|0|") || command.equals("|P|66|0|")
                        || command.equals("|G|") || command.equals("|B|") || command.startsWith("|O|"));
            }
            require(board.session.end() == ("idle".equals(mode) ? End.CHECKED
                    : "stale".equals(mode) ? End.BALANCE_PENDING : End.CONFIG));
        }
        verifyTrial(ten, keypad);
        System.out.println("PASS: paper-only cash acceptance and CBA9 trial scenarios");
    }
}
