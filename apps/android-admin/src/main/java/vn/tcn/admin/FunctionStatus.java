package vn.tcn.admin;

/** Mirrors the status ladder used in docs/FUNCTIONAL-PARITY-MATRIX.md. */
enum FunctionStatus {
    UNKNOWN("Chưa rõ", 0xFFB23A2E),
    NOT_IMPLEMENTED("Chưa triển khai", 0xFF9FB0B8),
    SOURCE_CONFIRMED("Đã có mã nguồn gốc", 0xFF5B7A91),
    PARTIAL("Một phần", 0xFFD98C2B),
    IMPLEMENTED("Đã xây", 0xFF2E9E78),
    HARDWARE_VERIFIED("Đã xác minh trên bo", 0xFF006C62);

    final String label;
    final int color;

    FunctionStatus(String label, int color) {
        this.label = label;
        this.color = color;
    }
}
