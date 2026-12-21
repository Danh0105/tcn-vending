package vn.tcn.diagnostic.transport;

/** Locked adapter used until an explicit maintenance connection is requested. */
public final class AndroidSerialTransport implements SerialTransport {
    @Override public ConnectionState state() {
        return ConnectionState.HARDWARE_LOCKED;
    }

    @Override public void write(byte[] bytes) {
        throw new IllegalStateException("Hardware commands are locked");
    }

    @Override public byte[] poll() {
        return null;
    }

    @Override public int vendFramesSent() {
        return 0;
    }
}
