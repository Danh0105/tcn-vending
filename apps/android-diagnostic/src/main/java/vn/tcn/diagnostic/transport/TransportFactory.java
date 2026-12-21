package vn.tcn.diagnostic.transport;

import tcn.mock.MockSerialTransport;

public final class TransportFactory {
    public static final boolean simulationMode = true;
    public static final boolean enableHardwareQueries = false;
    public static final boolean enableMotorTest = false;
    public static final boolean enableHardwareCommands = false;
    public static final boolean allowRemoteVend = false;

    private TransportFactory() {}

    public static SerialTransport mock(MockSerialTransport.Scenario scenario, boolean legacy,
                                       MockSerialTransport.SelectionReply selectionReply) {
        return new MockAdapter(new MockSerialTransport(scenario, legacy, selectionReply));
    }

    public static SerialTransport hardware() {
        return new AndroidSerialTransport();
    }

    private static final class MockAdapter implements SerialTransport {
        private final MockSerialTransport peer;

        MockAdapter(MockSerialTransport peer) {
            this.peer = peer;
        }

        @Override public ConnectionState state() { return ConnectionState.MOCK_CONNECTED; }
        @Override public void write(byte[] bytes) { peer.write(bytes); }
        @Override public byte[] poll() { return peer.poll(); }
        @Override public int vendFramesSent() { return peer.vendRequests(); }
    }
}
