package vn.tcn.diagnostic;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import tcn.protocol.Frame;
import tcn.protocol.MotorTestSession;
import tcn.protocol.MotorTestSession.MotorState;
import tcn.protocol.Response;
import vn.tcn.diagnostic.core.DiagnosticController;
import vn.tcn.diagnostic.core.HardwareQuerySession;
import vn.tcn.diagnostic.core.SerialEvent;
import vn.tcn.diagnostic.transport.ConnectionState;
import vn.tcn.diagnostic.transport.HardwareQuery;
import vn.tcn.diagnostic.transport.NativeSerialTransport;

/** Worker owned by the application. No construction or startup opens UART. */
final class HardwareBench {
    private static final String UART_TAG = "TcnUart";
    private static final int MAX_IDLE_EVENT_TRACE = 16384;
    interface Observer { void update(Snapshot state); }

    static final class Snapshot {
        ConnectionState connection = ConnectionState.HARDWARE_LOCKED;
        String detail = "Chưa có lease bảo trì nào";
        String config = "KHÔNG RÕ · cần kiểm tra độc quyền";
        String counters = "Chưa có phiên phần cứng nào";
        String trace = "";
        String slots = "";
        String temperature = "";
        String firmware = "";
        boolean queryReady;
        boolean busy;
        MotorInventory inventory;
        MotorState motorState = MotorState.IDLE;
        int armedSlot;
        boolean motorAcknowledged;
        boolean motorObserved;
        String motorFault;
        String motorHistory = "";

        Snapshot() {}

        Snapshot(Snapshot source) {
            connection = source.connection;
            detail = source.detail;
            config = source.config;
            counters = source.counters;
            trace = source.trace;
            slots = source.slots;
            temperature = source.temperature;
            firmware = source.firmware;
            queryReady = source.queryReady;
            busy = source.busy;
            inventory = source.inventory;
            motorState = source.motorState;
            armedSlot = source.armedSlot;
            motorAcknowledged = source.motorAcknowledged;
            motorObserved = source.motorObserved;
            motorFault = source.motorFault;
            motorHistory = source.motorHistory;
        }
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler worker;
    private final NativeSerialTransport transport = new NativeSerialTransport();
    private final Snapshot current = new Snapshot();
    private final AtomicInteger requestGeneration = new AtomicInteger();
    private final AtomicBoolean queryPending = new AtomicBoolean();
    private Observer observer;
    private Snapshot latest = new Snapshot();
    private HardwareQuerySession session;
    private int[] measured;
    private int idleEventTraceLength;
    private final MotorHistoryRepository motorHistory;
    private MotorTestSession motor = new MotorTestSession();
    private long motorStarted;

    private final Runnable recheck = new Runnable() {
        @Override public void run() {
            ConnectionState before = current.connection;
            int previousArm = current.armedSlot;
            updateConnection();
            boolean changed = before != current.connection || previousArm != current.armedSlot;
            if (current.connection == ConnectionState.HARDWARE_QUERY_ONLY && session != null) {
                try {
                    motor.tick(SystemClock.elapsedRealtime());
                    if (motor.state() == MotorState.TIMEOUT) {
                        shut("Hết giờ chờ kết quả motor · phiên đã đóng");
                        publish();
                        return;
                    }
                    String events = session.pollBoardEvents(new HardwareQuerySession.RxObserver() {
                        @Override public void receive(Response response) { receiveMotor(response); }
                    });
                    if (motor.state() == MotorState.TIMEOUT) {
                        shut("Hết giờ chờ kết quả motor · phiên đã đóng");
                        publish();
                        return;
                    }
                    if (!events.isEmpty() && idleEventTraceLength < MAX_IDLE_EVENT_TRACE) {
                        idleEventTraceLength += events.length();
                        current.trace += events;
                        persistCapture();
                        changed = true;
                    }
                    if (motor.state() == MotorState.SUCCESS || motor.state() == MotorState.FAILED) {
                        shut("Đã ghi nhận quan sát motor · phiên đã đóng");
                        changed = true;
                    }
                } catch (IOException failure) {
                    shut("RX rảnh đã dừng · " + failure.getMessage());
                    changed = true;
                }
            }
            if (changed) publish();
            if (current.connection != ConnectionState.HARDWARE_LOCKED) worker.postDelayed(this, 250);
        }
    };

    HardwareBench(Context context) {
        this.context = context;
        motorHistory = new MotorHistoryRepository(context.getFilesDir());
        HandlerThread thread = new HandlerThread("tcn-hardware");
        thread.start();
        worker = new Handler(thread.getLooper());
        worker.post(new Runnable() {
            @Override public void run() {
                try { current.inventory = MotorInventory.read(); }
                catch (IOException unavailable) { Log.i(UART_TAG, "Motor inventory unavailable"); }
                refreshMotorHistory();
                publish();
            }
        });
    }

    void observe(Observer next) {
        observer = next;
        next.update(latest);
    }

    void remove(Observer previous) {
        if (observer == previous) observer = null;
    }

    void connect() {
        final int generation = requestGeneration.get();
        Log.i(UART_TAG, "operator confirmed open request generation=" + generation);
        worker.post(new Runnable() {
            @Override public void run() {
                if (generation != requestGeneration.get() || current.connection != ConnectionState.HARDWARE_LOCKED) {
                    Log.i(UART_TAG, "open skipped state=" + current.connection + " generation=" + generation);
                    return;
                }
                try {
                    transport.openSerial(true);
                    if (generation != requestGeneration.get()) {
                        shut("Đã hủy kiểm tra");
                        publish();
                        return;
                    }
                    measured = transport.getSerialConfiguration();
                    motor = new MotorTestSession();
                    motorStarted = 0;
                    updateMotor();
                    current.config = format(measured);
                    current.counters = readCounters();
                    idleEventTraceLength = 0;
                    session = new HardwareQuerySession(new HardwareQuerySession.Link() {
                        @Override public void write(HardwareQuery query) throws IOException { transport.writeSerial(query); }
                        @Override public int read(byte[] data, int wait) throws IOException {
                            return transport.readSerial(data, wait);
                        }
                        @Override public String counters() { return readCounters(); }
                        @Override public void close() { transport.closeSerial(); }
                    }, new DiagnosticController.Clock() {
                        @Override public long elapsed() { return SystemClock.elapsedRealtime(); }
                        @Override public long wall() { return System.currentTimeMillis(); }
                    });
                    updateConnection();
                    worker.removeCallbacks(recheck);
                    worker.postDelayed(recheck, 250);
                } catch (IOException failure) {
                    Log.w(UART_TAG, "open or inspection failed", failure);
                    shut(failure.getMessage());
                } catch (LinkageError failure) {
                    shut("Thư viện native không khả dụng");
                    Log.e(DiagnosticApplication.TAG, "Native serial load failed", failure);
                }
                publish();
            }
        });
    }

    void send(final HardwareQuery query) {
        if (!queryPending.compareAndSet(false, true)) return;
        final int generation = requestGeneration.get();
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    updateConnection();
                    if (generation != requestGeneration.get() || !current.queryReady || session == null
                            || motor.state() != MotorState.IDLE) {
                        publish();
                        return;
                    }
                    current.busy = true;
                    publish();
                    HardwareQuerySession.Capture capture = session.query(query);
                    if (!capture.trace.isEmpty()) {
                        current.trace += capture.trace + "\n";
                        if (!capture.slots.isEmpty()) current.slots = capture.slots;
                        if (!capture.temperature.isEmpty()) current.temperature = capture.temperature;
                        if (!capture.firmware.isEmpty()) current.firmware = capture.firmware;
                        current.counters = readCounters();
                        persistCapture();
                    }
                    updateConnection();
                    current.detail = capture.result;
                } finally {
                    current.busy = false;
                    queryPending.set(false);
                    publish();
                }
            }
        });
    }

    void sendMotor(final int slot) {
        final int generation = requestGeneration.get();
        worker.post(new Runnable() {
            @Override public void run() {
                updateConnection();
                if (generation != requestGeneration.get() || !current.queryReady || current.armedSlot != slot
                        || current.inventory == null || motor.state() != MotorState.IDLE) {
                    publish();
                    return;
                }
                Integer workStatus = current.inventory.slots.get(slot);
                if (workStatus == null) return;
                try {
                    Frame frame = motor.prepare(slot, current.inventory.firmware, workStatus);
                    motorHistory.append(stamp() + " TX intent slot=" + slot + " ASCII " + frame.wire + " HEX "
                            + new SerialEvent(0, SerialEvent.Kind.TX, null, frame.bytes()).hex
                            + " checksum " + Frame.checksum(frame.payload));
                    if (generation != requestGeneration.get()) throw new IOException("Phiên motor bị hủy trước khi gửi");
                    motorStarted = SystemClock.elapsedRealtime();
                    motor.begin(motorStarted);
                    transport.testMotor(slot);
                    motor.sent();
                    appendMotor("TX đã được transport chấp nhận · chưa xác minh chuyển động");
                } catch (IOException failure) {
                    Log.w(UART_TAG, "Motor transport stopped", failure);
                    shut(failure.getMessage());
                } catch (IllegalStateException denied) {
                    shut(denied.getMessage());
                }
                updateMotor();
                publish();
            }
        });
    }

    void observeMotor(final boolean moved) {
        worker.post(new Runnable() {
            @Override public void run() {
                if (motor.state() != MotorState.WAITING_RESULT || motor.observationRecorded()) return;
                motor.observe(moved, SystemClock.elapsedRealtime());
                if (motor.observationRecorded()) appendMotor(moved ? "Kỹ thuật viên xác nhận có chuyển động" : "Kỹ thuật viên xác nhận không có chuyển động");
                if (motor.state() != MotorState.WAITING_RESULT) shut("Đã ghi nhận quan sát motor · phiên đã đóng");
                updateMotor();
                publish();
            }
        });
    }

    private void receiveMotor(Response response) {
        boolean before = motor.acknowledged();
        String oldFault = motor.fault();
        motor.receive(response, SystemClock.elapsedRealtime());
        if (motor.acknowledged() != before || (motor.fault() != null && !motor.fault().equals(oldFault))) {
            appendMotor("RX checksum hợp lệ ASCII " + response.frame.wire + " HEX "
                    + new SerialEvent(0, SerialEvent.Kind.FRAME, null, response.frame.bytes()).hex);
            updateMotor();
        }
    }

    private void updateMotor() {
        current.motorState = motor.state();
        current.motorAcknowledged = motor.acknowledged();
        current.motorObserved = motor.observationRecorded();
        current.motorFault = motor.fault();
    }

    private void appendMotor(String event) {
        try { motorHistory.append(stamp() + " " + event); }
        catch (IOException failure) { Log.w(UART_TAG, "Motor history write failed", failure); }
        refreshMotorHistory();
    }

    private void refreshMotorHistory() {
        try { current.motorHistory = motorHistory.recent(); }
        catch (IOException failure) { Log.w(UART_TAG, "Motor history read failed", failure); }
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(new Date());
    }

    void disconnect() {
        disconnect("operator requested close");
    }

    void disconnect(String reason) {
        Log.i(UART_TAG, reason);
        requestGeneration.incrementAndGet();
        transport.cancel();
        worker.post(new Runnable() {
            @Override public void run() {
                if (current.connection != ConnectionState.HARDWARE_LOCKED) {
                    shut("Đã ngắt kết nối · cần review bảo trì trước khi mở lại");
                    publish();
                }
            }
        });
    }

    private void updateConnection() {
        ConnectionState before = current.connection;
        current.connection = transport.getConnectionState();
        if (before != current.connection) Log.i(UART_TAG, "state " + before + " -> " + current.connection);
        current.queryReady = current.connection == ConnectionState.HARDWARE_QUERY_ONLY
                && matchesQueryConfiguration(measured);
        current.armedSlot = current.queryReady ? transport.armedMotorSlot() : 0;
        if (current.connection == ConnectionState.HARDWARE_LOCKED && before != current.connection) {
            shut("Lease sở hữu đã hết · UART đã đóng");
        } else if (current.connection == ConnectionState.HARDWARE_INSPECTING) {
            current.detail = "Đang chờ root kiểm tra FD sau khi mở";
        } else if (current.connection == ConnectionState.HARDWARE_QUERY_ONLY) {
            current.detail = current.queryReady ? "Root đã làm mới kiểm tra · chỉ C/D"
                    : "Cấu hình UART kế thừa khác biệt · truy vấn bị chặn";
        }
    }

    static boolean matchesQueryConfiguration(int[] data) {
        return data != null && data[0] == 38400 && data[1] == 8 && data[2] == 0 && data[3] == 1
                && data[4] == 0 && data[5] == 0 && data[6] == 0 && data[7] == 0 && data[10] == 0;
    }

    private void shut(String detail) {
        motor.transportLost();
        if (motorStarted != 0) {
            appendMotor("Kết quả " + motor.state() + " elapsed=" + (SystemClock.elapsedRealtime() - motorStarted)
                    + "ms drop=" + motor.dropSensor());
            motorStarted = 0;
        }
        updateMotor();
        if (session != null) session.close();
        transport.closeSerial();
        session = null;
        current.connection = ConnectionState.HARDWARE_LOCKED;
        current.queryReady = false;
        current.armedSlot = 0;
        current.busy = false;
        current.detail = detail;
        worker.removeCallbacks(recheck);
    }

    private void publish() {
        final Snapshot state = new Snapshot(current);
        main.post(new Runnable() {
            @Override public void run() {
                latest = state;
                if (observer != null) observer.update(state);
            }
        });
    }

    private void persistCapture() {
        File temporary = new File(context.getFilesDir(), "hardware-last.tmp");
        try {
            FileOutputStream file = new FileOutputStream(temporary);
            try {
                file.write(("Dữ liệu transport PHẦN CỨNG\nUART " + current.config + "\n" + current.trace)
                        .getBytes(Charset.forName("UTF-8")));
            } finally {
                file.close();
            }
            if (!temporary.renameTo(new File(context.getFilesDir(), "hardware-last.txt"))) {
                throw new IOException("Rename failed");
            }
        } catch (IOException error) {
            Log.w(DiagnosticApplication.TAG, "Could not persist hardware capture", error);
        }
    }

    static String readCounters() {
        try {
            BufferedReader reader = new BufferedReader(new FileReader("/proc/tty/driver/IMX-uart"));
            try {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().startsWith("1:")) {
                        int tx = line.indexOf("tx:");
                        return tx >= 0 ? line.substring(tx).trim() : "KHÔNG RÕ · không có bộ đếm trong driver";
                    }
                }
            } finally {
                reader.close();
            }
        } catch (IOException unavailable) {
            return "KHÔNG RÕ · procfs không khả dụng cho UID của app";
        }
        return "KHÔNG RÕ · thiếu dòng chính";
    }

    private static String format(int[] data) {
        String baud = data[0] == 38400 ? "38400" : "khác";
        String parity = data[2] == 0 ? "không" : data[2] == 1 ? "lẻ" : "chẵn";
        return baud + " baud · " + data[1] + " bit dữ liệu · parity " + parity + " · " + data[3] + " stop bit"
                + "\nRTS/CTS " + data[4] + " · IXON " + data[5] + " · IXOFF " + data[6] + " · IXANY " + data[7]
                + "\nVMIN " + data[8] + " · VTIME " + data[9] + " · ICANON " + data[10];
    }
}
