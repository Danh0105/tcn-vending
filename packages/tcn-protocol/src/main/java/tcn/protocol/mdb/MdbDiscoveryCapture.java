package tcn.protocol.mdb;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;

/** Analysis of a native discovery transcript. Only RX after the actual TX is classified. */
public final class MdbDiscoveryCapture {
    public static final String DEVICE_DIRECTORY = "/data/local/tmp/tcn-diagnostic-guard";
    public static final String DEVICE_RESULT = DEVICE_DIRECTORY + "/mdb-result.txt";
    public final MdbDeviceDiscovery.Result result;
    public final List<Frame> frames;
    public final int errno;
    public final long timestamp;
    public final long checksumErrors;
    public final long lengthErrors;
    public final long discardedBytes;

    private MdbDiscoveryCapture(MdbDeviceDiscovery.Result result, List<Frame> frames, int errno,
                                long timestamp, TcnMdbBridgeParser parser) {
        this.result = result;
        this.frames = Collections.unmodifiableList(frames);
        this.errno = errno;
        this.timestamp = timestamp;
        checksumErrors = parser.checksumErrors();
        lengthErrors = parser.lengthErrors();
        discardedBytes = parser.discardedBytes();
    }

    public static MdbDiscoveryCapture parse(String trace) {
        TcnMdbBridgeParser parser = new TcnMdbBridgeParser();
        List<Frame> frames = new ArrayList<Frame>();
        int errno = -1;
        int sent = 0;
        int received = 0;
        long timestamp = 0;
        String expected = TcnMdbBridgeCommand.QUERY_PAPER.frame().hex();
        for (String line : trace.split("\\r?\\n")) {
            String[] columns = line.trim().split(" +", 3);
            if (columns.length != 3) continue;
            try {
                if ("RESULT".equals(columns[0])) errno = Integer.parseInt(columns[2]);
                if ("TX".equals(columns[0])) {
                    if (!expected.equals(columns[2])) {
                        return new MdbDiscoveryCapture(MdbDeviceDiscovery.Result.UNKNOWN, frames, -1, timestamp, parser);
                    }
                    timestamp = Long.parseLong(columns[1]);
                    sent++;
                }
                if ("RX".equals(columns[0]) && sent == 1) {
                    byte[] data = TcnMdbBridgeCodec.parseHex(columns[2]);
                    received += data.length;
                    frames.addAll(parser.feed(data));
                }
            } catch (IllegalArgumentException malformed) {
                return new MdbDiscoveryCapture(MdbDeviceDiscovery.Result.UNKNOWN, frames, -1, timestamp, parser);
            }
        }
        frames.addAll(parser.finish());
        MdbDeviceDiscovery.Result result = MdbDeviceDiscovery.classify(sent == 1, errno, received, frames);
        return new MdbDiscoveryCapture(result, frames, errno, timestamp, parser);
    }

    public static String readTrace(File file) throws IOException {
        StringBuilder trace = new StringBuilder();
        BufferedReader input = new BufferedReader(new FileReader(file));
        try {
            String line;
            while ((line = input.readLine()) != null) {
                if (trace.length() + line.length() > 65536) throw new IOException("Discovery transcript too large");
                trace.append(line).append('\n');
            }
        } finally {
            input.close();
        }
        return trace.toString();
    }
}
