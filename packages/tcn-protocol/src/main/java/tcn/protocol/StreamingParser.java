package tcn.protocol;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One parser per byte stream. Callers serialize access. */
public final class StreamingParser {
    private static final int DEFAULT_EVENT_LOG_LIMIT = 200;
    private static final char[] HEX_DIGITS = "0123456789ABCDEF".toCharArray();

    private final StringBuilder candidate = new StringBuilder();
    private final int maxFrameBytes;
    private final int eventLogLimit;
    private final ArrayDeque<RejectedFrameEvent> events = new ArrayDeque<RejectedFrameEvent>();
    private int dollars;
    private int percents;
    private boolean inside;
    private long rejectedFrames;

    public StreamingParser() {
        this(8192);
    }

    public StreamingParser(int maxFrameBytes) {
        this(maxFrameBytes, DEFAULT_EVENT_LOG_LIMIT);
    }

    /** eventLogLimit bounds how many RejectedFrameEvent entries are retained (oldest evicted first). */
    public StreamingParser(int maxFrameBytes, int eventLogLimit) {
        if (maxFrameBytes < 12) {
            throw new IllegalArgumentException("Frame limit is too small");
        }
        if (eventLogLimit < 1) {
            throw new IllegalArgumentException("Event log limit is too small");
        }
        this.maxFrameBytes = maxFrameBytes;
        this.eventLogLimit = eventLogLimit;
    }

    public long rejectedFrames() {
        return rejectedFrames;
    }

    /** True while a header has started but the frame has not yet terminated with %%%. */
    public boolean hasPartialFrame() {
        return inside;
    }

    /** Snapshot of retained rejection diagnostics, oldest first. Never affects parsing. */
    public List<RejectedFrameEvent> rejectedFrameEvents() {
        return Collections.unmodifiableList(new ArrayList<RejectedFrameEvent>(events));
    }

    public List<Frame> feed(byte[] bytes) {
        tcnRxPairTrace.accept(bytes, 0, (bytes == null ? 0 : bytes.length));

        List<Frame> frames = new ArrayList<Frame>();
        for (byte value : bytes) {
            char c = (char) (value & 0xff);
            if (inside && candidate.length() == Frame.START.length() && c == '$') {
                continue;
            }
            dollars = c == '$' ? dollars + 1 : 0;
            if (dollars == 3) {
                if (inside) {
                    rejectedFrames++;
                    record(RejectedFrameEvent.Reason.HEADER_RESYNC, candidate.toString(), null, null, null);
                }
                candidate.setLength(0);
                candidate.append(Frame.START);
                inside = true;
                percents = 0;
                dollars = 0;
                continue;
            }
            if (!inside) {
                continue;
            }
            candidate.append(c);
            percents = c == '%' ? percents + 1 : 0;
            if (candidate.length() > maxFrameBytes) {
                rejectedFrames++;
                record(RejectedFrameEvent.Reason.FRAME_TOO_LONG, candidate.toString(), null, null, null);
                clearCandidate();
            } else if (percents == 3) {
                String wire = candidate.toString();
                try {
                    frames.add(Frame.parse(wire));
                } catch (IllegalArgumentException invalid) {
                    rejectedFrames++;
                    recordParseFailure(wire, invalid.getMessage());
                }
                clearCandidate();
            }
        }
        return frames;
    }

    private void clearCandidate() {
        candidate.setLength(0);
        inside = false;
        percents = 0;
    }

    private void recordParseFailure(String wire, String exceptionMessage) {
        RejectedFrameEvent.Reason reason = RejectedFrameEvent.Reason.MALFORMED_FRAME;
        String expectedChecksum = null;
        String actualChecksum = null;
        if (wire.startsWith(Frame.START) && wire.endsWith(Frame.END)) {
            int separator = wire.lastIndexOf('|');
            if (separator >= Frame.START.length()) {
                String payload = wire.substring(Frame.START.length(), separator + 1);
                String received = wire.substring(separator + 1, wire.length() - Frame.END.length());
                expectedChecksum = Frame.checksum(payload);
                actualChecksum = received;
                if (!structurallyValid(payload)) {
                    reason = RejectedFrameEvent.Reason.MALFORMED_FRAME;
                } else if (hasInvalidAscii(payload)) {
                    reason = RejectedFrameEvent.Reason.INVALID_ASCII;
                } else {
                    reason = RejectedFrameEvent.Reason.INVALID_CHECKSUM;
                }
            }
        }
        record(reason, wire, expectedChecksum, actualChecksum, exceptionMessage);
    }

    /** Mirrors Frame's own structural checks (not the ASCII range) so the reported reason matches its real decision. */
    private static boolean structurallyValid(String payload) {
        return payload.length() >= 3 && payload.charAt(0) == '|' && payload.charAt(1) != '|'
                && payload.endsWith("|") && !payload.contains(Frame.START) && !payload.contains(Frame.END);
    }

    private static boolean hasInvalidAscii(String payload) {
        for (int i = 0; i < payload.length(); i++) {
            char c = payload.charAt(i);
            if (c < ' ' || c > '~') {
                return true;
            }
        }
        return false;
    }

    private void record(RejectedFrameEvent.Reason reason, String candidateText, String expectedChecksum,
            String actualChecksum, String exceptionMessage) {
        events.addLast(new RejectedFrameEvent(reason, candidateText, hex(candidateText), candidateText.length(),
                expectedChecksum, actualChecksum, exceptionMessage, System.currentTimeMillis(), System.nanoTime()));
        while (events.size() > eventLogLimit) {
            events.removeFirst();
        }
    }

    private static String hex(String raw) {
        char[] out = new char[raw.length() * 2];
        for (int i = 0; i < raw.length(); i++) {
            int value = raw.charAt(i) & 0xff;
            out[i * 2] = HEX_DIGITS[value >>> 4];
            out[i * 2 + 1] = HEX_DIGITS[value & 0xf];
        }
        return new String(out);
    }

    // Non-authoritative diagnostic copy. Never pass these results to payment logic.
    private final TcnRxPairTrace tcnRxPairTrace = new TcnRxPairTrace();
    private static final class TcnRxPairTrace {
        private final StringBuilder buf = new StringBuilder();
        void accept(byte[] a, int off, int len) {
            if (a == null || off < 0 || len < 0 || off > a.length-len) return;
            try {
                for (int i=off; i<off+len; i++) {
                    int c=a[i]&255;
                    if (c<32 || c>126 || buf.length()>=1024) buf.setLength(0);
                    if (c<32 || c>126 || (buf.length()==0 && c!=36)) continue;
                    buf.append((char)c);
                    int n=buf.length();
                    if (n<3 || buf.charAt(n-2)!=c || buf.charAt(n-3)!=c) continue;
                    if (c==36) { buf.setLength(0); buf.append("$$$"); }
                    if (c==37) {
                        String line=buf.substring(0,n-3);
                        buf.setLength(0);
                        if (line.startsWith("$$$|22|") || line.startsWith("$$$|23|"))
                            decode(line.substring(3));
                    }
                }
            } catch (RuntimeException ignored) { buf.setLength(0); }
        }
        private static void decode(String raw) {
            String tag="TCNPAIR RX"+raw.substring(1,3)+" ";
            int count=0, cut=-1, total=0;
            for (int i=0;i<raw.length();i++) total+=raw.charAt(i);
            for (int i=raw.length()-1;i>=4 && i>=raw.length()-6;i--) {
                char c=raw.charAt(i);
                if (c<'0' || c>'9') break;
                total-=c;
                if (Integer.toString(total).equals(raw.substring(i))) { cut=i; count++; }
            }
            if (count!=1) {
                System.out.println(tag+"checksum matches="+count+" length="+raw.length());
                return;
            }
            String body=raw.substring(0,cut);
            boolean sep=body.endsWith("|");
            String[] fields=body.substring(1,body.length()-(sep?1:0)).split("\\|",-1);
            StringBuilder log=new StringBuilder(tag).append("sum=").append(raw.substring(cut))
                .append(sep?" separate":" attached").append(" fields=").append(fields.length);
            for(int k=1;k<fields.length && k<=32;k++) {
                String v=fields[k];
                log.append(" f").append(k+1).append('=');
                if ((raw.startsWith("|22|") && k == 5) || v.matches("[0-9]{1,6}(\\*[0-9]{1,6})?")) log.append(v);
                else log.append("[len=").append(v.length()).append(']');
            }
            System.out.println(log.toString());
        }
    }
}
