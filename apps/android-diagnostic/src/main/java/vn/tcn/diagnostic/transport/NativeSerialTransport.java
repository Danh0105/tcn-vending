package vn.tcn.diagnostic.transport;

import android.os.Looper;
import java.io.IOException;

public final class NativeSerialTransport implements SerialTransport {
    private static boolean loaded;
    private volatile boolean opened;
    private final SerialOwnershipGuard guard = new SerialOwnershipGuard();

    public static synchronized void verifyLibrary() {
        if (!loaded) {
            System.loadLibrary("tcn_serial");
            loaded = true;
        }
    }

    public static int leasePhase() {
        verifyLibrary();
        return nativeLeasePhase();
    }

    public void openSerial(boolean operatorConfirmed) throws IOException {
        onWorker();
        guard.requireMaintenance(operatorConfirmed);
        checked("mở", nativeOpen(false, null));
        opened = true;
    }

    public void openCashInspection(String nonce) throws IOException {
        onWorker();
        int phase = leasePhase();
        if (phase != 3 && phase != 6) throw new IOException("Chưa có quyền kiểm tra Cash Diagnostics.");
        checked("mở cash", nativeOpen(true, nonce));
        opened = true;
    }

    public void cancel() {
        if (opened) nativeCancel();
    }

    public void closeSerial() {
        onWorker();
        if (opened) {
            nativeClose();
            opened = false;
        }
    }

    public int[] getSerialConfiguration() throws IOException {
        onWorker();
        int[] config = opened ? nativeConfiguration() : null;
        if (config == null) throw new IOException("Cấu hình UART không khả dụng");
        return config;
    }

    /** Explicit operation for a later reviewed procedure. The query UI uses inherited settings. */
    public void configureSerial() throws IOException {
        onWorker();
        requireOpen();
        checked("cấu hình", nativeConfigure());
    }

    public int readSerial(byte[] buffer, int timeoutMs) throws IOException {
        onWorker();
        requireOpen();
        return checked("đọc", nativeRead(buffer, timeoutMs));
    }

    public boolean pollSerial(int timeoutMs) throws IOException {
        onWorker();
        requireOpen();
        return checked("kiểm tra", nativePoll(timeoutMs)) > 0;
    }

    public int writeSerial(HardwareQuery query) throws IOException {
        onWorker();
        requireOpen();
        return checked("gửi truy vấn", nativeWrite(query.nativeId));
    }

    public int armedMotorSlot() {
        onWorker();
        return opened ? nativeArmedMotorSlot() : 0;
    }

    public int testMotor(int slot) throws IOException {
        onWorker();
        requireOpen();
        return checked("kiểm tra motor", nativeTestMotor(slot));
    }

    @Override public ConnectionState state() { return getConnectionState(); }

    public ConnectionState getConnectionState() {
        onWorker();
        if (!opened) return ConnectionState.HARDWARE_LOCKED;
        int phase = nativeState();
        if (phase == 0) {
            opened = false;
            return ConnectionState.HARDWARE_LOCKED;
        }
        return phase == 2 ? ConnectionState.HARDWARE_QUERY_ONLY : ConnectionState.HARDWARE_INSPECTING;
    }

    @Override public void write(byte[] bytes) {
        throw new IllegalStateException("Phần cứng từ chối mọi lệnh thô");
    }

    @Override public byte[] poll() {
        throw new IllegalStateException("Hãy dùng truy vấn phần cứng có giới hạn");
    }

    @Override public int vendFramesSent() { return 0; }

    public static int verifyNativeIoOnLocalSockets(String deniedFile) {
        verifyLibrary();
        return nativeSelfTest(deniedFile);
    }

    public static String verifyQueryFrame(int query, int phase) {
        verifyLibrary();
        return nativeQueryFrameForTest(query, phase);
    }

    private void requireOpen() throws IOException {
        if (!opened) throw new IOException("Phiên UART đã đóng");
    }

    private static int checked(String op, int result) throws IOException {
        if (result < 0) throw new IOException(op + " thất bại (errno " + (-result) + ")");
        return result;
    }

    private static void onWorker() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("I/O phần cứng yêu cầu một worker thread");
        }
    }

    private static native int nativeLeasePhase();
    private static native int nativeOpen(boolean cash, String nonce);
    private static native void nativeClose();
    private static native void nativeCancel();
    private static native int nativeState();
    private static native int[] nativeConfiguration();
    private static native int nativeConfigure();
    private static native int nativeRead(byte[] buffer, int timeout);
    private static native int nativePoll(int timeout);
    private static native int nativeWrite(int query);
    private static native int nativeArmedMotorSlot();
    private static native int nativeTestMotor(int slot);
    private static native int nativeSelfTest(String deniedFile);
    private static native String nativeQueryFrameForTest(int query, int phase);
}
