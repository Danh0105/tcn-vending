package vn.tcn.diagnostic.transport;

import tcn.protocol.Commands;
import tcn.protocol.CommonCashResponse;
import tcn.protocol.CashPaymentAdapter;
import tcn.protocol.Frame;
import tcn.protocol.Response;

/** Native identifiers are fixed independently of SDK enum order. */
public enum HardwareQuery {
    SLOTS(0, Commands.Query.SLOTS, Response.Kind.SLOT_INFO),
    TEMPERATURE(1, Commands.Query.TEMPERATURE, Response.Kind.TEMPERATURE),
    PAYMENT_INFO(2, Commands.Query.PAYMENT_INFO, Response.Kind.BILL_INFO),
    BALANCE(3, Commands.Query.BALANCE, Response.Kind.BALANCE),
    BILL_ESCROW(4, Commands.Query.BILL_ESCROW, Response.Kind.CONFIG_INFO),
    LOW_CHANGE_DISABLE_BILL(5, Commands.Query.LOW_CHANGE_DISABLE_BILL, Response.Kind.CONFIG_INFO),
    PAYMENT_COMMUNICATION_ERROR(6, Commands.Query.PAYMENT_COMMUNICATION_ERROR, Response.Kind.CONFIG_INFO),
    PAYMENT_ERROR_CODE(7, Commands.Query.PAYMENT_ERROR_CODE, Response.Kind.CONFIG_INFO),
    BILL_TYPE_ENABLE(8, Commands.Query.BILL_TYPE_ENABLE, Response.Kind.CONFIG_INFO),
    MAX_ACCEPT_MONEY(9, Commands.Query.MAX_ACCEPT_MONEY, Response.Kind.CONFIG_INFO),
    NON_MDB_BILL_FACE_VALUE(10, Commands.Query.NON_MDB_BILL_FACE_VALUE, Response.Kind.CONFIG_INFO);

    final int nativeId;
    private final Commands.Query query;
    public final Response.Kind expected;

    HardwareQuery(int nativeId, Commands.Query query, Response.Kind expected) {
        this.nativeId = nativeId;
        this.query = query;
        this.expected = expected;
    }

    public Frame frame() { return Commands.query(query); }

    public int parameterId() { return query.parameter; }

    public boolean matchesCash(Response response) {
        if (this == BALANCE) return response.kind == expected && CashPaymentAdapter.decode(response) != null;
        CommonCashResponse parsed = CommonCashResponse.decode(response);
        if (parsed == null) return false;
        if (this == PAYMENT_INFO) return response.kind == expected || response.kind == Response.Kind.COIN_INFO;
        return parameterId() > 0 && response.kind == expected && parsed.parameterId == parameterId();
    }
}
