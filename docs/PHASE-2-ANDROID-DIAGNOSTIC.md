# Giai đoạn 2 · TCN Diagnostic

TCN Diagnostic là app Java/XML cho INBOX310. Package `vn.tcn.diagnostic`, Activity `.DiagnosticActivity`, phiên bản debug `0.2.0`. App tích hợp `tcn-protocol.jar` của giai đoạn 1 và dùng lại peer MOCK của simulator Windows.

| Màn hình | Dữ liệu và thao tác |
| --- | --- |
| Dashboard | Model, phiên bản Android/API, ABI, RAM, dung lượng `/data`, trạng thái SDK và kết nối MOCK |
| Serial Monitor | Sự kiện TX/RX, ASCII, HEX, timestamp, frame decode và checksum. Pause giữ ảnh chụp danh sách hiển thị trong khi buffer vẫn tiếp tục ghi. Clear xóa trace trong bộ nhớ. Export lưu trace và Share mở trình chia sẻ Android |
| Machine Info | Model controller theo cấu hình MOCK, firmware và ID fixture, giờ bo, trạng thái, nhiệt độ dạng trường thô. Dữ liệu vật lý hiển thị là chưa có |
| Slot Info | Mã khay, mã hàng, giá, tồn, trạng thái. Có thể áp lỗi động cơ hoặc hết hàng cho khay 11. Fixture lỗi dùng nhánh thất bại tổng quát của MOCK |
| Simulator | Chọn legacy/modern, khay và kịch bản. `Select MOCK slot` phát H vào peer trong bộ nhớ. `Simulate vend` cần 27 hợp lệ và cùng khay. `New MOCK session` tạo session độc lập |
| Hardware Configuration | Path chính, 38400, 8 data bits, parity none. Stop bits và phần chưa đo của flow control hiển thị chưa xác minh. Adapter khóa đường gửi |

## Kiến trúc và vòng đời

- `DiagnosticActivity` quản lý XML, điều hướng và các view. `DiagnosticApplication` giữ worker duy nhất cùng model theo vòng đời process và quan sát Activity đang hiển thị.
- `DiagnosticController` điều phối parser, fixture, state machine và timeout. Snapshot bất biến đi từ worker sang UI thread. Khi tạo lại Activity, session và trace vẫn ở application. Khi khởi động lại process, session MOCK là mới, trace đã export còn trong thư mục ứng dụng.
- `TransportFactory` có `simulationMode=true`, `enableHardwareCommands=false` và `allowRemoteVend=false`. Luồng test tạo frame A trong RAM để thử decoder và chống xuất lặp. Hardware adapter từ chối write bằng exception; APK không chứa JNI hoặc driver serial.
- `DiagnosticLogger` giữ tối đa 160 sự kiện. UI hiển thị 30 sự kiện gần nhất của buffer hiện tại hoặc ảnh chụp lúc Pause. `LogStore` xuất toàn bộ buffer thành `files/tcn-diagnostic-mock.txt` trong app. `LogProvider` cấp URI đọc theo từng lần người dùng chia sẻ.

## Kịch bản MOCK

| Kịch bản | Kết quả | Frame A |
| --- | --- | --- |
| Success · reply 10 / 16 | SUCCESS | 1 |
| Vend failure · reply 16 | FAILED | 1 |
| Selection timeout | TIMEOUT | 0 |
| Vend timeout | TIMEOUT | 1 |
| Unknown result · missing status | UNKNOWN | 1 |
| Invalid checksum | Frame bị loại, TIMEOUT | 0 |
| Wrong slot in reply 27 | Không xác nhận khay, TIMEOUT | 0 |

Handler schedule timeout chọn 3 giây hoặc chờ kết quả 15 giây theo đồng hồ đơn điệu. TIMEOUT, UNKNOWN, và phiên đã chốt từ chối bấm xuất lại. Các mã trạng thái phần cứng tiếp tục theo [đặc tả Common](TCN-COMMON-PROTOCOL.md).

## Build, cài đặt và kiểm thử

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File apps/android-diagnostic/build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/install-diagnostic.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/launch-diagnostic.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/verify-diagnostic-runtime.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/collect-diagnostic-logs.ps1
```

Các script ADB mặc định dùng `C:/platform-tools/adb.exe` và `192.168.1.29:5555`. Script cài kiểm tra model, API, ABI, manifest và chữ ký v1. Khi package đã tồn tại, script đối chiếu manifest và SHA-256 chứng chỉ của APK đang cài trước khi cập nhật. Giữ keystore debug cục bộ `apps/android-diagnostic/diagnostic-debug.jks` cho các lần cập nhật. Keystore và APK nằm trong Git ignore.

Kết quả của bản bàn giao nằm ở [báo cáo test](../reports/phase-2-test-results.txt) và [ảnh thiết bị](../reports/screenshots/). Khi chạy `verify-diagnostic-runtime.ps1`, instrumentation nằm trong chính debug APK. Bước kiểm tra restart chỉ dừng chính package Diagnostic trước khi mở lại.
