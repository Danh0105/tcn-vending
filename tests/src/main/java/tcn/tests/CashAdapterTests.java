package tcn.tests;

import tcn.mock.MockSerialTransport;
import tcn.mock.MockVend;
import tcn.protocol.CashPaymentAdapter;
import tcn.protocol.CommonCashResponse;
import tcn.protocol.Commands;
import tcn.protocol.Frame;
import tcn.protocol.RealCashPaymentAdapter;
import tcn.protocol.Response;
import tcn.protocol.VendSession;

public final class CashAdapterTests {
    public static void main(String[] args) {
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

    private static CashPaymentAdapter.Observation observe(String payload) {
        return CashPaymentAdapter.decode(Response.decode(Frame.build(payload)));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
