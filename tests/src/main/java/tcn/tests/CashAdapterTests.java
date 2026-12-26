package tcn.tests;

import tcn.mock.MockSerialTransport;
import tcn.mock.MockVend;
import tcn.protocol.CashPaymentAdapter;
import tcn.protocol.CashDisplay;
import tcn.protocol.CommonCashResponse;
import tcn.protocol.Commands;
import tcn.protocol.Frame;
import tcn.protocol.RealCashPaymentAdapter;
import tcn.protocol.Response;
import tcn.protocol.VendSession;

public final class CashAdapterTests {
    public static void main(String[] args) {
        checkInbox310Capture();
        checkDisplay();
        checkUnavailableSlotCapture();
        checkSimulatedCashFailure();
        CashPaymentAdapter.Observation note = observe("|2|5000|10000|");
        check(note.kind == Response.Kind.BILL_INPUT, "note event kind");
        check("5000".equals(note.amount.toPlainString()), "note denomination");
        check("10000".equals(note.balance.toPlainString()), "absolute balance");
        check("10000".equals(observe("|5|10000|").balance.toPlainString()), "balance reply");
        check(observe("|38|1|0|") == null, "RX38 cannot update balance");
        check(observe("|2|5000|") == null, "truncated note");
        check(observe("|2|ABC|5000|") == null, "invalid denomination");
        check(observe("|38|20|17|0|0|") == null, "unrelated state");
        check(observe("|6|5000|17|1|").response.vendResult() == Response.VendResult.SUCCESS, "cash outcome");
        RealCashPaymentAdapter hardware = new RealCashPaymentAdapter();
        hardware.observe(note, 1000);
        check("10000".equals(hardware.observe(note, 1000).balance.toPlainString()), "replayed note keeps absolute balance");
        check("10000".equals(hardware.observe(observe("|38|1|0|0|0|"), 2000).balance.toPlainString()), "RX38 does not overwrite");
        check(hardware.snapshot().reviewRequired, "banknote report is ambiguous");
        check(hardware.snapshot(31000).balanceFresh && !hardware.snapshot(31001).balanceFresh, "freshness window");
        check("10000".equals(hardware.observe(observe("|5|0|"), 999).balance.toPlainString()), "old read cannot roll back");
        hardware.observe(observe("|5|9000|"), 1000);
        check(hardware.snapshot(1000).balanceConflict && !hardware.snapshot(1000).balanceFresh, "conflicting balances are not fresh credit");
        check("0".equals(hardware.observe(observe("|5|0|"), 3000).balance.toPlainString()), "absolute reset observation");
        check(!hardware.snapshot().sessionId.equals(new RealCashPaymentAdapter().snapshot().sessionId), "session identity");
        check(hardware.snapshot().reviewRequired, "balance does not clear review");
        check(MockVend.run("paid-1", 17, 10000, MockSerialTransport.Scenario.SUCCESS_10) == VendSession.State.SUCCESS,
                "paid mock vend");
        check(MockVend.run("paid-2", 17, 10000, MockSerialTransport.Scenario.VEND_TIMEOUT) == VendSession.State.TIMEOUT,
                "paid mock vend timeout");
        cashDiagnosticsSchemas();
        System.out.println("PASS: Common cash observations and mock vend outcomes");
    }

    private static void checkDisplay() {
        CashDisplay display = new CashDisplay();
        Response initial = Response.decode(Frame.parse("$$$|38|1|15|0|0|1098%%%"));
        Response high = Response.decode(Frame.parse("$$$|38|1|35|0|0|1100%%%"));
        display.observe(initial, 1);
        display.observe(high, 2);
        check(display.event() == CashDisplay.Event.INCREASE && display.amount().intValue() == 20, "temporary increase");
        display.observe(high, 3);
        check(display.balance(3).intValue() == 35 && display.event() == CashDisplay.Event.BALANCE, "no duplicate");
        display.observe(initial, 4);
        check(display.event() == CashDisplay.Event.DECREASE && display.balance(4).intValue() == 15, "no inferred refund");
        Response unavailable = Response.decode(Frame.parse("$$$|38|4|0|0|0|1047%%%"));
        display.observe(unavailable, 5);
        check(display.event() == CashDisplay.Event.UNAVAILABLE && display.balance(5).intValue() == 15, "unchanged");
        check(!display.observe(Response.decode(Frame.build("|38|1|x|0|0|")), 6), "invalid balance");
        check(display.balance(30005) == null, "stale status hidden");
        display.observe(Response.decode(Frame.parse("$$$|2|20|20|742%%%")), 31000);
        check(display.event() == CashDisplay.Event.NOTE && display.amount().intValue() == 20, "note");
        display.observe(Response.decode(Frame.parse("$$$|6|5|11|1|874%%%")), 32000);
        check(display.event() == CashDisplay.Event.SOLD && display.slot() == 11
                && display.balance(32000).intValue() == 20, "sale does not invent debit");
        display.observe(Response.decode(Frame.build("|4|20|0|")), 33000);
        check(display.event() == CashDisplay.Event.CHANGE && display.balance(33000).signum() == 0, "change");
        VendSession session = new VendSession(3000, 10000);
        session.begin("empty", 1, "5", Commands.SelectionFormat.SLOT_PREFIX, 0);
        session.receive(unavailable, 1);
        session.receive(Response.decode(Frame.parse("$$$|27|1|5|703%%%")), 2);
        check(session.unavailable() && session.state() == VendSession.State.UNKNOWN, "late selection after rejection");
    }

    private static void checkUnavailableSlotCapture() {
        // Stock 10:39:51. Subtype 4 covers both sold-out and faulty slots.
        Response inventory = Response.decode(Frame.parse("$$$|25|2|1|5|0|0|0|1|2|10||2083%%%"));
        check(inventory.kind == Response.Kind.SLOT_INFO && inventory.slot() == 1
                && "0".equals(inventory.field(5)) && "0".equals(inventory.field(6)), "slot 1 zero quantity");
        Response before = Response.decode(Frame.parse("$$$|38|1|15|0|0|1098%%%"));
        Response notice = Response.decode(Frame.parse("$$$|38|4|0|0|0|1047%%%"));
        Response after = Response.decode(Frame.parse("$$$|38|1|15|0|0|1098%%%"));
        check(notice.machineStateSubtype() == 4 && notice.vendResult() == Response.VendResult.UNKNOWN
                && CashPaymentAdapter.decode(notice) == null, "unavailable slot is not a sale or balance reset");
        check(before.machineStateSubtype() == 1 && after.machineStateSubtype() == 1
                && "15".equals(before.field(2)) && before.field(2).equals(after.field(2)),
                "observed balance unchanged after unavailable slot");
    }

    private static void checkSimulatedCashFailure() {
        // Synthetic RX6 failure. No empty-slot status has been captured on this machine.
        RealCashPaymentAdapter cash = new RealCashPaymentAdapter();
        cash.observe(observe("|5|10|"), 1000);
        CashPaymentAdapter.Observation failure = observe("|6|5|1|0|");
        check(failure.response.vendResult() == Response.VendResult.FAILED, "simulated cash failure");
        cash.observe(failure, 2000);
        cash.observe(failure, 2100);
        check(cash.snapshot().reviewRequired && "10".equals(cash.snapshot().balance.toPlainString()),
                "failure alone cannot prove a debit or refund");
        cash.observe(observe("|5|5|"), 3000);
        check(cash.snapshot().reviewRequired && "5".equals(cash.snapshot().balance.toPlainString()),
                "a later lower balance still requires review after failure");
    }

    private static void cashDiagnosticsSchemas() {
        Commands.Query[] queries = {Commands.Query.PAYMENT_INFO, Commands.Query.BALANCE, Commands.Query.BILL_ESCROW,
            Commands.Query.LOW_CHANGE_DISABLE_BILL, Commands.Query.PAYMENT_COMMUNICATION_ERROR,
            Commands.Query.PAYMENT_ERROR_CODE, Commands.Query.BILL_TYPE_ENABLE, Commands.Query.MAX_ACCEPT_MONEY,
            Commands.Query.NON_MDB_BILL_FACE_VALUE};
        String[] wires = {"$$$|B|314%%%", "$$$|G|319%%%", "$$$|O|3|502%%%", "$$$|O|28|557%%%",
            "$$$|O|63|556%%%", "$$$|O|64|557%%%", "$$$|O|65|558%%%", "$$$|O|68|561%%%", "$$$|O|69|562%%%"};
        for (int i = 0; i < queries.length; i++) check(wires[i].equals(Commands.query(queries[i]).wire), "cash checksum " + queries[i]);
        Frame paper = Frame.build("|22|extra|2|10|100|factory|1=9|2=8|5=7|10=6|20=5|50=4|extension|");
        CommonCashResponse decoded = CommonCashResponse.decode(Response.decode(Frame.parse(paper.wire)));
        check("2".equals(decoded.decimalPoint) && "10".equals(decoded.scaleFactor) && "factory".equals(decoded.productionInfo)
                && decoded.denominationFields.size() == 7 && decoded.response.frame.fields.equals(paper.fields), "paper data preservation");
        check(CommonCashResponse.decode(Response.decode(Frame.build("|22|1|2|3|"))) == null, "short paper info");
        check(CommonCashResponse.decode(Response.decode(Frame.build("|23|0|10|100|factory|1=7|2=3|"))) != null, "coin info");
        check(CommonCashResponse.decode(Response.decode(Frame.build("|35|28|1|"))).confirmedStockParameterMapping(), "stock O28 mapping");
        check(!CommonCashResponse.decode(Response.decode(Frame.build("|35|64|1|"))).confirmedStockParameterMapping(), "unconfirmed O64 mapping");
        check(CommonCashResponse.decode(Response.decode(Frame.build("|35|1|"))) == null, "untagged config reply");
    }

    private static void checkInbox310Capture() {
        // Stock Microlog, 2026-12-24. Keep the board's raw units and original checksums.
        RealCashPaymentAdapter device = new RealCashPaymentAdapter();
        device.observe(CashPaymentAdapter.decode(Response.decode(Frame.parse("$$$|5|0|473%%%"))), 1000);
        CashPaymentAdapter.Observation bill = CashPaymentAdapter.decode(Response.decode(Frame.parse("$$$|2|20|20|742%%%")));
        check(bill.kind == Response.Kind.BILL_INPUT && "20".equals(bill.amount.toPlainString()), "INBOX310 bill");
        check("20".equals(device.observe(bill, 45000).balance.toPlainString()), "INBOX310 balance");
        check("20".equals(device.observe(bill, 45001).balance.toPlainString()), "INBOX310 replay");
        check(CashPaymentAdapter.decode(Response.decode(Frame.parse("$$$|38|20|7|0|0|1100%%%"))) == null,
                "INBOX310 state is not another deposit");
        check(Response.decode(Frame.parse("$$$|6|5|7|1|831%%%")).vendResult() == Response.VendResult.SUCCESS,
                "INBOX310 cash vend result");
        Response selected = Response.decode(Frame.parse("$$$|27|27|5|759%%%"));
        Response sold = Response.decode(Frame.parse("$$$|6|5|27|1|881%%%"));
        check(selected.kind == Response.Kind.SELECTED && selected.slot() == 27 && "5".equals(selected.price())
                && sold.kind == Response.Kind.CASH_RESULT && sold.slot() == selected.slot()
                && selected.price().equals(sold.price()) && sold.vendResult() == Response.VendResult.SUCCESS,
                "INBOX310 slot 27 selection and sale");
        check(CashPaymentAdapter.decode(Response.decode(Frame.parse("$$$|38|1|15|0|0|1098%%%"))) == null,
                "INBOX310 post-sale status is not an RX5 balance");
        Response status = Response.decode(Frame.parse("$$$|38|1|35|0|0|1100%%%"));
        check(status.machineStateSubtype() == 1 && "35".equals(status.field(2))
                && CashPaymentAdapter.decode(status) == null,
                "INBOX310 15 to 35 status change alone must not issue credit");
        Response before = Response.decode(Frame.parse("$$$|38|1|15|0|0|1098%%%"));
        Response choice = Response.decode(Frame.parse("$$$|27|11|5|752%%%"));
        Response result = Response.decode(Frame.parse("$$$|6|5|11|1|874%%%"));
        Response after = Response.decode(Frame.parse("$$$|38|1|10|0|0|1093%%%"));
        check(choice.kind == Response.Kind.SELECTED && choice.slot() == 11 && result.slot() == choice.slot()
                && result.kind == Response.Kind.CASH_RESULT && result.vendResult() == Response.VendResult.SUCCESS
                && "5".equals(choice.price()) && choice.price().equals(result.price()),
                "INBOX310 slot 11 purchase from existing balance");
        check(before.machineStateSubtype() == 1 && after.machineStateSubtype() == 1
                && Integer.parseInt(before.field(2)) - Integer.parseInt(after.field(2)) == Integer.parseInt(result.price())
                && CashPaymentAdapter.decode(after) == null, "INBOX310 observed debit matches price");
    }

    private static CashPaymentAdapter.Observation observe(String payload) {
        return CashPaymentAdapter.decode(Response.decode(Frame.build(payload)));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
