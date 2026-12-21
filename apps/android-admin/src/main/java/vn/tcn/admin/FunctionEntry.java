package vn.tcn.admin;

/** One row of docs/FUNCTIONAL-PARITY-MATRIX.md, condensed for on-device display. */
final class FunctionEntry {
    final String code;
    final String name;
    final FunctionStatus status;
    final String risk;
    final String note;

    FunctionEntry(String code, String name, FunctionStatus status, String risk, String note) {
        this.code = code;
        this.name = name;
        this.status = status;
        this.risk = risk;
        this.note = note;
    }
}
