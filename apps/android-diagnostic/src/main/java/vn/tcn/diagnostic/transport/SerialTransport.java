package vn.tcn.diagnostic.transport;

public interface SerialTransport {
    ConnectionState state();
    void write(byte[] bytes);
    byte[] poll();
    int vendFramesSent();
}
