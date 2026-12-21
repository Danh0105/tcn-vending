package tcn.protocol.mdb;

import java.io.File;
import java.io.IOException;
import java.util.List;
import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;

public final class MdbDeviceDiscovery {
    public static final int TIMEOUT_MS = 600;

    public enum Result { NO_RESPONSE, INVALID_RESPONSE, BRIDGE_RESPONDED,
        PAPER_DEVICE_REPORTED_PRESENT, PAPER_DEVICE_REPORTED_ABSENT, UNKNOWN }

    private MdbDeviceDiscovery() {}

    public static Result classify(boolean querySent, int errno, int receivedBytes, List<Frame> frames) {
        if (!querySent || errno != 0) return Result.UNKNOWN;
        if (receivedBytes == 0) return Result.NO_RESPONSE;
        boolean present = false;
        boolean absent = false;
        boolean bridge = false;
        String query = TcnMdbBridgeCommand.QUERY_PAPER.frame().hex();
        for (Frame frame : frames) {
            if (query.equals(frame.hex())) continue;
            MdbDeviceInfo info = MdbDeviceInfo.decode(frame);
            if (frame.command() == 0x48) {
                present |= info.paperReportedPresent();
                absent |= info.paperReportedAbsent();
                if (info.status != MdbDeviceInfo.Status.OK) bridge = true;
            } else if (frame.command() != 0x55 || "55012177".equals(frame.hex())) {
                bridge = true;
            }
        }
        if (present && absent) return Result.UNKNOWN;
        if (present) return Result.PAPER_DEVICE_REPORTED_PRESENT;
        if (absent) return Result.PAPER_DEVICE_REPORTED_ABSENT;
        return bridge ? Result.BRIDGE_RESPONDED : Result.INVALID_RESPONSE;
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected a discovery transcript path");
        MdbDiscoveryCapture capture = MdbDiscoveryCapture.parse(MdbDiscoveryCapture.readTrace(new File(args[0])));
        System.out.println("CLASSIFICATION " + capture.result);
        System.out.println("CHECKSUM_ERRORS " + capture.checksumErrors);
        System.out.println("LENGTH_ERRORS " + capture.lengthErrors);
        System.out.println("DISCARDED_BYTES " + capture.discardedBytes);
        System.out.println("VALID_FRAMES " + capture.frames.size());
    }
}
