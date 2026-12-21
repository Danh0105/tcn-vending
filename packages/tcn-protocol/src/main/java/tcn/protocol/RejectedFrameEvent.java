package tcn.protocol;

/**
 * One candidate frame StreamingParser rejected, captured for diagnostics only.
 * Recording an event never changes whether the candidate was accepted.
 */
public final class RejectedFrameEvent {
    public enum Reason { HEADER_RESYNC, FRAME_TOO_LONG, INVALID_CHECKSUM, MALFORMED_FRAME, INVALID_ASCII }

    public final Reason reason;
    public final String rawCandidate;
    public final String rawHex;
    public final int frameLength;
    public final String expectedChecksum;
    public final String actualChecksum;
    public final String exceptionMessage;
    public final long timestampMillis;
    public final long monotonicNanos;

    RejectedFrameEvent(Reason reason, String rawCandidate, String rawHex, int frameLength,
            String expectedChecksum, String actualChecksum, String exceptionMessage,
            long timestampMillis, long monotonicNanos) {
        this.reason = reason;
        this.rawCandidate = rawCandidate;
        this.rawHex = rawHex;
        this.frameLength = frameLength;
        this.expectedChecksum = expectedChecksum;
        this.actualChecksum = actualChecksum;
        this.exceptionMessage = exceptionMessage;
        this.timestampMillis = timestampMillis;
        this.monotonicNanos = monotonicNanos;
    }
}
