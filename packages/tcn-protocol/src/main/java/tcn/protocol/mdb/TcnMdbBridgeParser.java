package tcn.protocol.mdb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;

public final class TcnMdbBridgeParser {
    private final byte[] pending = new byte[TcnMdbBridgeCodec.MAX_WIRE];
    private int used;
    private long checksumErrors;
    private long lengthErrors;
    private long discardedBytes;

    public List<Frame> feed(byte[] bytes) {
        List<Frame> frames = new ArrayList<Frame>();
        for (byte value : bytes) {
            pending[used++] = value;
            drain(frames, false);
        }
        return frames;
    }

    /** Recover frames after a corrupt length once the capture deadline rules out further fragments. */
    public List<Frame> finish() {
        List<Frame> frames = new ArrayList<Frame>();
        drain(frames, true);
        return frames;
    }

    public long checksumErrors() { return checksumErrors; }
    public long lengthErrors() { return lengthErrors; }
    public long discardedBytes() { return discardedBytes; }

    private void drain(List<Frame> frames, boolean finished) {
        while (used > 0) {
            if (!TcnMdbBridgeCodec.responseCommand(pending[0] & 255)) {
                discard();
                continue;
            }
            int size = used < 2 ? 0 : (pending[1] & 255) + 3;
            if (size == 3 || finished && (size == 0 || used < size)) {
                lengthErrors++;
                discard();
            } else if (size == 0 || used < size) {
                return;
            } else {
                try {
                    frames.add(TcnMdbBridgeCodec.decode(Arrays.copyOf(pending, size)));
                    remove(size);
                } catch (IllegalArgumentException corrupt) {
                    checksumErrors++;
                    discard();
                }
            }
        }
    }

    private void discard() {
        discardedBytes++;
        remove(1);
    }

    private void remove(int count) {
        used -= count;
        System.arraycopy(pending, count, pending, 0, used);
    }
}
