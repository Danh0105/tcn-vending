# TCN MDB Bridge Protocol

Giao thức nhị phân giữa phần mềm stock và cầu nối do TCN hỗ trợ. Thiết bị nằm sau cầu, cấu hình CBA9 và giao diện điện trên INBOX310 cần được xác minh riêng.

## Frame và lệnh

Frame gồm `CMD LENGTH DATA CHECKSUM`, dài `LENGTH + 3` byte. Checksum là tổng các byte trước checksum modulo 256. `protocolAnalyse` đọc độ dài. `isValidCmd` kiểm checksum, với frame ít nhất 4 byte. `isCmdStartData` nhận các mã `41–4F`, `53–57`, `59`, `5A`. Parser SDK giữ frame chưa đủ byte giữa các lần đọc. Khi checksum hoặc độ dài hỏng, parser bỏ một byte rồi tìm lại đầu frame. Cuối cửa sổ, parser có thể khôi phục frame nằm sau một trường độ dài hỏng.

| Chức năng | TX HEX | RX |
| --- | --- | --- |
| Query Paper Money | `48 01 0C 55` | `48` |
| Query Coin | `49 01 0C 56` | `49` |
| Enable Paper | `46 03 01 FF FF 48` | `46` |
| Disable Paper | `46 03 00 00 00 49` | `46` |
| Enable Coin | `47 03 01 FF FF 49` | `47` |
| Disable Coin | `47 03 00 00 00 4A` | `47` |

`4A` báo phím, `4B` báo giá trị từ giấy và `4C` báo giá trị từ xu. `55 01 21 77` yêu cầu stock gửi lại lệnh hiện tại. `WriteThread` định tuyến `serialPortType=6` tới `writeDataImmediatelyMDB`. Stock cấu hình tối đa ba lần gửi lại và đặt timeout discovery 600 ms. Probe mới gửi một lần và chờ 600 ms. `sendLoopHeart` luân phiên mở giấy, mở xu, hỏi xu, hỏi xu. Khoảng hẹn là 2 giây khi khởi tạo và 20 giây trong vòng lặp. Probe không chạy heartbeat.

## Status và giá trị

| Status HEX | Kết quả `getStatus()` | Bằng chứng stock |
| --- | --- | --- |
| `00` | 0 | Nhánh `46/48` đánh dấu bộ nhận giấy tồn tại. |
| `10` | 10 | Đặt cờ giấy không tồn tại và bỏ cờ enable. |
| `11` | 11 | Đặt cờ xu không tồn tại và bỏ cờ enable. |
| `12`, `20`, `21` | 12, 20, 21 | Handler nhận các mã này. Ý nghĩa vật lý trong RX `4B` chưa được xác minh. |
| Khác | -1 | SDK giữ byte gốc. |

RX `48` có status tại `DATA[0]`. Khi báo có thiết bị, stock đọc hệ số unsigned big-endian ở `DATA[2..3]`, số chữ số thập phân ở `DATA[4]` và nhóm bố cục ở `DATA[5]`. Nhóm 2 và 3 cần các trường bổ sung. Stock cộng vài trường bằng `getAllAmount(float...)` rồi lưu vào `m_fBalancePaper`. Chưa đủ bằng chứng để diễn giải tổng đó thành số dư khách hay tiền vừa nạp. SDK trả thông tin thiết bị để đối chiếu.

RX `4B` có status ở `DATA[0]`, giá trị unsigned 24-bit big-endian ở `DATA[1..3]` và scale ở `DATA[4]`. SDK tính chính xác bằng `BigDecimal`, với scale 0, 1, 2 tương ứng chia cho 1, 10, 100. Scale ngoài dải được giữ nguyên và để trống mệnh giá. Stock chuyển sự kiện qua message 28 rồi tự hỏi lại RX `48`. Chưa có bằng chứng gán các status của `4B` cho escrow, stack hoặc reject. Không có mã định danh tờ tiền đã xác minh. Adapter giữ `DISABLED`, số tiền cộng luôn bằng 0, kể cả replay hoặc sau restart.

## Serial stock

`MdbControl.initialize` gọi `openSerialPortMDB("DEVICEMDB", "MDBBAUDRATE")`. `SerialPortController` chuyển vào JNI với flags 0. `ParamConfigControl` đặt baud discovery là 9600.

Đối chiếu ARM Thumb của `lib/armeabi-v7a/libserial_port.so` cho thấy `SerialPort_open` dùng `TCGETS/TCSETS`. Vùng `0xf58–0xf8c` đặt `CS8`, xóa `PARENB`, đặt baud bằng mặt nạ `CBAUD` và tắt `IXON/IXOFF`. Các bit `CSTOPB`, `CRTSCTS` và `VMIN/VTIME` giữ theo cổng. Do đó số stop bit và RTS/CTS của cổng thật còn cần đọc hoặc xác nhận tại máy. Probe chuẩn bị 9600, 8N1, không flow control cho cổng đã được xác minh, đọc lại termios trước TX và phục hồi sau phiên.

Đường dẫn đối chiếu trong kho nguồn stock gồm `research/protocol-analysis/funcommon/vend/protocol/mdb`, `research/protocol-analysis/android_serialport_api` và `research/protocol-analysis/funcommon/vend/paramconfig`. [Quy trình discovery](TCN-MDB-DISCOVERY.md)
