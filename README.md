# TCN Vending

**TCN Diagnostic** chạy trên INBOX310 Android 4.2.2/API 17, package `vn.tcn.diagnostic`. Giai đoạn 4 bổ sung Motor Control cho lệnh Common P/96, dùng inventory quan sát từ stock và yêu cầu xác nhận riêng cho đúng một khay. Hardware Mode khóa khi stock giữ UART. [Giai đoạn 4 và quy trình thử](docs/PHASE-4-MOTOR-CONTROL.md)

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File apps/android-diagnostic/build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/install-diagnostic.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/launch-diagnostic.ps1
```

APK nằm tại `build/tcn-diagnostic-debug.apk`. Bản build giai đoạn 3 dùng NDK r23c. Xem [giai đoạn 3 và hướng dẫn build](docs/PHASE-3-HARDWARE-INTEGRATION.md), [quyền sở hữu UART](docs/SERIAL-OWNERSHIP.md) và [quy trình rollback](docs/HARDWARE-ROLLBACK.md).

## SDK và simulator giai đoạn 1

SDK Java độc lập cho TCN Common và simulator CLI chạy hoàn toàn trong bộ nhớ trên Windows. Simulator mặc định `simulationMode=true` và `enableHardwareCommands=false`. Mọi trao đổi của simulator đều mang nhãn **MOCK**.

## Build và test trên Windows

Cần PowerShell và JDK 17 trên `PATH`. Build không cần Gradle, Node.js, Android SDK hoặc thư viện tải ngoài. Java core biên dịch ở mức Java 7.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/test.ps1
java -jar build/tcn-simulator.jar
```

Build tạo `build/tcn-protocol.jar` để nhúng vào ứng dụng và `build/tcn-simulator.jar` để chạy demo. Script test biên dịch lại cả hai và chạy unit tests. Test suite in `PASS: 12 protocol test groups` khi thành công.

## Chạy các kịch bản MOCK

```powershell
java -jar build/tcn-simulator.jar SUCCESS_10 modern
java -jar build/tcn-simulator.jar SUCCESS_16 legacy
java -jar build/tcn-simulator.jar FAILURE_16 modern
java -jar build/tcn-simulator.jar SELECT_TIMEOUT legacy
java -jar build/tcn-simulator.jar VEND_TIMEOUT modern
java -jar build/tcn-simulator.jar MALFORMED_16 modern
```

Mỗi kịch bản dùng được với cả `modern` và `legacy`. CLI in chunk TX/RX, dữ liệu đã decode, kết quả cuối và số frame xuất. Thời hạn được mô phỏng bằng đồng hồ giả lập. `MALFORMED_16` có checksum hợp lệ với trường status bị thiếu, nên decoder báo `UNKNOWN`.

| Kịch bản | Trạng thái | Số frame A |
| --- | --- | --- |
| `SUCCESS_10`, `SUCCESS_16` | `SUCCESS` | 1 |
| `FAILURE_16` | `FAILED` | 1 |
| `SELECT_TIMEOUT` | `TIMEOUT` | 0 |
| `VEND_TIMEOUT` | `TIMEOUT` | 1 |
| `MALFORMED_16` | `UNKNOWN` | 1 |

## Dùng SDK

- `Commands` dựng truy vấn, chọn khay theo format, thông báo mạng và payload A/16. Lấy mảng byte từ `Frame.bytes()`.
- `StreamingParser.feed(byte[])` trả các frame hợp lệ đầy đủ từ từng chunk. `Response.decode(frame)` phân loại mã và giữ các trường thô.
- `VendSession.begin(...)` trả frame chọn khay. Truyền phản hồi qua `receive` và gọi `vendSelected` chỉ khi session ở `SELECTED`. Truyền timestamp đơn điệu cùng đơn vị cho `begin`, `receive`, `vendSelected` và `tick`. Giữ một owner thread cho session và parser.
- `MockSerialTransport` thuộc module MOCK. Nó nhận byte qua `write` và cung cấp từng chunk qua `poll`. JAR SDK chứa protocol core.

Chi tiết trong [đặc tả Common](docs/TCN-COMMON-PROTOCOL.md), [đặc tả Android Diagnostic UI](docs/ANDROID-DIAGNOSTIC-UI.md) và [trạng thái triển khai](docs/IMPLEMENTATION-STATUS.md). Tài liệu nghiên cứu cục bộ nằm trong thư mục `research/` đã được Git ignore.

# tcn-vending
