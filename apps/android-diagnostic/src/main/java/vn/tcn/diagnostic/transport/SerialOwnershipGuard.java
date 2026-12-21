package vn.tcn.diagnostic.transport;

import java.io.IOException;

/** The JNI layer validates the root-owned, renewable proof against this process. */
public final class SerialOwnershipGuard {
    public void requireMaintenance(boolean operatorConfirmed) throws IOException {
        if (!operatorConfirmed) {
            throw new IOException("Cần xác nhận của kỹ thuật viên");
        }
        if (NativeSerialTransport.leasePhase() != 1) {
            throw new IOException("Chưa có lease kiểm tra nào. Hãy xem lại quyền sở hữu stock app và watchdog.");
        }
    }
}
