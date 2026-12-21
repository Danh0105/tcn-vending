package tcn.protocol.mdb;

/** Source-confirmed commands. The hardware probe can only transmit QUERY_PAPER. */
public enum TcnMdbBridgeCommand {
    QUERY_PAPER(0x48, 0x0C), QUERY_COIN(0x49, 0x0C),
    ENABLE_PAPER(0x46, 1, 255, 255), DISABLE_PAPER(0x46, 0, 0, 0),
    ENABLE_COIN(0x47, 1, 255, 255), DISABLE_COIN(0x47, 0, 0, 0);

    private final TcnMdbBridgeCodec.Frame frame;

    TcnMdbBridgeCommand(int command, int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) bytes[i] = (byte) values[i];
        frame = TcnMdbBridgeCodec.encode(command, bytes);
    }

    public TcnMdbBridgeCodec.Frame frame() { return frame; }
}
