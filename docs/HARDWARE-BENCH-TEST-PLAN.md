# Kế hoạch bench TCN161114

## Phạm vi giai đoạn 2

INBOX310 chạy Diagnostic ở chế độ MOCK khi đang ngắt vật lý với TCN161114. Cổng chính là `/dev/ttymxc1`, cổng phụ là `/dev/ttymxc2`. Baud 38400, 8 data bits và parity none dựa trên thông tin cấu hình và phân tích mã gốc. Stop bit, RTS/CTS, IXOFF/IXANY và VMIN/VTIME còn cần xác minh.

`tools/adb/read-uart-counters.sh` chạy bằng Android shell trên ARMv7 và đọc duy nhất `/proc/tty/driver/IMX-uart`. Driver trả counters TX/RX và các tín hiệu hiện thời mà kernel công bố. Các dòng đó chưa chứng minh cấu hình termios hoặc giao dịch loại nào phát sinh. Counter có thể tăng do ứng dụng gốc đang chạy.

```powershell
$adb = 'C:/platform-tools/adb.exe'
$device = '192.168.1.29:5555'
& $adb -s $device push tools/adb/read-uart-counters.sh /data/local/tmp/tcn-read-uart-counters.sh
& $adb -s $device shell '/system/bin/sh /data/local/tmp/tcn-read-uart-counters.sh'
& $adb -s $device shell 'rm /data/local/tmp/tcn-read-uart-counters.sh'
```

Kết quả phân tích ELF UART xem [đặc tả Common](TCN-COMMON-PROTOCOL.md). Lệnh đọc termios bằng cách mở device node nằm ngoài giai đoạn này. Audit ứng dụng chẩn đoán dùng danh sách symlink `/proc/<diagnostic-pid>/fd`, cùng kiểm tra mã nguồn và manifest APK.

## Điều kiện trước giai đoạn 3

1. Xác nhận sơ đồ pin, mức điện và mass chung trước khi nối thiết bị đo. Xác nhận phương án capture thụ động ngoài thiết bị để quan sát stock app mà không tranh quyền sử dụng UART.
2. Chốt baud, stop bits và flow control bằng đo/cấu hình đã xác minh. Nếu cần đọc termios trực tiếp, thực hiện trong phiên bench riêng với quyền sở hữu cổng độc quyền được xác nhận trước.
3. Quan sát frame RX thực tế cho thông tin máy, khay và nhiệt độ. Kiểm tra marker, checksum, phiên bản báo qua `31`, quan hệ format H và thời gian kết thúc lượt slot.
4. Dùng trace đã lọc thông tin nhạy cảm để đối chiếu phản hồi `10/16`. Lập điều kiện xác minh kết quả và chống lặp qua mất kết nối/khởi động lại trước khi cân nhắc điều khiển.
5. Chốt quy trình xử lý `TIMEOUT`/`UNKNOWN`, bàn giao cổng và rollback riêng cho giai đoạn phần cứng. Firmware STM32 và APK stock giữ theo hiện trạng.
