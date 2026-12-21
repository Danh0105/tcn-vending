package tcn.protocol.mdb;

import java.math.BigDecimal;
import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;

/** Amount reported by the bridge, in its own units. Physical note state is unverified. */
public final class MdbCashEvent {
    public final Frame frame;
    public final int rawStatus;
    public final MdbDeviceInfo.Status status;
    public final int scale;
    public final int rawAmount;
    public final BigDecimal denomination;

    private MdbCashEvent(Frame frame, int amountBytes) {
        this.frame = frame;
        rawStatus = frame.data(0);
        status = MdbDeviceInfo.Status.fromWire(rawStatus);
        int integer = 0;
        for (int i = 1; i <= amountBytes; i++) integer = (integer << 8) | frame.data(i);
        rawAmount = integer;
        scale = frame.data(amountBytes + 1);
        denomination = scale <= 2 ? BigDecimal.valueOf(rawAmount, scale) : null;
    }

    public static MdbCashEvent decode(Frame frame) {
        if (frame.command() == 0x4B && frame.length() >= 5) return new MdbCashEvent(frame, 3);
        if (frame.command() == 0x4C && frame.length() >= 4) return new MdbCashEvent(frame, 2);
        return null;
    }
}
