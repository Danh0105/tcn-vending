package vn.tcn.diagnostic.core;

import java.nio.charset.Charset;

public final class SerialEvent {
    public enum Kind { TX, RX_CHUNK, FRAME, REJECTED, STATE, INFO }

    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final String HEX = "0123456789ABCDEF";
    public final long timestampMs;
    public final Kind kind;
    public final String text;
    public final String hex;

    public SerialEvent(long timestampMs, Kind kind, String detail, byte[] bytes) {
        this.timestampMs = timestampMs;
        this.kind = kind;
        text = bytes == null ? detail : new String(bytes, ASCII);
        StringBuilder formatted = new StringBuilder();
        if (bytes != null) {
            for (byte byteValue : bytes) {
                int value = byteValue & 0xff;
                if (formatted.length() > 0) {
                    formatted.append(' ');
                }
                formatted.append(HEX.charAt(value >> 4));
                formatted.append(HEX.charAt(value & 15));
            }
        }
        hex = formatted.toString();
    }
}
