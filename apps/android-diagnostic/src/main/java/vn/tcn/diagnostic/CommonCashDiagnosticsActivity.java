package vn.tcn.diagnostic;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import tcn.protocol.CashPaymentAdapter;
import tcn.protocol.Frame;
import tcn.protocol.RejectedFrameEvent;
import tcn.protocol.Response;
import vn.tcn.diagnostic.core.DiagnosticController;
import vn.tcn.diagnostic.core.CashRunRequest;
import vn.tcn.diagnostic.core.ActiveCashDiscovery;
import vn.tcn.diagnostic.core.HardwareQuerySession;
import vn.tcn.diagnostic.transport.HardwareQuery;
import vn.tcn.diagnostic.transport.NativeSerialTransport;

/** The Admin entry point delegates to the process that owns Diagnostic UART. */
public final class CommonCashDiagnosticsActivity extends Activity {
    private static final String GUARD = "/data/local/tmp/tcn-diagnostic-guard/cash-run";
    private static final HardwareQuery[] PARAMETERS = {HardwareQuery.BILL_ESCROW, HardwareQuery.LOW_CHANGE_DISABLE_BILL,
        HardwareQuery.PAYMENT_COMMUNICATION_ERROR, HardwareQuery.PAYMENT_ERROR_CODE, HardwareQuery.BILL_TYPE_ENABLE,
        HardwareQuery.MAX_ACCEPT_MONEY, HardwareQuery.NON_MDB_BILL_FACE_VALUE};
    private final NativeSerialTransport uart = new NativeSerialTransport();
    private final Handler main = new Handler();
    private TextView status, report;
    private Button start, stop;
    private volatile boolean paused, busy, stopped;
    private static final java.util.Set<String> consumed = new java.util.HashSet<String>();
    private static final class Halt extends IOException {
        private static final long serialVersionUID = 1L;
        Halt(String message) { super(message); }
    }

    private static String parameterLabel(int parameter) {
        switch (parameter) {
            case 3: return "Cấu hình escrow";
            case 28: return "Giới hạn nhận giấy khi thiếu tiền lẻ";
            case 63: return "Lỗi truyền thông thanh toán";
            case 64: return "Mã lỗi thanh toán";
            case 65: return "Loại giấy được phép";
            case 68: return "Số tiền nhận tối đa";
            case 69: return "Mệnh giá non-MDB";
            default: return null;
        }
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            CashRunRequest request = request();
            boolean ready = request != null && request.ready(NativeSerialTransport.leasePhase(), busy, consumed.contains(request.nonce));
            String selected = getIntent().getStringExtra("cash_query");
            if ("B".equals(selected)) ready &= request != null && request.mode == CashRunRequest.Mode.ACTIVE_PAYMENT;
            if ("G".equals(selected)) ready &= request != null && request.mode == CashRunRequest.Mode.ACTIVE_BALANCE;
            start.setEnabled(ready);
            stop.setEnabled(busy);
            start.setText(request != null && request.active()
                    ? "Xác nhận truy vấn chỉ đọc " + (request.mode == CashRunRequest.Mode.ACTIVE_PAYMENT ? "B" : "G")
                    : "Chạy truy vấn chỉ đọc");
            if (!busy) status.setText(ready ? "Bảo trì đã được duyệt · Chờ xác nhận mở UART"
                    : "Đã khóa UART · Cần phiên bảo trì được duyệt");
            if (!paused) main.postDelayed(this, 500);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(16 * getResources().getDisplayMetrics().density);
        page.setPadding(padding, padding, padding, padding);
        scroll.addView(page);
        setContentView(scroll);
        TextView heading = new TextView(this);
        heading.setText("Chẩn đoán tiền mặt Common");
        heading.setTextSize(24);
        page.addView(heading);
        status = new TextView(this);
        page.addView(status);
        start = new Button(this);
        start.setText("Chạy truy vấn chỉ đọc");
        start.setEnabled(false);
        start.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { begin(); }
        });
        page.addView(start);
        stop = new Button(this);
        stop.setText("Dừng phiên kiểm thử");
        stop.setEnabled(false);
        stop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                stopped = true;
                uart.cancel();
            }
        });
        page.addView(stop);
        report = new TextView(this);
        report.setTextIsSelectable(true);
        report.setText("NOT_TESTED\nUART owner · Chưa xác minh\nMainboard · Chưa đo\nCBA9 · Chưa xác minh\nSố dư · UNKNOWN");
        page.addView(report);
        File[] logs = getFilesDir().listFiles();
        File latest = null;
        if (logs != null) for (File log : logs) {
            if (log.getName().matches("common-cash-[0-9a-f]{32}\\.txt")
                    && (latest == null || log.lastModified() > latest.lastModified())) latest = log;
        }
        if (latest != null) showSavedReport(latest);
    }

    @Override protected void onResume() {
        super.onResume();
        paused = false;
        main.post(refresh);
    }

    @Override protected void onPause() {
        paused = true;
        main.removeCallbacks(refresh);
        uart.cancel();
        super.onPause();
    }

    private void begin() {
        final CashRunRequest current = request();
        if (paused || !start.isEnabled() || current == null
                || !current.ready(NativeSerialTransport.leasePhase(), busy, consumed.contains(current.nonce))) return;
        String selected = getIntent().getStringExtra("cash_query");
        if ("B".equals(selected) && current.mode != CashRunRequest.Mode.ACTIVE_PAYMENT
                || "G".equals(selected) && current.mode != CashRunRequest.Mode.ACTIVE_BALANCE) return;
        consumed.add(current.nonce);
        stopped = false;
        busy = true;
        start.setEnabled(false);
        status.setText("Đang chẩn đoán chỉ đọc");
        new Thread(new Runnable() {
            @Override public void run() { capture(current); }
        }, "common-cash-diagnostics").start();
    }

    private void capture(final CashRunRequest current) {
        final AtomicFile file = new AtomicFile(new File(getFilesDir(), "common-cash-" + current.nonce + ".txt"));
        final StringBuilder text = new StringBuilder("SESSION ").append(current.nonce).append('\n');
        final Observer observer = new Observer(text, current.active(), current.mode == CashRunRequest.Mode.ACTIVE_BALANCE);
        int timeout = current.timeoutSeconds * 1000;
        int baselineMs = current.baselineSeconds * 1000;
        text.append("QUERY_MODE ").append(current.mode).append('\n');
        HardwareQuerySession session = new HardwareQuerySession(new HardwareQuerySession.Link() {
            @Override public void write(HardwareQuery query) throws IOException {
                if (paused || stopped || observer.activity) throw new Halt("Màn hình đã đóng hoặc bo báo hoạt động tiền mặt");
                uart.writeSerial(query);
            }
            @Override public int read(byte[] buffer, int wait) throws IOException {
                if (current.active() && (paused || stopped || observer.activity)) throw new Halt("STOPPED");
                return uart.readSerial(buffer, wait);
            }
            @Override public String counters() { return HardwareBench.readCounters(); }
            @Override public void close() { uart.closeSerial(); }
        }, new DiagnosticController.Clock() {
            @Override public long elapsed() { return SystemClock.elapsedRealtime(); }
            @Override public long wall() { return System.currentTimeMillis(); }
        }, true);
        try {
            if (paused || stopped) throw new Halt("STOPPED");
            uart.openCashInspection(current.nonce);
            int[] configuration = uart.getSerialConfiguration();
            text.append("Termios ").append(Arrays.toString(configuration)).append('\n');
            if (!HardwareBench.matchesQueryConfiguration(configuration)) throw new Halt("UART không khớp 38400/8N1");
            if (current.active() && (configuration.length < 13 || configuration[11] != 1 || configuration[12] != 1)) {
                throw new Halt("UART_CONFIGURATION_UNVERIFIED");
            }
            text.append("READER_PREPARED\n");
            publish(file, text);
            long deadline = SystemClock.elapsedRealtime() + 8000;
            while (!paused && !stopped && NativeSerialTransport.leasePhase() == current.openPhase()
                    && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50);
            }
            int phase = NativeSerialTransport.leasePhase();
            if (paused || stopped || (current.active() ? phase != current.queryPhase() : phase != 4 && phase != 5)) {
                throw new Halt("LEASE_REQUIRED");
            }
            text.append("UART owner vn.tcn.diagnostic PID ").append(android.os.Process.myPid()).append('\n');
            text.append("Connection exclusive · Common 38400/8N1\nPASSIVE_BASELINE ").append(current.baselineSeconds)
                    .append("s\n");
            publish(file, text);
            listen(session, observer, text, baselineMs);
            text.append("Baseline rejected frames ").append(session.rejectedFrames()).append('\n');
            text.append(diagnosticsLine(session));
            text.append("READER_READY\n");
            if (current.active()) {
                String baseline = current.activeBaseline(session, observer.activity, observer.unexpectedBaseline,
                        NativeSerialTransport.leasePhase());
                text.append("BASELINE_RESULT ").append(baseline).append('\n');
                if (!ActiveCashDiscovery.permitsQuery(baseline)) throw new Halt(baseline);
                text.append("ACTIVE_READ_ONLY_DISCOVERY\nQUERY_PENDING\n");
                observer.querying = true;
                publish(file, text);
                HardwareQuerySession.Capture query = ActiveCashDiscovery.query(current, session, baseline,
                        NativeSerialTransport.leasePhase(), observer);
                if (query != null) text.append(query.trace);
                String result = ActiveCashDiscovery.result(session, query, observer.activity, paused || stopped);
                text.append("Mainboard · ").append("RESPONSE_RECEIVED".equals(result) || observer.balance != null
                        && "REVIEW_REQUIRED".equals(result) ? "Phản hồi Common hợp lệ" : "Chưa xác minh phản hồi").append('\n');
                text.append("CBA9 · Chưa xác minh giao thức vật lý\nSố dư · ")
                        .append(observer.balance != null && session.cleanWire() && ("RESPONSE_RECEIVED".equals(result)
                                || "REVIEW_REQUIRED".equals(result)) ? observer.balance + " (giá trị nguyên bản)" : "UNKNOWN").append('\n');
                text.append("SESSION_RESULT ").append(result).append('\n');
                return;
            }
            if (current.mode != CashRunRequest.Mode.FULL) {
                if (paused || !CashRunRequest.independentBaseline(observer.validMachineState, observer.activity,
                        session.rejectedFrames(), session.nativeIoErrors(), NativeSerialTransport.leasePhase())) {
                    throw new Halt("Independent diagnostic baseline or lease not valid");
                }
                text.append("INDEPENDENT_READ_ONLY_DIAGNOSTIC\n");
                publish(file, text);
                if (!step(session, observer, text, file, current.independentQuery(), timeout)) {
                    throw new Halt("NO_VALID_RESPONSE");
                }
                if (session.rejectedFrames() != 0 || session.nativeIoErrors() != 0) {
                    throw new Halt("Independent query contained rejected frames or I/O errors");
                }
                text.append("SESSION_RESULT FINISHED\n");
                return;
            }
            if (!step(session, observer, text, file, HardwareQuery.TEMPERATURE, timeout)) {
                throw new Halt("Chưa có RX18 đủ điều kiện kiểm tra mainboard");
            }
            listen(session, observer, text, 2000);
            if (!step(session, observer, text, file, HardwareQuery.PAYMENT_INFO, timeout) && !observer.paymentTimeout) {
                throw new Halt("Lỗi đọc thông tin thanh toán");
            }
            listen(session, observer, text, 2000);
            if (!step(session, observer, text, file, HardwareQuery.BALANCE, timeout)) {
                throw new Halt("Chưa có RX5 hợp lệ");
            }
            if (observer.activity) throw new Halt("Có hoạt động tiền mặt hoặc số dư dương");
            if (NativeSerialTransport.leasePhase() == 5) {
                for (HardwareQuery query : PARAMETERS) {
                    listen(session, observer, text, 2000);
                    if (!step(session, observer, text, file, query, timeout)) {
                        throw new Halt("Dừng dãy O sau timeout hoặc lỗi");
                    }
                }
            } else {
                text.append("O_SKIPPED · Chưa có phê duyệt firmware và dãy tham số\n");
            }
            text.append("SESSION_RESULT FINISHED\n");
        } catch (IOException failure) {
            text.append("SESSION_RESULT ").append(paused || stopped ? "STOPPED"
                    : observer.activity && current.active() ? "REVIEW_REQUIRED"
                    : failure instanceof Halt ? failure.getMessage()
                    : "IO_ERROR" + HardwareQuerySession.errnoOnly(failure)).append('\n');
        } finally {
            session.close();
            text.append(diagnosticsLine(session));
            text.append("SESSION_CLOSED\n");
            try {
                publish(file, text);
            } catch (IOException failure) {
                android.util.Log.w("TcnCashDiagnostics", "Could not save report");
            }
            busy = false;
        }
    }

    private boolean step(HardwareQuerySession session, Observer observer, StringBuilder trace, AtomicFile file,
                         HardwareQuery query, int timeout) throws IOException {
        HardwareQuerySession.Capture capture = session.query(query, timeout, observer);
        trace.append(query.name());
        String parameter = parameterLabel(query.parameterId());
        if (parameter != null) trace.append(" · ").append(parameter);
        trace.append('\n').append(capture.trace);
        if (query == HardwareQuery.TEMPERATURE && "RESPONSE_RECEIVED".equals(capture.result)){
            trace.append("Mainboard RX18 · ").append(capture.temperature).append('\n');
        }
        observer.paymentTimeout = query == HardwareQuery.PAYMENT_INFO && "TIMEOUT".equals(capture.result);
        trace.append(diagnosticsLine(session));
        publish(file, trace);
        if (observer.activity) throw new Halt("Bo báo hoạt động tiền mặt hoặc số dư dương");
        return "RESPONSE_RECEIVED".equals(capture.result);
    }

    private void listen(HardwareQuerySession session, Observer observer, StringBuilder trace,int duration) throws IOException {
        long end = SystemClock.elapsedRealtime() + duration;
        while (!paused && !stopped && !observer.activity && SystemClock.elapsedRealtime() < end) {
            trace.append(session.pollBoardEvents(observer));
            if (trace.length() > 250000) throw new Halt("Trace vượt giới hạn");
            SystemClock.sleep(30);
        }
        if (paused || stopped || observer.activity) throw new Halt("Phiên đã đóng hoặc bo báo hoạt động tiền mặt");
    }

    private void showSavedReport(File latest) {
        try {
            BufferedReader reader = new BufferedReader(new FileReader(latest));
            try {
                StringBuilder saved = new StringBuilder();
                String line;
                while (saved.length() < 260000 && (line = reader.readLine()) != null) saved.append(line).append('\n');
                report.setText(saved.toString());
            } finally {
                reader.close();
            }
        } catch (IOException missing) {
            android.util.Log.w("TcnCashDiagnostics", "Could not read saved report");
        }
    }

    private void publish(AtomicFile file, StringBuilder trace) throws IOException {
        final String snapshot = trace.toString();
        main.post(new Runnable() {
            @Override public void run() { if (!isFinishing()) report.setText(snapshot); }
        });
        FileOutputStream output = file.startWrite();
        try {
            output.write(snapshot.getBytes("UTF-8"));
            file.finishWrite(output);
        } catch (IOException failure) {
            file.failWrite(output);
            throw failure;
        }
    }

    /** nonce, per-query timeout 1-15s, and initial passive baseline 45-60s. */
    private static CashRunRequest request() {
        try {
            BufferedReader input = new BufferedReader(new FileReader(GUARD));
            try {
                return CashRunRequest.parse(input.readLine());
            } finally {
                input.close();
            }
        } catch (IOException absent) {
            return null;
        }
    }

    /** Raw RX bytes, valid/rejected frame counts, last rejection, last RX code/checksum/time, native I/O errors. */
    private static String diagnosticsLine(HardwareQuerySession session) {
        Response last = session.lastResponse();
        RejectedFrameEvent lastRejected = session.lastRejectedFrame();
        long lastRxAt = session.lastRxTimestampMillis();
        return "DIAG rawRxBytes=" + session.rxBytesTotal() + " validFrames=" + session.validFrames()
                + " rejectedFrames=" + session.rejectedFrames()
                + " lastRejectionReason=" + (lastRejected != null ? lastRejected.reason : "-")
                + " rxCode=" + (last != null ? HardwareQuerySession.safeCode(last) : "-")
                + " checksum=" + (last != null ? Frame.checksum(last.frame.payload) : "-")
                + " lastRxAt=" + (lastRxAt > 0
                        ? new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(new Date(lastRxAt)) : "-")
                + " nativeIoErrors=" + session.nativeIoErrors() + "\n";
    }

    private static final class Observer implements HardwareQuerySession.RxObserver {
        final StringBuilder trace;
        boolean activity, paymentTimeout;
        boolean validMachineState;
        final boolean active, readsBalance;
        boolean unexpectedBaseline, querying;
        String balance;

        Observer(StringBuilder trace, boolean active, boolean readsBalance) {
            this.trace = trace;
            this.active = active;
            this.readsBalance = readsBalance;
        }

        @Override public void receive(Response response) {
            if (response.kind == Response.Kind.MACHINE_STATE) {
                if (response.machineStateSubtype() == 15) validMachineState = false;
                else validMachineState |= CashRunRequest.isIdleMachineState(response);
            }
            CashPaymentAdapter.Observation cash = CashPaymentAdapter.decode(response);
            if (active) {
                if (!querying && !CashRunRequest.isIdleMachineState(response)) unexpectedBaseline = true;
                if (querying && readsBalance && response.kind == Response.Kind.BALANCE && cash != null) {
                    String received = response.field(1);
                    if (balance == null) balance = received;
                    else if (!balance.equals(received)) activity = true;
                }
                switch (response.kind) {
                    case COIN_CHANGE: case BILL_CHANGE: case CANCEL_PAYMENT: case REFUND:
                    case SELECTED: case OFFLINE_SELECTION: case REMOTE_RESULT:
                        activity = true;
                        break;
                    default: break;
                }
            }
            if (cash != null && cash.balance != null && cash.balance.signum() > 0
                    || response.kind == Response.Kind.BILL_INPUT || response.kind == Response.Kind.COIN_INPUT
                    || response.kind == Response.Kind.CASH_RESULT) {
                if (!activity) trace.append("CASH_ACTIVITY_DETECTED\n");
                activity = true;
            }
        }
    }
}
