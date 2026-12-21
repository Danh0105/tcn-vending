package vn.tcn.vending;

import java.util.LinkedHashSet;
import java.util.Set;

/** A row-major physical shelf layout. A zero marks a position without a motor code. */
final class ShelfLayout {
    static final String PREFERENCES = "motor-shelf";
    static final String KEY = "shelf-layout";
    static final int MAX_DIMENSION = 20;
    static final int MAX_SLOT_CODE = 999;
    static final int KIOSK_DIMENSION = 5;

    final int rows;
    final int columns;
    private final int[] codes;

    ShelfLayout(int rows, int columns) {
        if (rows < 1 || rows > MAX_DIMENSION || columns < 1 || columns > MAX_DIMENSION) {
            throw new IllegalArgumentException("Invalid shelf dimensions");
        }
        this.rows = rows;
        this.columns = columns;
        this.codes = new int[rows * columns];
    }

    int slotAt(int row, int column) {
        return codes[row * columns + column];
    }

    /** The observed INBOX310 rack layout. The even codes are the adjacent, unused coils. */
    static ShelfLayout kioskDefault() {
        ShelfLayout layout = new ShelfLayout(KIOSK_DIMENSION, KIOSK_DIMENSION);
        for (int index = 0; index < layout.codes.length; index++) layout.codes[index] = index * 2 + 1;
        return layout;
    }

    boolean contains(int slot) {
        if (slot == 0) return false;
        for (int code : codes) {
            if (code == slot) return true;
        }
        return false;
    }

    Set<Integer> configuredSlots() {
        Set<Integer> slots = new LinkedHashSet<Integer>();
        for (int code : codes) if (code > 0) slots.add(code);
        return slots;
    }

    boolean assign(int row, int column, int slot) {
        if (slot < 0 || slot > MAX_SLOT_CODE) return false;
        int index = row * columns + column;
        if (slot != codes[index] && contains(slot)) return false;
        codes[index] = slot;
        return true;
    }

    ShelfLayout resize(int newRows, int newColumns) {
        ShelfLayout result = new ShelfLayout(newRows, newColumns);
        int copiedColumns = Math.min(columns, newColumns);
        for (int row = 0; row < Math.min(rows, newRows); row++) {
            System.arraycopy(codes, row * columns, result.codes, row * newColumns, copiedColumns);
        }
        return result;
    }

    boolean wouldRemoveAssignments(int newRows, int newColumns) {
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                if ((row >= newRows || column >= newColumns) && slotAt(row, column) != 0) return true;
            }
        }
        return false;
    }

    String encode() {
        StringBuilder encoded = new StringBuilder().append(rows).append(',').append(columns);
        for (int code : codes) encoded.append(',').append(code);
        return encoded.toString();
    }

    static ShelfLayout decode(String encoded) {
        if (encoded == null) return null;
        String[] parts = encoded.split(",", -1);
        if (parts.length < 3) return null;
        try {
            ShelfLayout layout = new ShelfLayout(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
            if (parts.length != layout.codes.length + 2) return null;
            for (int index = 0; index < layout.codes.length; index++) {
                int code = Integer.parseInt(parts[index + 2]);
                if (!layout.assign(index / layout.columns, index % layout.columns, code)) return null;
            }
            return layout;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
