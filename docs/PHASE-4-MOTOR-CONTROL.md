# Giai đoạn 4 · Motor Control

Diagnostic 0.4.0 bổ sung màn hình Motor Control và đường JNI định kiểu cho test Common `P|96|slot|`. Màn hình hiển thị danh sách khay có bằng chứng từ stock RX 25, firmware, frame dự kiến, ASCII, HEX, checksum, trạng thái, lỗi và lịch sử cục bộ. Vend Test hiển thị phương án và giữ lệnh xuất hàng bị khóa trong bản bảo trì này. [Phân tích nguồn](TCN-MOTOR-PROTOCOL.md) · [Kiểm thử](../reports/phase-4-test-results.txt)

Đã dừng phiên ổn định 1/5 ở baseline stock theo thay đổi kế hoạch. Stock tiếp tục sở hữu UART. Bước thử Giai đoạn 4 dùng một phiên bảo trì đã duyệt và danh sách khay đã quan sát, bỏ qua chuỗi năm phiên thụ động và kiểm thử C/D riêng. [Baseline đã thu](../reports/hardware/connection-stability/session-01/pre-stock-baseline/summary.json)

## Điểm chờ người vận hành

Chọn một mã khay `WorkStatus=0` trong inventory và kiểm tra khay vật lý tương ứng. Xác nhận người vận hành có mặt, vùng cơ khí an toàn và máy không có khách hay giao dịch đang hoạt động. Xác nhận cho phép dừng stock, mở UART độc quyền và chạy đúng một lần trên khay đã chọn. [Danh sách quan sát](../reports/hardware/motor-test/inventory.json)

## Phiên chạy một lần đã được phê duyệt

1. Audit stock, watchdog và ADB. Dùng baseline stock còn hiệu lực theo supervisor. Chuẩn bị một tiến trình Diagnostic mới và ghi PID/start ticks, UTC, UART và counter trước khi chuyển quyền. Staging inventory chỉ sao chép mã khay, trạng thái và phiên bản firmware đã quan sát. Giữ nguyên firmware, dữ liệu thanh toán và watchdog.
2. Chạy `enter-maintenance.ps1` với xác nhận riêng. Chỉ mở UART sau `Inspect lease active`. Kiểm tra `termios` 38400/8N1, không flow control và audit `Query lease active` với một FD thuộc Diagnostic. Chọn khay trong Motor Control và kiểm tra frame hiển thị.
3. Sau khi người vận hành xác nhận khay và một lần chạy, dùng `arm-common-motor-test.ps1 -Slot <khay> -ConfirmOneRun -ConfirmSafeArea`. Host xác minh stock đã dừng và Diagnostic giữ chính xác một FD. Root cấp quyền cho đúng PID, start ticks và khay, tối đa 30 giây. Trên app nhấn **Motor Test** rồi **Run once**. JNI kiểm lại lease, cấu hình UART và quyền khay trước lần ghi. Mọi lần ghi thử tiếp theo trong cùng tiến trình đều bị chặn.
4. Ghi timestamp, log UART, counter và capture. Ghi riêng ACK RX 36/96 và quan sát vật lý. Khi thấy chuyển động hoặc không thấy chuyển động trong lúc giám sát, nhập quan sát vào màn hình. ACK và quan sát mới chốt `SUCCESS` hoặc `FAILED`. Timeout hay mất kết nối khóa lần thử, giữ lịch sử và kết thúc UART. Không tự chạy lại.
5. Kết thúc, xác minh FD đã đóng, chạy `restore-original-app.ps1 -Apply`, audit cả hai cổng và kiểm tra stock trở lại foreground cùng RX mới. Khi mất ADB, lease ngắn hết hạn. Sau khi ADB hồi phục, audit và rollback trước bất kỳ thao tác mới nào. Nút **Restore Stock** trên app đóng UART và chỉ đường tới script host. Stock chỉ được khởi động lại sau audit của host.

Không dùng đóng UART như nút dừng khẩn cấp cơ khí. Phản hồi cảm biến rơi, địa chỉ motor vật lý và khả năng dừng motor của firmware vẫn cần bằng chứng riêng.
