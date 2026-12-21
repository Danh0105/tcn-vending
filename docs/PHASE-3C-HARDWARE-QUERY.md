# Giai đoạn 3C · Hardware Query Only

## Ổn định kết nối và truy vấn chủ động

| Lượt | Cửa sổ host | Bằng chứng UART | Stock sau rollback | Kết luận |
| --- | ---: | --- | --- | --- |
| 1 | 90 giây | Không thấy capture mới. Chưa lưu timestamp mở, PID/FD Diagnostic, exception, errno hay trạng thái lease tại lỗi. | 6391 | `UNKNOWN`. Có thể chưa tới JNI open hoặc lỗi trước lần RX đầu. |
| 2 | 120 giây | `/dev/ttymxc1`, `TIOCEXCL`, `termios` 38400/8N1, không flow control, noncanonical, VMIN 1/VTIME 0. Ba frame hợp lệ từ 16:36:58.781 đến 16:36:59.038 GMT+7. Capture không lưu số FD hoặc PID Diagnostic. | 6791 | Đã kết nối. Phiên hết hạn trước khi gửi C/D. |
| 3 | 150 giây | Không thấy capture mới. Chưa lưu chính xác timestamp mở, PID/FD Diagnostic, exception, errno hay trạng thái lease tại lỗi. | 7592 | `UNKNOWN`. Nếu dùng lại tiến trình của lượt 2, `opened_once` sẽ từ chối lần mở tiếp theo với `EBUSY` (16). Chưa có PID/start ticks để kiểm chứng giả thuyết này. |

Các giá trị 90/120/150 giây là cấu hình cửa sổ supervisor. Capture lượt 2 ghi `17:36:58.781–17:36:59.038 +0800`, tương ứng `09:36:58.781–09:36:59.038 UTC`. Không có bằng chứng để gán hai lượt thất bại cho ADB, callback Activity, `open(2)`/`TIOCEXCL`, quyền thiết bị, tranh chấp UART, watchdog, `TCGETS`, timeout RX hay hết lease. Việc library không nạp *lại* không xác định có gọi JNI hay không vì library được cache theo tiến trình. Capture cũ chỉ được tạo khi có RX được ghi hoặc query, nên thiếu capture cũng không chứng minh mở cổng thất bại ở syscall. [Bằng chứng ba lượt](../reports/hardware/query-only-session/README.md)

### Thay đổi có căn cứ

- Host chỉ hiện lời nhắc bấm mở sau khi `lease` đã xuất bản thành công. Transcript ghi UTC, PID/start ticks, chuyển pha, holder/FD hoặc thời điểm hết hạn. App ghi `TcnUart` cho yêu cầu mở, Activity dừng, trạng thái, lỗi và errno ở bước lease, mở device, `TIOCEXCL` hoặc đọc `TCGETS`. `logcat -v threadtime` cung cấp timestamp, PID và TID. Không ghi payload trong các log này.
- Giữ giới hạn một lần mở thành công mỗi tiến trình. Dùng PID/start ticks mới cho mỗi lượt độc lập. Worker ứng dụng tuần tự hóa open, đo cấu hình, đọc và close. JNI giữ mutex cho FD và kiểm tra lease khi poll/đọc/ghi. `cancel` dùng cờ atomic, vòng poll kiểm tra lại với khoảng chờ tối đa 50 ms. Activity dừng ngoài thay đổi cấu hình sẽ hủy phiên. Guard thu hồi lease khi chủ sở hữu thay đổi hoặc hết hạn.
- UI và JNI kiểm tra 38400/8N1, không flow control và noncanonical trước khi cho gửi C/D. Chế độ query đọc cấu hình kế thừa. Rollback audit cả hai UART và khôi phục stock trước khi pull capture tùy chọn, để sự cố sao chép capture không trì hoãn stock.

### Kế hoạch nghiệm thu 5 phiên độc lập

1. Xin xác nhận mới cho từng phiên trước khi dừng stock hoặc mở UART. Audit cả hai UART, kiểm tra ADB và watchdog, xác minh stock đang nhận frame hợp lệ. Dùng baseline còn hiệu lực trong 30 phút. Chuẩn bị rollback và ghi transcript UTC riêng cho từng phiên.
2. Bắt đầu bằng tiến trình Diagnostic mới, ghi PID/start ticks. Sau khi người vận hành xác nhận, chạy supervisor trong cửa sổ 165 giây, chờ `Inspect lease active` rồi xác nhận mở ở UI. Audit chỉ thấy đúng một FD cổng chính thuộc PID Diagnostic trước pha query.
3. Ghi `termios` và lắng nghe **ít nhất hai chu kỳ đầy đủ**, xác định từ ba mốc lặp tương đương. Với chu kỳ khoảng 35 giây, dành ít nhất 110 giây từ khi pha query được cấp để bao phủ thời gian đợi mốc đầu. Nếu thiếu thời gian hoặc thiếu mốc thì ghi lượt chưa đạt. Đối chiếu checksum, mã RX và số frame từ capture riêng của lượt. Giữ các nút C/D không được nhấn trong năm phiên thụ động.
4. Bấm Disconnect, kiểm tra UART đã đóng. Chạy rollback đã duyệt, audit stock trở lại hai UART rồi xác minh counter RX tăng và có log nhận mới từ PID stock sau khôi phục. Một lượt đạt khi có đủ hai chu kỳ hợp lệ và rollback thành công. Chỉ ghi **5/5** khi cả năm lượt đạt toàn bộ tiêu chí.
5. Dừng chuỗi nếu mất ADB, lease, có đổi owner, lỗi I/O nghiêm trọng, cấu hình sai hoặc rollback không hoàn tất. Khi mất ADB, lease không còn được gia hạn. Sau khi ADB trở lại, audit FD rồi rollback trước khi xét bất kỳ lượt nào khác. Nếu ADB vẫn mất, người vận hành tại chỗ thực hiện quy trình phục hồi đã duyệt.

Sau khi đạt 5/5, xin xác nhận riêng cho phiên query. Gửi C một lần, ghi thời điểm TX và các RX 25 trong cửa sổ nhận. Đối chiếu với chu kỳ 25 chủ động đã đo, giữ tương quan `UNKNOWN` nếu thời điểm chưa đủ phân biệt. Sau khi C kết thúc bình thường và đã qua 2 giây tối thiểu, gửi D một lần để tìm RX 18. Timeout hoặc lỗi kết thúc phiên và kích hoạt rollback. C/D chưa gửi thật. [Allowlist](HARDWARE-QUERY-ALLOWLIST.md)

## Lịch sử triển khai trước đợt ổn định

Tiếp nối [giai đoạn 3](PHASE-3-HARDWARE-INTEGRATION.md). Tài liệu này ghi lại phần đã thực hiện
của 3C (mục I–VI, và một phần mục VII — mở UART thật và đọc `termios` thật thành công, gửi C/D
thật thì chưa) cùng kế hoạch chính xác cho phần còn lại. Không có lệnh xuất hàng, chọn khay,
điều khiển động cơ hay thay đổi firmware nào được gửi trong giai đoạn này.

## Mức bằng chứng dùng trong tài liệu này

| Mức | Ý nghĩa |
| --- | --- |
| `SOURCE_CONFIRMED` | Đối chiếu trực tiếp với mã Java/ARM gốc đã giải dịch, không chạy trên thiết bị |
| `MOCK_VERIFIED` | Đã chạy qua JVM hoặc instrumentation với fixture giả lập, chưa có bo thật |
| `HARDWARE_OBSERVED` | Thấy trên UART thật khi quan sát thụ động (stock giữ cổng), checksum hợp lệ, chưa phải do Diagnostic chủ động gửi/nhận |
| `HARDWARE_VERIFIED` | Diagnostic tự gửi hoặc tự nhận trực tiếp trên UART thật và đã xác minh kết quả |

## Đã hoàn tất lượt này (2026-12-07, 192.168.1.176:5555)

### Trạng thái thiết bị và baseline

- INBOX310, API 17, armeabi-v7a, ADB root — `SOURCE_CONFIRMED`/đo trực tiếp, không đổi so với 3B.
- Stock `com.tcn.vending` PID 2956 không đổi so với baseline 3B. `check-uart-ownership.ps1` xác
  nhận stock giữ độc quyền cả hai UART (FD 40 chính, FD 35 phụ), không có holder lạ, Diagnostic
  chưa mở UART — `HARDWARE_VERIFIED` cho sở hữu FD tại thời điểm audit.
- Watchdog (`/sbin/watchdogd` PID 3177, tham số `5 120`, `watchdog_on` trống, không có service
  Ubox đăng ký) khớp với snapshot đã review trong [SERIAL-OWNERSHIP.md](SERIAL-OWNERSHIP.md).
  Không có thay đổi cần review lại từ đầu.
- Baseline thụ động 120,04 giây: TX +30 / RX +719 trên cổng chính, FD và PID ổn định suốt cửa
  sổ, không reset counter, 29/29 frame RX có checksum hợp lệ. **Không** đạt `Status =
  BIDIRECTIONAL_COUNTERS` mà `enter-maintenance.ps1` yêu cầu, chỉ vì script tự giới hạn cứng ở
  120 giây và lượt đo này dài 120,04 giây — toàn bộ chỉ số khác đều lành mạnh. Cần đo lại trong
  khung 60–119 giây ngay trước khi dùng cho mục VII. Dữ liệu:
  [reports/hardware/baseline-20261207-090802/](../reports/hardware/baseline-20261207-090802/).

### Phát hiện mới — RX 25 xuất hiện không được yêu cầu

Trong cửa sổ trên, **không có lệnh C nào được gửi** (Diagnostic chưa mở UART), nhưng RX 25
(thông tin khay) vẫn xuất hiện 4 lần, checksum hợp lệ, đúng hình dạng 11 trường, theo cùng chu
kỳ ~35 giây với các sự kiện 20/38 đã biết từ trước. RX 25 được nâng từ "chưa xuất hiện trong log
đã phân tích" lên `HARDWARE_OBSERVED`. Giá trị trường (giá, tồn kho, doanh thu) không được ghi
vào log hay tài liệu commit, theo đúng quy ước lọc riêng tư đã có sẵn trong
`collect-hardware-baseline.ps1`.

**Hệ quả cho mục VII:** bo phát 25 theo chu kỳ nội tại độc lập với truy vấn. Khi Diagnostic gửi
C thật, một RX 25 nhận được ngay sau đó **không thể được coi là chắc chắn là phản hồi của C đó**
— đây đúng là giới hạn "không có trường ID tương quan" đã nêu trong
[HARDWARE-QUERY-ALLOWLIST.md](HARDWARE-QUERY-ALLOWLIST.md), nay có bằng chứng thực nghiệm. Thao
tác viên nên gửi C ngay sau một mốc 25 chủ động vừa quan sát (đầu chu kỳ ~35 giây) để tối đa hoá
khoảng tin cậy trước khi phát broadcast kế tiếp, và capture phải ghi đủ timestamp/latency để
người review tự đối chiếu, không để phần mềm tự quyết "đúng là phản hồi của C".

### Sao lưu

`research/backup/` (đã nằm trong `.gitignore` qua quy tắc `research/` có sẵn, không bao giờ vào
Git): APK gốc (SHA-256 khớp 100% với bản đã lưu từ trước, không có trôi dữ liệu/firmware),
`TcnVending.db` + `.db-journal` copy đồng thời trên thiết bị trước khi pull (không giả định chỉ
file `.db` là đủ nhất quán ở chế độ rollback-journal), 3 file `shared_prefs`, và thông tin
`dumpsys package`/`pm list -f`/`packages.xml`. Không sửa file gốc trên thiết bị. Chi tiết:
[research/backup/MANIFEST.md](../research/backup/MANIFEST.md) (cục bộ, không vào Git).

### Cập nhật SDK / Android Diagnostic

`BoardEventDispatcher` (Response 20/38) không bị sửa — vẫn ổn định, có hồi quy 5 frame thật.
Khoảng trống thực sự, lộ ra trực tiếp từ bằng chứng RX 25 ở trên:
`HardwareQuerySession.pollBoardEvents()` gọi `events.dispatch(response)` nhưng bỏ qua giá trị
trả về — mọi frame không thuộc 20/38 (gồm cả 25 chủ động và mọi mã lạ) từng biến mất không log
khi Diagnostic ở trạng thái rỗi. Đã sửa để ghi `RX unsolicited <code> kind <KIND>` dưới cùng
chính sách che dữ liệu (`safe()`) đã dùng trong `query()`; nhánh log của `query()` cũng gắn rõ
`kind UNKNOWN` cho mã ngoài bảng phản hồi. Không suy đoán ý nghĩa mã 38 là kết quả xuất hàng ở
bất kỳ đâu. Thêm `HardwareRuntimeTests.verifyUnsolicitedAndUnknown()`; toàn bộ 31/31 nhóm test
Android (16 giai đoạn 2, 15 giai đoạn 3, tăng từ 14) và 11/11 nhóm SDK đạt. SHA-256 bản build và
bản cài trên thiết bị khớp
(`F2773493D676B68B9FA9AF4F155946C49CC452A9A6B1E3F6CFFD4A3E2AC42C5F`, versionName 0.3.1,
versionCode 3). PID stock không đổi suốt lượt build/cài/test. Chi tiết:
[reports/phase-3c-test-results.txt](../reports/phase-3c-test-results.txt).

### Rà soát script bảo trì

Không sửa logic `check-uart-ownership.ps1`, `enter-maintenance.ps1`, `restore-original-app.ps1`.
Chỉ thêm tham số tuỳ chọn `-Seconds` cho `collect-hardware-baseline.ps1` (mặc định vẫn 65, không
đổi hành vi khi không truyền tham số) để có thể đo đúng khung thời gian baseline yêu cầu.

## Mục VII — đã thực hiện một phần, dừng ở xác nhận trước khi thử lại

Người vận hành xác nhận cả hai điều kiện (dừng tạm `com.tcn.vending` và mở UART bằng Diagnostic)
và có mặt trực tiếp tại thiết bị. Thực hiện ba lượt `enter-maintenance.ps1 -Apply` trong phiên
này, mỗi lượt theo sau ngay bằng `restore-original-app.ps1 -Apply`; stock luôn được khôi phục về
trạng thái nhận dữ liệu bình thường sau mỗi lượt (xác minh bằng audit FD và logcat tươi), không
lần nào bị bỏ lại ở trạng thái dừng.

- **Lượt 2 — thành công.** Diagnostic mở thật `/dev/ttymxc1` với `TIOCEXCL` và giữ quyền đủ lâu
  để đọc `termios` kế thừa trực tiếp trên FD của chính nó, và nhận thụ động ba sự kiện board thật
  (RX 38/1, RX 20, RX 38/17). `reports/hardware/uart-termios.json`: `HARDWARE_VERIFIED` — 38400
  baud, 8 data bits, không parity, **1 stop bit**, RTS/CTS tắt, IXON/IXOFF/IXANY tắt, VMIN 1/VTIME
  0, noncanonical. Đây là lần đầu các trường stop bit và flow control được đo trực tiếp trên phần
  cứng thật, giải quyết phần `UNKNOWN` còn lại từ giai đoạn 1. Phiên hết hạn trước khi kịp gửi C
  hoặc D. Chi tiết: [reports/hardware/query-only-session/](../reports/hardware/query-only-session/).
- **Lượt 1 và 3 — không kết nối.** Không có bằng chứng native library được nạp lại hay file capture
  mới trong hai cửa sổ này (đối chiếu logcat và mtime). Không có dữ liệu giả định được tạo ra để
  lấp khoảng trống này.
- Người vận hành chọn dừng sau lượt 3, chưa thử gửi C/D thật trong phiên này.

Mức bằng chứng cập nhật: `termios` chuyển từ `UNKNOWN` sang `HARDWARE_VERIFIED`. C và D vẫn
`MOCK_VERIFIED` — chưa gửi thật, chưa có phản hồi 25/18 thật.

### Điểm tiếp tục mục VII

Thực hiện theo [kế hoạch nghiệm thu 5 phiên độc lập](#kế-hoạch-nghiệm-thu-5-phiên-độc-lập) ở trên. Các lần gửi C/D thật vẫn chờ xác nhận riêng sau khi đạt điều kiện ổn định.
