package vn.tcn.diagnostic.core;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Bounded MOCK trace kept on the diagnostic worker. */
public final class DiagnosticLogger {
    private static final int CAPACITY = 160;
    private final ArrayDeque<SerialEvent> events = new ArrayDeque<SerialEvent>();

    public void record(SerialEvent event) {
        if (events.size() == CAPACITY) {
            events.removeFirst();
        }
        events.addLast(event);
    }

    public void clear() { events.clear(); }

    public List<SerialEvent> snapshot() { return new ArrayList<SerialEvent>(events); }

    public static String format(List<SerialEvent> events, boolean includeHex) {
        StringBuilder log = new StringBuilder();
        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US);
        for (SerialEvent event : events) {
            log.append(time.format(new Date(event.timestampMs))).append(" [MOCK ")
                    .append(event.kind).append("] ").append(event.text).append('\n');
            if (includeHex && !event.hex.isEmpty()) {
                log.append("HEX ").append(event.hex).append('\n');
            }
        }
        return log.toString();
    }
}
