# Phase 13B · Chẩn đoán tiền mặt tại máy

## Đối chiếu Phase 13

PAYMENT và BALANCE trên Diagnostic 0.4.3 giữ độc quyền `/dev/ttymxc1` ở 38400/8N1. Bộ đếm kernel trước, trong và sau giữ TX 228/RX 677. Cả hai phiên ghi 0 byte, 0 frame lỗi, 0 lỗi native và `SESSION_CLOSED`. Trong phiên cũ hơn ngày 07/12, RX20/25/38 từng xuất hiện thụ động. Các kết quả mô tả những phiên khác nhau. Cần thêm phản hồi chủ động để xác định trạng thái Mainboard hiện tại. [Log Phase 13](../reports/hardware/common-cash-diagnostics/PHASE-13.md) · [Baseline 3C](PHASE-3C-HARDWARE-QUERY.md)

- Program mở cổng bằng `O_RDWR | O_NOCTTY | O_NONBLOCK`, lấy `TIOCEXCL`, kiểm tra `TCGETS` và đóng FD qua `finally` hoặc khi gặp lỗi I/O. Baseline poll với timeout 0 rồi nhường 30 ms trong vòng lặp Java. Pha truy vấn poll tối đa 200 ms mỗi lần, JNI kiểm tra lease theo lát tối đa 50 ms. Lease hết hạn theo uptime, PID và thời điểm bắt đầu tiến trình.
- Cấu hình thực đo Phase 13 là 38400/8N1, noncanonical, RTS/CTS và XON/XOFF tắt, VMIN/VTIME 0/0. Lượt 07/12 từng đo 1/0. Reader nonblocking và poll nên sự khác biệt VMIN chưa giải thích được bộ đếm RX kernel đứng yên. Trace cũ chưa lưu CREAD/CLOCAL. Bản 0.4.4 đọc và kiểm tra cả hai cờ cho active mode, không ghi termios. [Đối chiếu cấu hình](UART-CONFIGURATION.md)
- Thay đổi 0.4.2 → 0.4.3 thêm marker chọn PAYMENT/BALANCE và điều kiện RX38 hợp lệ trước TX độc lập. Việc thiếu RX38 giải thích vì sao hai phiên dừng trước TX. Chưa có bằng chứng điều kiện đó làm mất byte UART. [Phase 12C](../reports/hardware/common-cash-diagnostics/PHASE-12C.md)

## RX38 và nguồn stock

`CommunicationCommon.commondAnalyse` xử lý 38 như báo trạng thái. Subtype 15 đặt cờ cửa mở và bỏ lựa chọn. Subtype 1 xóa cờ cửa mở và bỏ lựa chọn. Subtype 4 bỏ lựa chọn, có thể chuyển trạng thái thất bại nội bộ khi đang xuất. Các subtype khác có nhánh UI riêng. Bo từng phát RX38 khi không chạy truy vấn, nhưng source Android không xác nhận hợp đồng heartbeat định kỳ của firmware. `MdbProtocol.sendLoopHeart` thuộc đường MDB riêng. `HandlerThreadVend.openSerialPort` gán handler và mở cổng. Stock có timer riêng để đọc inventory trong `sendCmdGetData`, chưa có bằng chứng một handshake bắt buộc dành cho B/G. Phase 13B giữ các lệnh xác minh ở B và G riêng. [Bảng subtype và log đối chiếu](TCN-COMMON-PROTOCOL.md#đối-chiếu-sự-kiện-rx-20-và-38)

## Quy trình Local Admin

Mở **Quản lý tiền mặt tại máy** trong `vn.tcn.admin`, chọn B hoặc G và xem nút xác nhận cùng báo cáo trong Diagnostic. Các màn hình mở và đọc log cục bộ khi mất mạng. Quyền truy vấn đến từ supervisor root xác thực VPS và kiểm tra gate bảo trì, hàng chờ, ledger, tiến trình và owner UART. Nếu supervisor không chứng minh được điều kiện, nút truy vấn tiếp tục khóa. Mở màn hình không mở UART. Nút **Dừng phiên kiểm thử** hủy runner và native I/O. Mỗi mode yêu cầu phê duyệt riêng.

`ACTIVE_PAYMENT` dùng đúng `$$$|B|314%%%` và chờ RX22/RX23. `ACTIVE_BALANCE` dùng đúng `$$$|G|319%%%` và chờ RX5. Cả hai có lease cho active riêng và JNI kiểm tra nonce/mode/allowlist lần nữa khi gửi. Một baseline im lặng và sạch được ghi `PASSIVE_SILENT` và đủ điều kiện gửi truy vấn đã duyệt. Byte rơi ngoài frame, frame lỗi, bản tin bất ngờ, cash activity, cấu hình sai hoặc lease hết hạn chặn truy vấn. Số dư dương ghi nguyên bản và đưa vào `REVIEW_REQUIRED`. Timeout, checksum sai hoặc lỗi I/O giữ trị số chưa xác định. B/G chỉ mô tả trao đổi Common với bo và chưa xác nhận giao diện vật lý CBA9.

```powershell
.\tools\adb\common-cash-discovery.ps1 -AdbPath C:\platform-tools\adb.exe -Serial 192.168.1.166:5555 -QueryMode ACTIVE_PAYMENT -UseLocalAdmin
```

Lệnh trên là dry run. Sau khi người vận hành xác nhận máy rảnh, không có khách, tiền hay motor đang hoạt động và duyệt riêng B, thêm `-RunHardware -OperatorConfirmedIdle -ActiveQueryApproved`. Điều kiện tương tự áp dụng cho `ACTIVE_BALANCE` sau khi phiên B đóng cổng. Không dùng `FULL` để thay thế hai lượt theo thứ tự này.

## Kết quả tại máy

Query B được phát sau `PASSIVE_SILENT` và nhận dữ liệu, trong đó có RX23 đúng checksum nhưng thiếu trường theo schema và một frame bị loại. Query G ở phiên riêng thấy RX38 subtype 1 trong baseline và nhận RX5 hợp lệ với số dư nguyên bản `0`. Hai log phân biệt kết nối Common với Mainboard và khả năng nhận tiền của CBA9. [Báo cáo và log thật](../reports/hardware/common-cash-diagnostics/PHASE-13B.md)
