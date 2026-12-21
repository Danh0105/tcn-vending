# Allowlist truy vấn thật

JNI Diagnostic nhận ID truy vấn định kiểu. Java và JNI tính checksum từ payload ASCII trong allowlist. Interface ghi mảng byte của Diagnostic tiếp tục bị khóa. Native Customer giữ riêng đường xuất hàng hiện có và truy vấn C cho inventory.

| Lệnh | Wire | Phản hồi dự kiến | Bằng chứng |
| --- | --- | --- | --- |
| C · đọc khay | `$$$\|C\|315%%%` | 25, có thể nhiều record | `SOURCE_CONFIRMED` từ `CommunicationCommon.reqSlotNoInfo` và nhánh RX 25 gọi `analyzeData` |
| D · đọc nhiệt độ | `$$$\|D\|316%%%` | 18 | `SOURCE_CONFIRMED` từ `CommunicationCommon.reqTemperatureInfo` và nhánh RX 18 |
| B · thông tin thanh toán | `$$$\|B\|314%%%` | 22/23 | Hàm đọc stock |
| G · số dư | `$$$\|G\|319%%%` | 5 | Hàm đọc stock |
| O3 · escrow | `$$$\|O\|3\|502%%%` | 35 trùng ID 3 | TX và bố cục stock |
| O28 · giới hạn nhận giấy khi thiếu tiền lẻ | `$$$\|O\|28\|557%%%` | 35 trùng ID 28 | TX và bố cục stock |
| O63 · lỗi truyền thông thanh toán | `$$$\|O\|63\|556%%%` | 35 trùng ID 63 | TX có trong stock, RX còn là ứng viên |
| O64 · mã lỗi thanh toán | `$$$\|O\|64\|557%%%` | 35 trùng ID 64 | TX có trong stock, RX còn là ứng viên |
| O65 · loại giấy cho phép | `$$$\|O\|65\|558%%%` | 35 trùng ID 65 | TX có trong stock, RX còn là ứng viên |
| O68 · số tiền nhận tối đa | `$$$\|O\|68\|561%%%` | 35 trùng ID 68 | TX có trong stock, RX còn là ứng viên |
| O69 · mệnh giá non-MDB | `$$$\|O\|69\|562%%%` | 35 trùng ID 69 | TX có trong stock, RX còn là ứng viên |

Lease 2 tiếp tục chỉ cho phép C/D trong API query. P/96 vẫn dùng quyền một lần riêng cho đúng khay. Lease 3 chỉ cho phép kiểm tra cổng cho cash. Sau khi audit lại FD và reader, lease 4 cho phép D/B/G, còn lease 5 thêm các truy vấn O đã được duyệt. Cash lease không có quyền P/96 và cũng không cho phép C. [Điều kiện Motor Control](PHASE-4-MOTOR-CONTROL.md) · [Cash Diagnostics](TCN-CASH-DIAGNOSTICS.md)

Đã đối chiếu `CommunicationCommon.java:692–704` với `HardwareQuery.java` và `serial_jni.c:280`. Stock dựng C/D không có trường tham số. RX 25 đi qua `analyzeData`, còn RX 18 đi qua nhánh nhiệt độ. RX `38|18|…` mang mã chính 38 và đi vào dispatcher sự kiện, cùng RX 20. Các log stock đã rà soát chưa có frame mang mã chính 25 hoặc 18.

- Sau khi xác nhận độc quyền UART và kiểm tra `termios`, gửi C một lần. Chờ nhận xong và review capture C rồi gửi D một lần nếu lease còn hiệu lực, tối thiểu 2 giây giữa hai lần gửi. Khi gặp lỗi hoặc timeout, đóng phiên và rollback. Không tự retry.
- Hạn toàn bộ mỗi truy vấn là 15 giây. Với C, coi lượt đọc đã kết thúc khi có ít nhất một record hợp lệ rồi yên 6 giây. Với D, kết thúc khi thấy response 18 có trường dữ liệu. Giới hạn RX là 64 KiB. Lỗi I/O hoặc timeout đóng UART. Timer là chính sách capture phần mềm.
- Ghi timestamp có offset, ASCII, HEX, checksum, counters trước/sau, RX code, latency tính từ lần thử gửi và trạng thái kết thúc. Với mã 18, 25, 31, 33 có trường cần thiết, ghi raw frame cùng trường decode trong capture cục bộ. Dispatcher ghi metadata RX 20/38 cả khi idle. Frame lỗi checksum chỉ tăng bộ đếm lỗi.
- Parser Common không có transaction ID. Kết quả trong cửa sổ nhận là tương quan theo thời gian và mã, cần đối chiếu trace thực tế. Mã 31/33 đến trong cửa sổ được ghi nhận như sự kiện, không dùng để kết thúc truy vấn C/D. Đơn vị và sơ đồ trường nhiệt độ còn chờ xác nhận. Các truy vấn bổ sung của Phase 11 chỉ được kiểm thử offline.
