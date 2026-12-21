# Cấu hình UART · INBOX310

| Điểm kiểm tra | Nguồn | Kết quả |
| --- | --- | --- |
| Cổng chính và phụ | `HARDWARE_VERIFIED` qua procfs/FD | `/dev/ttymxc1` và `/dev/ttymxc2`, cùng do stock giữ trong baseline |
| Baud | `SOURCE_CONFIRMED` | 38400 theo cấu hình được cung cấp và nhánh native của APK gốc |
| Data bits/parity | `SOURCE_CONFIRMED` | APK gốc đặt 8 bit và xóa `PARENB` |
| Stop bits | `UNKNOWN` | APK gốc giữ `CSTOPB` từ termios đã có |
| Flow control | `SOURCE_CONFIRMED` một phần, `UNKNOWN` trên thiết bị | APK gốc xóa `IXON`, giữ `CRTSCTS`, `IXOFF` và `IXANY` |
| Termios hiệu dụng | `UNKNOWN` | Chưa có phiên sở hữu độc quyền để đọc `TCGETS` |

`monitor-uart-counters.ps1` lấy mẫu `/proc/tty/driver/IMX-uart` theo timestamp UTC và tính delta từng cổng. `collect-hardware-baseline.ps1` giữ riêng counter, IRQ lọc và FD stock. Auditor chạy root để `stat` symlink FD và so sánh device ID, nên còn phát hiện alias khác đường dẫn. Các thao tác này chỉ đọc procfs/metadata.

`NativeSerialTransport.getSerialConfiguration` đọc `TCGETS` khi có lease. Luồng query chỉ dùng cấu hình kế thừa và yêu cầu 38400, 8 bit, parity none và noncanonical. `configureSerial` là thao tác riêng trong JNI, không được gọi bởi UI. JNI dùng `O_NOCTTY`, `O_NONBLOCK` và `TIOCEXCL`, không gọi `tcflush`, `TIOCMSET` hoặc ioctl chỉnh RTS/DTR. Mở một TTY vẫn có thể có tác dụng của driver, kể cả khi app chỉ đọc termios, nên chỉ tiến hành trong phiên độc quyền đã duyệt.

Mode và owner quan sát lúc chuẩn bị là `crwxrwxrwx root:root` cho cổng chính và `crwxrwxrwx system:gps` cho cổng phụ. Đó là quyền có sẵn, Diagnostic không sửa mode/owner. UID của app vẫn cần thử thật trong phiên riêng. Root shell dùng cho audit procfs và không đại diện UID của app.
