# Sở hữu độc quyền UART

## Điều kiện trước khi áp dụng

1. Người vận hành xác nhận nối dây an toàn và baseline 60–120 giây cho thấy cả TX lẫn RX tăng. Kèm log hoặc capture thụ động đủ để xác nhận stock nhận phản hồi. Nếu TX có RX bằng 0, dừng ở baseline.
2. Xác minh tiến trình khởi động lại stock và watchdog. Guard yêu cầu xác nhận riêng rằng đã review, không tắt hoặc sửa watchdog. Nếu có cơ chế có thể mở cổng dưới root hay khởi động lại ngoài khả năng giám sát, giữ Hardware Mode khóa.
3. Review `enter-maintenance.ps1` và `restore-original-app.ps1`. Có xác nhận riêng cho việc force-stop `com.tcn.vending`. Xác nhận đo baseline không cấp quyền stop stock hoặc phát truy vấn.
4. Chạy `check-uart-ownership.ps1` để đối chiếu FD cả hai UART. Với cổng chính, chỉ cho phép mở sau khi kiểm tra stock và tất cả holder đều đã vắng mặt.

## Cách guard hoạt động

- Auditor chạy bằng ADB root, duyệt `/proc/<pid>/fd`, dùng device ID để nhận diện cả hai UART. Nếu có FD/tiến trình không kiểm tra được, kết quả audit không được dùng để cấp lease. Đây là snapshot của procfs nên vẫn phải kiểm soát tranh chấp giữa các lượt đo.
- Host kiểm tra lại sau force-stop, giám sát stock và cổng chính qua các vòng audit. Lease trong thư mục root chỉ ghi được bởi root, gắn PID và start ticks của Diagnostic, có deadline theo `/proc/uptime`. Host gia hạn khoảng mỗi giây, mỗi lease dài tối đa theo phát hành là 5,5 giây. Phiên mặc định 90 giây.
- Pha inspect cho phép thử mở duy nhất một lần trong process. JNI dùng `TIOCEXCL` ngay sau open. Host chỉ cấp pha query sau khi thấy đúng một FD cổng chính thuộc Diagnostic. Device node và thư mục thiết bị được giữ theo hiện trạng.
- Kiểm tra bằng procfs và `TIOCEXCL` có cửa sổ race giữa audit và open, và tiến trình đặc quyền vẫn có thể vượt rào kernel. Post-open audit, thời hạn ngắn và kiểm tra watchdog là các phần bắt buộc của quy trình bench đã review. Chưa có chứng cứ nghiệm thu cơ chế watchdog trên thiết bị.
- Phiên mất lease khi adb đứt, hết deadline, app restart hoặc host phát hiện chủ sở hữu thay đổi. Worker kiểm tra trước khi đọc/ghi và định kỳ khi idle. Marker `revoke` được JNI coi là khóa kể cả khi file lease còn sót. Process chết thì kernel đóng FD.

Chạy `enter-maintenance.ps1` không tham số để xem preview. Mode áp dụng yêu cầu `-Apply -ConfirmOriginalStop -WatchdogReviewed -VerifiedStockResponse -BaselineSummary <summary.json>`. Script kiểm tra baseline cùng serial và còn trong cửa sổ 30 phút trước khi làm thay đổi thiết bị.

## Bàn giao cho người vận hành · 3C Hardware Query Only

- **Owner quan sát gần nhất.** Auditor hoàn tất trước và sau baseline, rồi xác nhận lại tại 16:04 GMT+7. Chỉ `com.tcn.vending` PID 2956 giữ UART chính `/dev/ttymxc1` qua FD 40 và UART phụ `/dev/ttymxc2` qua FD 35. Diagnostic chưa mở UART. [Snapshot gần nhất](../reports/hardware/baseline-3b-20261207/watchdog-and-owner-review.txt)
- **Watchdog đang hoạt động.** `/sbin/watchdogd` PID 3177 giữ `/dev/watchdog` qua FD 4 và được `init` cấu hình với tham số `5 120`. `watchdog_on=0`, nên `BootReceiver` của Ubox chọn daemon hệ thống. `com.ubox.watchdog` PID 3165 có mặt nhưng `dumpsys` không ghi nhận `UboxWatchdogService` đang chạy. Source đã giải ODEX chỉ cho thấy nhánh chọn daemon/service và đường feed watchdog, không thấy lệnh bật lại `com.tcn.vending`. Phản ứng khi force-stop stock chưa được thử. [Review watchdog](../reports/hardware/baseline-3b-20261207/README.md)
- **Khởi động stock.** `BootBroadcastReceiver.onReceive()` xử lý `BOOT_COMPLETED` bằng cách khởi động `VendService`. `VendService.onCreate()` gọi `VendIF.initialize()`. `MainAct` cũng gọi `startService` cho `VendService`. Đây là đường khôi phục stock đã đối chiếu trong source. Khởi động lại thiết bị và restart ngoài quy trình có thể thay đổi chủ sở hữu UART.

1. Sau khi nhận xác nhận riêng cho cả việc dừng stock và việc mở UART, kiểm tra lại watchdog vẫn ở trạng thái đã review, baseline còn hiệu lực, ADB ổn định và audit lại cả hai UART. Chuẩn bị sẵn script rollback và xác nhận người vận hành có thể tiếp cận thiết bị nếu mất ADB.
2. Trong phiên đã duyệt, `enter-maintenance.ps1` dùng `am force-stop com.tcn.vending`. Guard xác nhận stock đã vắng mặt và audit chờ UART chính trống. Nếu thấy stock tự bật lại, audit không đầy đủ hoặc holder ngoài dự kiến, dừng phiên. Giữ nguyên watchdog, firmware và dữ liệu ứng dụng.
3. Khi guard cấp lease inspect, người vận hành dùng xác nhận trong Diagnostic để mở cổng chính. JNI mở `O_NONBLOCK | O_NOCTTY` và lấy `TIOCEXCL`. Sau mở, audit phải cho thấy duy nhất một FD cổng chính của đúng PID Diagnostic. Lease query chỉ được cấp sau kiểm tra này. Vẫn có cửa sổ tranh chấp giữa snapshot và mở cổng, đặc biệt với tiến trình đặc quyền.
4. Đọc `termios` trên chính FD đang sở hữu. Ghi tốc độ baud, số data bits, parity, stop bits, RTS/CTS, IXON, IXOFF, IXANY, VMIN, VTIME và ICANON. Giá trị yêu cầu để qua kiểm tra gửi hiện tại là 38400, 8 data bits, không parity và noncanonical. Stop bits và flow control phải được người vận hành review từ snapshot trước khi gửi. Nếu cấu hình bất ngờ hoặc đọc lỗi, đóng cổng và rollback. Giữ nguyên cấu hình kế thừa.
5. Gửi C đúng một lần, review cửa sổ nhận, rồi gửi D đúng một lần nếu mọi kiểm tra vẫn đạt. Dừng khi hết lease, mất ADB, đổi PID/holder, lỗi I/O, vượt giới hạn capture hoặc timeout. [Allowlist và điều kiện nhận](HARDWARE-QUERY-ALLOWLIST.md)
6. Bấm **Disconnect Hardware**, dừng supervisor, rồi dùng `restore-original-app.ps1 -Serial 192.168.1.176:5555 -Apply` theo quyền rollback đã thống nhất. Script đặt `revoke`, thu hồi lease và kiểm tra cả hai UART đã vắng holder ngoài stock trước khi gọi `am start -W -n com.tcn.vending/.MainAct` nếu cần. Kiểm tra stock đã giữ lại cổng, counters và log RX phục hồi. Nếu ADB rớt, lease ngắn sẽ hết hạn. Sau khi ADB trở lại, kiểm tra đã đóng FD trước khi khôi phục. [Quy trình rollback](HARDWARE-ROLLBACK.md)
