package tcn.protocol;

/** Decoded code and fields. Unknown codes and original field values are preserved. */
public final class Response {
    public enum Kind {
        UNKNOWN, COIN_INPUT, BILL_INPUT, COIN_CHANGE, BILL_CHANGE, BALANCE,
        CASH_RESULT, WECHAT_RESULT, ALIPAY_RESULT, GIFT_RESULT, REMOTE_RESULT,
        PICKUP_RESULT, BANK_ONE_RESULT, BANK_TWO_RESULT, TCN_OFFLINE_RESULT,
        TCN_ONLINE_RESULT, OTHER_PAYMENT_RESULT, VERIFY, TEMPERATURE, DOOR,
        KEY, BOARD_TIMEOUT, BILL_INFO, COIN_INFO, CARD_INFO, SLOT_INFO, DISPLAY,
        SELECTED, CANCEL_PAYMENT, REFUND, KEY_MAP, MACHINE_INFO, SALES, SLOT_FAULT,
        OPERATION_PROHIBITED, CONFIG_INFO, CONFIG_OK, OFFLINE_SELECTION,
        MACHINE_STATE, COMBINED_QR
    }

    public enum VendResult { SUCCESS, FAILED, UNKNOWN }

    private static final Kind[] KINDS_BY_CODE = Kind.values();

    public final Frame frame;
    public final String code;
    public final Kind kind;

    private Response(Frame frame) {
        this.frame = frame;
        code = frame.fields.get(0);
        int number = integer(code);
        kind = number > 0 && number < KINDS_BY_CODE.length && code.equals(Integer.toString(number))
                ? KINDS_BY_CODE[number] : Kind.UNKNOWN;
    }

    public static Response decode(Frame frame) {
        return new Response(frame);
    }

    /** Index zero is the wire code. An absent field is null, an empty field is "". */
    public String field(int index) {
        return index >= 0 && index < frame.fields.size() ? frame.fields.get(index) : null;
    }

    /** First numeric field of RX 20, or -1 if unavailable. */
    public int keyArg1() { return kind == Kind.KEY ? integer(field(1)) : -1; }

    /** Second numeric field of RX 20, or -1 if unavailable. */
    public int keyArg2() { return kind == Kind.KEY ? integer(field(2)) : -1; }

    /** Numeric subtype of RX 38. Unmapped subtypes remain available. */
    public int machineStateSubtype() { return kind == Kind.MACHINE_STATE ? integer(field(1)) : -1; }

    public int slot() {
        switch (kind) {
            case SLOT_INFO:
            case CASH_RESULT: case WECHAT_RESULT: case ALIPAY_RESULT: case GIFT_RESULT:
            case REMOTE_RESULT: case PICKUP_RESULT: case BANK_ONE_RESULT: case BANK_TWO_RESULT:
            case TCN_OFFLINE_RESULT: case TCN_ONLINE_RESULT: case OTHER_PAYMENT_RESULT:
                return integer(field(2));
            case SELECTED: case CANCEL_PAYMENT: case REFUND: case SLOT_FAULT:
                return integer(field(1));
            default:
                return -1;
        }
    }

    public String price() {
        switch (kind) {
            case SELECTED:
                return field(2);
            case SLOT_INFO:
                return field(3);
            case CASH_RESULT: case WECHAT_RESULT: case ALIPAY_RESULT: case GIFT_RESULT:
            case REMOTE_RESULT: case PICKUP_RESULT: case BANK_ONE_RESULT: case BANK_TWO_RESULT:
            case TCN_OFFLINE_RESULT: case TCN_ONLINE_RESULT: case OTHER_PAYMENT_RESULT:
                return field(1);
            default:
                return null;
        }
    }

    public VendResult vendResult() {
        switch (kind) {
            case BANK_TWO_RESULT: case TCN_OFFLINE_RESULT: case TCN_ONLINE_RESULT:
            case OTHER_PAYMENT_RESULT:
            case CASH_RESULT: case WECHAT_RESULT: case ALIPAY_RESULT: case GIFT_RESULT:
            case REMOTE_RESULT: case PICKUP_RESULT: case BANK_ONE_RESULT:
                break;
            default:
                return VendResult.UNKNOWN;
        }
        String status = field(3);
        if (slot() <= 0 || !Commands.validPrice(price()) || status == null || status.isEmpty()) {
            return VendResult.UNKNOWN;
        }
        return "1".equals(status) ? VendResult.SUCCESS : VendResult.FAILED;
    }

    private static int integer(String value) {
        if (value == null || !value.matches("[0-9]+")) {
            return -1;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }
}
