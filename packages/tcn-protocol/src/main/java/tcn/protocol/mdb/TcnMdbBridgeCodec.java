package tcn.protocol.mdb;

import java.util.Arrays;

/** Binary framing of the TCN MDB Bridge Protocol. */
public final class TcnMdbBridgeCodec {
    static final int MAX_WIRE = 258;
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private TcnMdbBridgeCodec() {}

    public static final class Frame {
        private final byte[] wire;

        private Frame(byte[] wire) { this.wire = wire; }

        public int command() { return wire[0] & 255; }
        public int length() { return wire[1] & 255; }
        public int data(int index) {
            if (index < 0 || index >= length()) throw new IndexOutOfBoundsException();
            return wire[index + 2] & 255;
        }
        public int checksum() { return wire[wire.length - 1] & 255; }
        public byte[] bytes() { return wire.clone(); }
        public String hex() { return TcnMdbBridgeCodec.hex(wire); }
    }

    public static Frame encode(int command, byte... data) {
        if ((command & ~255) != 0 || data.length < 1 || data.length > 255) {
            throw new IllegalArgumentException("Invalid bridge command or length");
        }
        byte[] wire = new byte[data.length + 3];
        wire[0] = (byte) command;
        wire[1] = (byte) data.length;
        System.arraycopy(data, 0, wire, 2, data.length);
        wire[wire.length - 1] = (byte) checksum(wire, wire.length - 1);
        return new Frame(wire);
    }

    public static Frame decode(byte[] wire) {
        if (wire.length < 4 || (wire[1] & 255) + 3 != wire.length) {
            throw new IllegalArgumentException("Invalid bridge frame length");
        }
        if (checksum(wire, wire.length - 1) != (wire[wire.length - 1] & 255)) {
            throw new IllegalArgumentException("Invalid bridge checksum");
        }
        return new Frame(Arrays.copyOf(wire, wire.length));
    }

    private static int checksum(byte[] data, int count) {
        int sum = 0;
        for (int i = 0; i < count; i++) sum += data[i] & 255;
        return sum & 255;
    }

    public static boolean responseCommand(int command) {
        return command >= 0x41 && command <= 0x4F || command >= 0x53 && command <= 0x57
                || command == 0x59 || command == 0x5A;
    }

    public static String hex(byte[] data) {
        char[] text = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int value = data[i] & 255;
            text[i * 2] = HEX[value >>> 4];
            text[i * 2 + 1] = HEX[value & 15];
        }
        return new String(text);
    }

    public static byte[] parseHex(String text) {
        String compact = text.replace(" ", "");
        if ((compact.length() & 1) != 0) throw new IllegalArgumentException("Odd HEX length");
        byte[] result = new byte[compact.length() / 2];
        for (int i = 0; i < result.length; i++) {
            int high = Character.digit(compact.charAt(i * 2), 16);
            int low = Character.digit(compact.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) throw new IllegalArgumentException("Invalid HEX");
            result[i] = (byte) (high * 16 + low);
        }
        return result;
    }
}
