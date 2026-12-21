package vn.tcn.diagnostic.core;

import tcn.protocol.RejectedFrameEvent;

/** Single-query policy. The caller supplies an audited native transport and owns the session lifetime. */
public final class ActiveCashDiscovery {
    private ActiveCashDiscovery() {}

    public static boolean permitsQuery(String baseline) {
        return "PASSIVE_SILENT".equals(baseline) || "PASSIVE_IDLE".equals(baseline);
    }

    public static HardwareQuerySession.Capture query(CashRunRequest request, HardwareQuerySession session,
            String baseline, int phase, HardwareQuerySession.RxObserver observer) {
        try {
            if (!request.active() || phase != CashRunRequest.ACTIVE_QUERY || !permitsQuery(baseline)) return null;
            return session.query(request.independentQuery(), request.timeoutSeconds * 1000, observer);
        } finally {
            session.close();
        }
    }

    public static String result(HardwareQuerySession session, HardwareQuerySession.Capture capture,
            boolean activity, boolean stopped) {
        if (activity) return "REVIEW_REQUIRED";
        if (stopped) return "STOPPED";
        if (session.nativeIoErrors() != 0) return "IO_ERROR";
        if (session.lastRejectedFrame() != null
                && session.lastRejectedFrame().reason == RejectedFrameEvent.Reason.INVALID_CHECKSUM) return "INVALID_CHECKSUM";
        if (!session.cleanWire()) return "INVALID_RESPONSE";
        if (capture == null) return "LEASE_REQUIRED";
        if ("RESPONSE_RECEIVED".equals(capture.result)) return "RESPONSE_RECEIVED";
        return "TIMEOUT".equals(capture.result) ? "QUERY_TIMEOUT" : "INVALID_RESPONSE";
    }
}
