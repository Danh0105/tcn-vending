package vn.tcn.vending.transport;

import android.os.Looper;
import java.io.IOException;

/** Direct UART access for the vending flow. No stock app remains to contend with the port. */
public final class NativeSerialTransport {
    public static final int MAX_IO = 256;
    private static boolean loaded;
    private volatile boolean opened;

    public static synchronized void verifyLibrary() {
        if (!loaded) {
            System.loadLibrary("tcn_vend_serial");
            loaded = true;
        }
    }

    public void openSerial() throws IOException {
        onWorker();
        verifyLibrary();
        checked("mở", nativeOpen());
        opened = true;
    }

    public void closeSerial() {
        onWorker();
        if (opened) {
            nativeClose();
            opened = false;
        }
    }

    public boolean isOpen() {
        return opened;
    }

    public int readSerial(byte[] buffer, int timeoutMs) throws IOException {
        onWorker();
        requireOpen();
        int result = checked("đọc", nativeRead(buffer, timeoutMs));
        return result;
    }

    public void writeSerial(byte[] data) throws IOException {
        onWorker();
        requireOpen();
        checked("gửi", nativeWrite(data));
    }

    public void flushInput() throws IOException {
        onWorker();
        requireOpen();
        checked("xả", nativeFlushInput());
    }

    public void querySlots() throws IOException {
        onWorker();
        requireOpen();
        checked("đọc khay", nativeQuerySlots());
    }

    private void requireOpen() throws IOException {
        if (!opened) throw new IOException("Cổng UART đã đóng");
    }

    private int checked(String op, int result) throws IOException {
        if (result < 0) {
            if (opened) nativeClose();
            opened = false;
            throw new IOException(op + " thất bại (errno " + (-result) + ")");
        }
        return result;
    }

    private static void onWorker() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("I/O phần cứng yêu cầu một worker thread");
        }
    }

    private static native int nativeOpen();
    private static native void nativeClose();
    private static native int nativeRead(byte[] buffer, int timeout);
    private static native int nativeWrite(byte[] data);
    private static native int nativeFlushInput();
    private static native int nativeQuerySlots();
}
