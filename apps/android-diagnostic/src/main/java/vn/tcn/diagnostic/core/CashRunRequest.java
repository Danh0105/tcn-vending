package vn.tcn.diagnostic.core;

import tcn.protocol.Response;
import tcn.protocol.RejectedFrameEvent;
import vn.tcn.diagnostic.transport.HardwareQuery;

public final class CashRunRequest {
    public enum Mode { FULL, PAYMENT, BALANCE, ACTIVE_PAYMENT, ACTIVE_BALANCE }
    public static final int ACTIVE_OPEN = 6;
    public static final int ACTIVE_QUERY = 7;
    public final String nonce;
    public final int timeoutSeconds, baselineSeconds;
    public final Mode mode;

    private CashRunRequest(String[] fields) {
        nonce = fields[0];
        timeoutSeconds = Integer.parseInt(fields[1]);
        baselineSeconds = Integer.parseInt(fields[2]);
        mode = fields.length == 4 ? Mode.valueOf(fields[3]) : Mode.FULL;
    }

    public static CashRunRequest parse(String line) {
        return line != null && line.matches("[0-9a-f]{32} ([1-9]|1[0-5]) (4[5-9]|5[0-9]|60)( (FULL|PAYMENT|BALANCE|ACTIVE_PAYMENT|ACTIVE_BALANCE))?")
                ? new CashRunRequest(line.split(" ")) : null;
    }

    public HardwareQuery independentQuery() {
        return mode == Mode.PAYMENT || mode == Mode.ACTIVE_PAYMENT ? HardwareQuery.PAYMENT_INFO
                : mode == Mode.BALANCE || mode == Mode.ACTIVE_BALANCE ? HardwareQuery.BALANCE : null;
    }

    public boolean active() { return mode == Mode.ACTIVE_PAYMENT || mode == Mode.ACTIVE_BALANCE; }

    public int openPhase() { return active() ? ACTIVE_OPEN : 3; }

    public int queryPhase() { return active() ? ACTIVE_QUERY : 4; }

    public boolean ready(int lease, boolean busy, boolean used) { return lease == openPhase() && !busy && !used; }

    public String activeBaseline(HardwareQuerySession session, boolean activity, boolean unexpected, int phase) {
        if (!active() || phase != ACTIVE_QUERY) return "LEASE_REQUIRED";
        if (session.nativeIoErrors() != 0) return "IO_ERROR";
        if (activity) return "REVIEW_REQUIRED";
        if (session.rejectedFrames() != 0 && session.lastRejectedFrame() != null
                && session.lastRejectedFrame().reason == RejectedFrameEvent.Reason.INVALID_CHECKSUM) return "INVALID_CHECKSUM";
        if (unexpected || !session.cleanWire()) return "INVALID_BASELINE";
        return session.rxBytesTotal() == 0 ? "PASSIVE_SILENT" : "PASSIVE_IDLE";
    }

    public static boolean isIdleMachineState(Response response) {
        if (response.kind != Response.Kind.MACHINE_STATE || response.machineStateSubtype() != 1
                || response.frame.fields.size() != 5) return false;
        for (int i = 2; i < 5; i++) if (!response.field(i).matches("-?[0-9]{1,8}(\\.[0-9]{1,2})?")) return false;
        return true;
    }

    public static boolean independentBaseline(boolean idleStateSeen, boolean activity, long rejected, int errors, int lease) {
        return idleStateSeen && !activity && rejected == 0 && errors == 0 && lease == 4;
    }
}
