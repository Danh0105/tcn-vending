package tcn.protocol;

import java.math.BigDecimal;

public final class Commands {
    public enum Query {
        PAYMENT("B"), SLOTS("C"), TEMPERATURE("D"), KEYS("E"), MACHINE_INFO("F"), BALANCE("G"),
        PAYMENT_INFO("B"), BILL_ESCROW(3), LOW_CHANGE_DISABLE_BILL(28),
        COIN_CHECK_ERROR(42), BILL_CHECK_ERROR(43), PAYMENT_COMMUNICATION_ERROR(63), PAYMENT_ERROR_CODE(64), BILL_TYPE_ENABLE(65),
        COIN_TYPE_ENABLE(66), MAX_ACCEPT_MONEY(68), NON_MDB_BILL_FACE_VALUE(69);

        public final String code;
        public final int parameter;

        Query(String code) {
            this.code = code;
            parameter = 0;
        }

        Query(int parameter) {
            code = "O";
            this.parameter = parameter;
        }
    }

    public enum SelectionFormat { LEGACY, SLOT_PREFIX }

    private Commands() {}

    public static Frame query(Query query) {
        return Frame.build("|" + query.code + "|" + (query.parameter == 0 ? "" : query.parameter + "|"));
    }

    public static Frame networkStatus(boolean connected) {
        return Frame.build(connected ? "|L|30|" : "|L|0|");
    }

    /** Reproduces the stock Common write command for parameter 3 (menu_enable_bill_escrow). When escrow is
     *  enabled, CBA9 holds a note pending an explicit accept/stack command; since this app sends none, an
     *  armed note would be returned after a timeout unless escrow is disabled first. */
    public static Frame setBillEscrowEnable(boolean enabled) {
        return Frame.build("|P|3|" + (enabled ? 1 : 0) + "|");
    }

    /** Reproduces the stock Common write command for parameter 65 (menu_bill_type_enable_all/disable_all). */
    public static Frame setBillTypeEnable(boolean enabled) {
        return Frame.build(enabled ? "|P|65|1|1|1|" : "|P|65|0|");
    }

    /** Reproduces the stock Common write command for parameter 66 (menu_coin_type_enable_all/disable_all). */
    public static Frame setCoinTypeEnable(boolean enabled) {
        return Frame.build(enabled ? "|P|66|1|" : "|P|66|0|");
    }

    /** Reproduces the stock Common gate, including its default for unknown versions. */
    public static SelectionFormat stockSelectionFormat(String boardVersion) {
        if (boardVersion != null) {
            String compact = boardVersion.replace(".", "");
            if (compact.startsWith("16055")) {
                try {
                    if (Long.parseLong(compact) <= 1605522L) {
                        return SelectionFormat.LEGACY;
                    }
                } catch (NumberFormatException ignored) {
                    // The stock gate defaults to the prefixed form.
                }
            }
        }
        return SelectionFormat.SLOT_PREFIX;
    }

    public static Frame select(int slot, SelectionFormat format) {
        requireSlot(slot);
        if (format == null) {
            throw new IllegalArgumentException("Selection format is required");
        }
        return Frame.build("|H|" + (format == SelectionFormat.SLOT_PREFIX ? "S|" : "") + slot + "|");
    }

    /** Builds wire data only. Phase 1 provides no physical transmitter. */
    public static Frame remoteVend(String price, int slot) {
        requireSlot(slot);
        if (!validPrice(price)) {
            throw new IllegalArgumentException("Invalid Common price");
        }
        return Frame.build("|A|" + price + "|" + slot + "|16||");
    }

    public static boolean validPrice(String price) {
        return price != null && price.matches("[0-9]+(\\.[0-9]{0,2})?");
    }

    static boolean samePrice(String first, String second) {
        return validPrice(first) && validPrice(second)
                && new BigDecimal(first).compareTo(new BigDecimal(second)) == 0;
    }

    static void requireSlot(int slot) {
        if (slot <= 0) {
            throw new IllegalArgumentException("Slot must be positive");
        }
    }
}
