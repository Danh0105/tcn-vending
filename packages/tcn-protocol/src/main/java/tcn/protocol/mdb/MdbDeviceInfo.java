package tcn.protocol.mdb;

import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;

public final class MdbDeviceInfo {
    public enum Status {
        OK(0x00, 0), PAPER_ABSENT(0x10, 10), COIN_ABSENT(0x11, 11),
        STATUS_12(0x12, 12), STATUS_20(0x20, 20), STATUS_21(0x21, 21), UNKNOWN(-1, -1);

        private final int wire;
        public final int stockCode;

        Status(int wire, int stockCode) { this.wire = wire; this.stockCode = stockCode; }

        public static Status fromWire(int wire) {
            for (Status status : values()) if (status.wire == wire) return status;
            return UNKNOWN;
        }
    }

    public final int rawStatus;
    public final Status status;
    public final Integer multiplier;
    public final Integer scale;
    public final Integer group;
    public final Frame frame;

    private MdbDeviceInfo(Frame frame) {
        this.frame = frame;
        rawStatus = frame.data(0);
        status = Status.fromWire(rawStatus);
        boolean hasSetup = status == Status.OK && frame.length() >= 8;
        multiplier = hasSetup ? (frame.data(2) << 8) | frame.data(3) : null;
        scale = hasSetup ? frame.data(4) : null;
        group = hasSetup ? frame.data(5) : null;
    }

    public static MdbDeviceInfo decode(Frame frame) {
        return frame.command() == 0x48 || frame.command() == 0x49 ? new MdbDeviceInfo(frame) : null;
    }

    public boolean paperReportedPresent() {
        return frame.command() == 0x48 && multiplier != null
                && (group != 2 || frame.length() >= 10) && (group != 3 || frame.length() >= 12);
    }

    public boolean paperReportedAbsent() {
        return frame.command() == 0x48 && status == Status.PAPER_ABSENT;
    }
}
