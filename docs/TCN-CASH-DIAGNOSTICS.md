# Chẩn đoán tiền mặt Common

## Bảng mệnh giá RX22 trên TCN161114

Từ Chẩn đoán 0.4.5, truy vấn B trong báo cáo tiền mặt có thể ghi thêm `RX22 DIAGNOSTIC_ONLY missing_separator` khi khung bị loại nhưng vẫn có đúng một cách tách tổng kiểm tra khỏi số lượng cuối. Danh sách `denominations` chỉ phục vụ đối chiếu. Phiên vẫn trả `INVALID_CHECKSUM` và không cấp dữ liệu cho khâu nhận tiền. Các mệnh giá trong bảng chưa xác nhận trạng thái cho phép nhận trên MDB. Xem [kết quả trên INBOX310 và kiểm thử mô phỏng](../reports/hardware/common-cash-diagnostics/CBA9-20261217.md).

## Phase 13 · Quy trình hiện hành

`common-cash-discovery.ps1` trên INBOX310 chỉ cho phép phiên phần cứng `PAYMENT` hoặc `BALANCE`, mỗi phiên có phê duyệt riêng. Script kiểm tra `CASH_MAINTENANCE` đã bật trên VPS và ba ứng dụng bán hàng hoặc kiểm tra khay đã vô hiệu hóa. Chế độ `FULL` còn dùng để xem kế hoạch offline. Thủ tục FULL và các truy vấn O bên dưới mô tả chức năng của Diagnostic, cần quy trình phê duyệt riêng trước khi thực hiện trên máy. [Phase 13](PHASE-13-CASH-PAYMENT.md)

## Phase 12C · Diagnostic 0.4.3

`cash-run` nhận ba trường cũ `nonce timeout baseline` và bốn trường khi có mode. `FULL` giữ D → B → G. `PAYMENT` chỉ phát B và `BALANCE` chỉ phát G. Mỗi chế độ độc lập cần baseline 45–60 giây, RX38 subtype 1 hợp lệ với đúng bố cục, lease phase 4, số lỗi parser/I/O bằng 0 và không có hoạt động tiền mặt. RX38 chỉ cho biết trạng thái máy. Chỉ RX5 hợp lệ cung cấp số dư cho lần kiểm tra G. Nếu số dư dương, phiên dừng và giữ nguyên số dư. Hai mode độc lập chặn `-AllowParameters` và `-RestoreCustomer`.

Native giữ `TIOCEXCL` và đóng FD trong tất cả đường kết thúc. Phiên cash mới có thể dùng cùng tiến trình với nonce mới và lease được audit lại. Quy tắc mở một lần của luồng Diagnostic Classic giữ nguyên. Lỗi EBUSY từ kernel hoặc holder khác cần audit riêng.

Sau khi đã phê duyệt triển khai, bấm nút **Chạy truy vấn chỉ đọc** trực tiếp trên INBOX310. Chạy PAYMENT trước. Chỉ chạy BALANCE trong phiên riêng sau khi audit thấy UART đã đóng và người vận hành xác nhận lần nữa.

~~~powershell
.	oolsadbcommon-cash-discovery.ps1 -AdbPath "C:platform-toolsadb.exe" -Serial "192.168.1.166:5555" -Timeout 15 -BaselineSeconds 60 -QueryMode PAYMENT -RunHardware -OperatorConfirmedIdle
.	oolsadbcommon-cash-discovery.ps1 -AdbPath "C:platform-toolsadb.exe" -Serial "192.168.1.166:5555" -Timeout 15 -BaselineSeconds 60 -QueryMode BALANCE -RunHardware -OperatorConfirmedIdle
~~~

Android Admin → **Giám sát hộp tiền thật** → **Chẩn đoán tiền mặt Common** mở TCN Diagnostic. Diagnostic giữ độc quyền UART và hiển thị kết quả đọc, marker kiểm tra bo, thời gian, frame, checksum, counters, timeout và các trường tiền mặt. Nút **Chạy truy vấn chỉ đọc** bị khóa khi thiếu quyền bảo trì.

Mặc định script chạy `DRY_RUN` và chỉ ghi kế hoạch cục bộ. Kết quả kiểm thử offline không xác nhận cổng thật, khả năng trả lời D/B/G/O, loại giao diện của CBA9 hoặc nhận tiền giấy. Sau khi người vận hành phê duyệt cài đặt, cài riêng Diagnostic, Admin và Customer khi cần các bản tương ứng.

~~~powershell
Set-Location C:TCN-Vending
$adb = "$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
$serial = '192.168.1.166:5555'
& $adb connect $serial
& $adb -s $serial install -r .uild	cn-diagnostic-debug.apk
& $adb -s $serial install -r .uild	cn-admin-debug.apk
& $adb -s $serial install -r .uild	cn-vending-debug.apk

.	oolsadbcommon-cash-discovery.ps1 -AdbPath $adb -Serial $serial -Timeout 15
~~~

Trước khi chạy thật, người vận hành cần đóng phiên khách, kiểm tra không còn tiền đang giữ hay giao dịch cục bộ, rồi dừng app bán hàng bằng quy trình bảo trì tại máy. Script từ chối khi tiến trình bán hàng còn chạy, có owner UART, hàng chờ bán từ xa chưa rỗng, hoặc thiết bị không khớp model/ABI/API. Nếu có sổ cash monitor riêng, thêm `-CashMonitorUri` trỏ tới API chi tiết `cash-hardware` của đúng máy và `-CashTokenFile` trỏ tới file token quản trị. Khi chưa cấu hình monitor, việc xác nhận giao dịch tiền mặt tại máy thuộc trách nhiệm người vận hành.

Sau khi được phê duyệt phát truy vấn, chạy:

~~~powershell
.	oolsadbcommon-cash-discovery.ps1 -AdbPath $adb -Serial $serial -Timeout 15 -RunHardware -OperatorConfirmedIdle
~~~

Thêm `-AllowParameters` vào cùng lệnh khi phạm vi duyệt bao gồm O và cache firmware của bo hiện tại xác nhận `17111.8`. Script cấp quyền theo PID, thời điểm khởi tạo tiến trình và uptime. Sau khi nhấn nút trong Diagnostic, JNI lấy `TIOCEXCL` và đọc termios kế thừa. Root supervisor xác minh lại owner và marker `READER_PREPARED` trước khi cấp quyền đọc/gửi. Sau baseline thụ động và kiểm tra reader, gửi D. Tiếp tục B rồi G khi D có RX18 hợp lệ. B timeout không chứng minh bộ nhận vắng mặt. Chỉ đến dãy O được duyệt khi G có RX5 hợp lệ và không thấy hoạt động tiền mặt. Dãy O dừng khi lỗi hoặc hết thời gian chờ.

Khi kết thúc, script thu hồi lease, kiểm tra FD đã đóng và lưu capture trong `reports/hardware/common-cash-diagnostics/`. Tùy chọn `-RestoreCustomer` khởi động lại màn hình Customer sau khi có báo cáo đóng phiên, mất owner Diagnostic và hàng chờ bán từ xa được kiểm tra lại. Các thao tác trên không yêu cầu force-stop, reboot hay thay đổi watchdog. Nếu ADB gián đoạn, quyền tự hết hạn trong tối đa 7 giây kể từ lần cấp gần nhất.

Diagnostic giữ giới hạn mở UART một lần cho mỗi tiến trình. Khi chuẩn bị lượt khác, dùng quy trình bảo trì để xác nhận PID mới. Script không chấm dứt tiến trình đang chạy.

[Giao thức và decoder](TCN-COMMON-CASH-PROTOCOL.md) · [Allowlist](HARDWARE-QUERY-ALLOWLIST.md)
