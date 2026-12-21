# Phase 12B — Chẩn đoán UART thô và khả năng quan sát khung bị từ chối

## Cập nhật Phase 12C

Diagnostic 0.4.3 chỉ đưa số byte của chunk, lý do từ chối, độ dài và checksum dạng số vào báo cáo. Chunk chưa ghép, candidate sai checksum, ASCII/HEX của candidate và nội dung exception bị ẩn. RX18/RX5 có schema số và checksum đúng có thể được xuất nguyên dạng. RX22/RX23 giữ các trường decimal, scale, reported amount, mệnh giá dạng số và thông tin sản xuất dạng ngày. Trường tự do, phần mở rộng và giá trị không đúng dạng được che trước khi tạo cả ASCII lẫn HEX. Dòng đã che mang nhãn `ASCII redacted` hoặc `HEX redacted` và giữ checksum gốc để đối chiếu. Bộ parser vẫn từ chối RX18 có checksum dây 2667 trong khi tổng ASCII là 1551. [Quy trình](TCN-CASH-DIAGNOSTICS.md)

Phạm vi: chỉ sửa source code, kiểm thử offline, build Diagnostic APK. Không cài lên INBOX310, không
chạy hardware test, không mở UART, không gửi lệnh motor/P, không sửa firmware/watchdog/baud rate,
không vô hiệu hoá maintenance guard nào — đúng theo giới hạn của Phase 12B.

## Bằng chứng phần cứng làm căn cứ

Phiên trước trên `/dev/ttymxc1` (38400/8N1, exclusive ownership thành công): TX `$$$|D|316%%%` được
Native chấp nhận, `Rejected frames = 1`, `Result TIMEOUT`, `SESSION_CLOSED`. Bộ đếm UART tích luỹ
TX=103/RX=278; năm mẫu sau phiên không đổi. Không có raw RX để xác định nguyên nhân khung bị từ chối;
chưa gửi B/G.

## Nhiệm vụ 1 — `StreamingParser` phân loại khung bị từ chối

`packages/tcn-protocol/src/main/java/tcn/protocol/StreamingParser.java` và `RejectedFrameEvent.java`
(mới) ghi lại, cho mỗi khung bị từ chối: `Reason` (`HEADER_RESYNC`, `FRAME_TOO_LONG`,
`INVALID_CHECKSUM`, `MALFORMED_FRAME`, `INVALID_ASCII`), candidate thô (ASCII theo quy ước byte-per-char
hiện có của codebase) và HEX, độ dài, checksum kỳ vọng/thực tế khi xác định được (dựa trên việc tìm
được dấu `|` cuối để tách payload — nếu không tìm được, cả hai để `null`, không suy diễn), thông báo
exception của `Frame.parse`, mốc thời gian theo đồng hồ hệ thống và `System.nanoTime()`. Phân loại dùng
lại đúng thứ tự kiểm tra của `Frame.validPayload`/`Frame.parse` (đọc, không sửa `Frame.java`) nên khớp
với quyết định thật của parser, không suy đoán riêng.

API cũ (`feed`, `rejectedFrames`, hai constructor) giữ nguyên hành vi và chữ ký — có test hồi quy xác
nhận số lượng khung hợp lệ/bị từ chối không đổi. Thêm `hasPartialFrame()` (còn khung chưa kết thúc
`%%%`) và `rejectedFrameEvents()` (bản sao bất biến, giới hạn số lượng giữ lại qua constructor thứ ba
`StreamingParser(maxFrameBytes, eventLogLimit)`, mặc định 200, cũ nhất bị loại trước).

Không bỏ qua checksum, không tự sửa nội dung khung nhận được — `record(...)` chỉ đọc lại candidate đã
có, không có đường nào ghi ngược vào `candidate` hoặc làm thay đổi quyết định accept/reject của
`feed()`.

## Nhiệm vụ 2 — `HardwareQuerySession` ghi RX chunk và rejection đầy đủ

`apps/android-diagnostic/.../core/HardwareQuerySession.java`:

- Ghi từng RX chunk **trước** khi đưa vào `parser.feed()`: số byte, HEX, ASCII escaped, mốc thời gian.
  Nội dung bị giữ lại (không hiện ASCII/HEX) khi chunk đó giải mã ra một khung không nằm trong đúng
  danh sách đã được disclose cho khung đơn lẻ (`safe()` hoặc khớp cash theo truy vấn đang chạy) hoặc
  khi còn một khung chưa hoàn tất sau khi feed — vì một chunk là byte thô, không thể redact theo từng
  field như một khung đã decode được. Việc này giữ đúng chính sách che giấu tham số cấu hình đã có
  (test `MOCK-SECRET`/`MOCK-UNKNOWN` trong `HardwareRuntimeTests` vẫn phải qua).
- Ghi **mọi** khung hợp lệ kể cả không khớp truy vấn hiện tại — cơ chế này đã có từ trước (mỗi khung
  luôn có một dòng trace, dù nội dung có thể bị redact); không cần sửa.
- Ghi đầy đủ rejection event (lý do, độ dài, checksum kỳ vọng/thực tế, exception, ASCII/HEX candidate)
  bên cạnh dòng tổng số đã có, cho cả `query()` và `pollBoardEvents()`.
- Parser dùng chung một field `final StreamingParser parser` giữa baseline thụ động
  (`pollBoardEvents`) và truy vấn chủ động (`query`) — xác nhận còn nguyên, có test hồi quy
  (`verifyBaselineToQueryPartialFrameContinuity`), không có đường reset buffer nào làm mất khung dở.
- Đọc qua `read(int)` dùng chung cho cả hai luồng; `errno`/`EAGAIN`/`EINTR`/timeout đã được xử lý đúng ở
  tầng native (xem phần dưới) — `read()` giờ đếm `nativeIoErrors` khi native trả lỗi thật (số âm), và
  cập nhật `rxBytesTotal`/`lastRxTimestampMillis` khi có byte thật, không khi timeout không có dữ liệu.
- Không có `tcflush`/`TCFLSH` nào quanh TX ở tầng native (xem Nhiệm vụ native dưới) — không thêm, vì
  thêm vào sẽ thay đổi hành vi UART (xoá byte RX đang chờ) mà chưa xác định được nguyên nhân cần nó.

## Audit tầng native (chỉ đọc, không sửa `serial_jni.c`)

- `read_bytes()`: `EAGAIN`/`EWOULDBLOCK`/`EINTR`/đọc được 0 byte đều được coi là "chưa có dữ liệu, tiếp
  tục chờ tới deadline rồi trả 0" — không bao giờ lẫn với lỗi thật (lỗi thật trả số âm qua `-errno`).
  `wait_fd()`/`write_all()` cũng tự động thử lại khi `EINTR`. Kết luận: errno/EAGAIN/EINTR/timeout đã
  được xử lý đúng từ trước; đây không phải nguyên nhân khả dĩ của TIMEOUT quan sát được.
- Không có lệnh flush buffer input/output nào quanh `nativeWrite`. Nghĩa là byte RX còn tồn trong buffer
  kernel từ **trước khi TX** (ví dụ nhiễu hoặc dữ liệu còn sót từ tiến trình sở hữu cổng trước đó) sẽ
  lẫn vào lần đọc đầu tiên sau TX. Đây là một giả thuyết hợp lý cho khung bị từ chối quan sát được
  (`Rejected frames = 1`), nhưng **chưa được xác nhận** — cần raw RX của lần chạy đó để biết, và lần đó
  không có raw RX. Khả năng này chỉ được ghi lại, không được khẳng định là nguyên nhân.

## Nhiệm vụ 3 — `CommonCashDiagnosticsActivity`

- Guard file `cash-run` nay có 3 trường: `nonce timeout(1-15s) baseline(45-60s)` — bắt buộc đủ 3, bản
  cũ 2 trường sẽ bị từ chối bởi `request()` (đồng bộ với bản `common-cash-discovery.ps1` mới).
  Baseline thụ động đầu tiên (trước khi gửi D) dùng giá trị này thay cho 2,5 giây cố định trước đây.
- Thêm dòng `DIAG rawRxBytes=... validFrames=... rejectedFrames=... lastRejectionReason=... rxCode=...
  checksum=... lastRxAt=... nativeIoErrors=...` sau baseline, sau mỗi `step()` (D, B, G, và từng O nếu
  được duyệt), và trước `SESSION_CLOSED` — hiển thị trực tiếp trên `report` (màn hình) và trong file.
- Điều kiện dừng khi D không có RX18 hợp lệ (`throw new IOException("Chưa có RX18 đủ điều kiện kiểm tra
  mainboard")`) **giữ nguyên, không sửa**. Không có đường nào gửi B hoặc G trước khi D hoàn tất hoặc để
  thay thế D — thứ tự D → B → G (→ O nếu duyệt) không đổi.

## Nhiệm vụ 4 — `common-cash-discovery.ps1`

Thêm `-BaselineSeconds` (45-60, mặc định 60), truyền vào guard file, và cộng vào tổng thời gian chờ của
script (`55 + 10*Timeout + BaselineSeconds`). Thêm `Get-UartCounters` (dùng lại trong
`uart-audit-common.ps1`, chỉ `cat /proc/tty/driver/IMX-uart`, không đổi quyền procfs) và
`Record-UartCounters` lấy mẫu UART1 độc lập với tiến trình app tại 5 mốc: trước khi mở UART, lúc vào
`PASSIVE_BASELINE`, trước mỗi lần TX (`HARDWARE TX attempted ASCII` xuất hiện), sau mỗi lần TX (`TX
accepted by native transport` xuất hiện), và 5 mẫu cách nhau 1 giây sau `SESSION_CLOSED` — đúng theo mô
tả "năm mẫu sau phiên" trong bằng chứng gốc. Delta chỉ tính giữa hai mốc liên tiếp và được ghi kèm tên
hai mốc đó; **không có chỗ nào gán toàn bộ delta RX cho phản hồi của riêng một truy vấn** — một mốc
`AFTER_TX_n` có thể gồm cả RX của board event không liên quan. Mỗi phiên xuất thêm
`<report>-uart1-counters.csv` cạnh file `.txt`.

## Nhiệm vụ 5 — Kiểm thử

- `tests/src/main/java/tcn/tests/ProtocolTests.java` — nhóm mới `rejectedFrameDiagnostics()`: mỗi
  `Reason`, `hasPartialFrame()` qua ranh giới feed(), và giới hạn log (`eventLogLimit=3`, xác nhận giữ
  đúng 3 sự kiện mới nhất, số đếm `rejectedFrames()` không bị giới hạn theo log). **Đã chạy qua
  `tools/test.ps1`: PASS 13/13 nhóm**, cùng các nhóm cũ không đổi (fragmented, nested header qua
  `invalidFrameRecovery`, checksum sai, thiếu terminator ngụ ý trong `fragmentedFrames`, nhiều khung,
  v.v.).
- `apps/android-diagnostic/.../HardwareRuntimeTests.java` — ba nhóm mới qua `HardwareQuerySession`
  thật (không mock parser): `verifyNestedHeaderMidQuery` (header lồng giữa truy vấn không làm mất khung
  theo sau, có ghi `RX rejected HEADER_RESYNC`), `verifyFrameTooLongAndMissingTerminator` (candidate
  quá dài và khung thiếu `%%%` đều dẫn tới TIMEOUT sạch, không crash, không tự resolve sai),
  `verifyBaselineToQueryPartialFrameContinuity` (khung bị cắt giữa `pollBoardEvents` và `query` vẫn
  hoàn tất đúng trong truy vấn kế tiếp — bằng chứng trực tiếp cho việc giữ trạng thái `StreamingParser`
  qua ranh giới baseline/truy vấn). Test cũ (`verifyBoardEvents`) được sửa một assertion
  (`.isEmpty()` → `.contains("RX chunk bytes=2")`) vì log RX chunk mới đổi đúng-như-mong-đợi hành vi đó
  từ "im lặng" thành "có ghi nhận" — đây là cải thiện chủ đích của Nhiệm vụ 2, không phải hồi quy.
  **Các nhóm này đã được build qua `apps/android-diagnostic/build.ps1` (biên dịch sạch) nhưng CHƯA
  được thực thi trong phiên này** — bộ test này là Android Instrumentation (`am instrument`), cần một
  thiết bị hoặc emulator; phiên này không có emulator sẵn và bị cấm chạy trên INBOX310 thật theo đúng
  giới hạn của Phase 12B. Không báo kết quả PASS cho bộ này để tránh bịa kết quả kiểm thử.
- Diagnostic APK: `versionCode 7`, `versionName 0.4.2` (`AndroidManifest.xml`), build thành công tại
  `build/tcn-diagnostic-debug.apk`.

## Bàn giao

- Source code: `StreamingParser.java`, `RejectedFrameEvent.java` (mới), `HardwareQuerySession.java`,
  `CommonCashDiagnosticsActivity.java`, `common-cash-discovery.ps1`, `uart-audit-common.ps1`, cộng tác
  dụng phụ đã sửa cùng lúc: `HardwareRuntimeTests.java` (test mới), `tools/test.ps1` (cùng lỗi
  `$ErrorActionPreference` đã gặp ở các script build khác trong dự án — sửa tại chỗ).
- Diagnostic APK 0.4.2: `build/tcn-diagnostic-debug.apk`.
- Kết quả kiểm thử offline: `tools/test.ps1` → PASS (13 protocol + cash adapter + 5 MDB bridge nhóm).
  Instrumentation Android: biên dịch sạch, **chưa thực thi** (xem Nhiệm vụ 5).
- `common-cash-discovery.ps1` cập nhật: `-BaselineSeconds`, 5 mốc UART1 độc lập, CSV kèm báo cáo.
- Báo cáo nguyên nhân: không xác nhận được nguyên nhân thật của TIMEOUT/Rejected=1 trong phiên gốc vì
  phiên đó không có raw RX. Giả thuyết hợp lý nhất sau audit: không có flush quanh TX ở tầng native nên
  byte còn sót từ trước khi mở UART có thể lẫn vào lần đọc đầu; tầng errno/EAGAIN/EINTR/timeout đã được
  xác nhận xử lý đúng, loại khỏi danh sách nguyên nhân khả dĩ. Lần chạy kế tiếp (sau khi được phê duyệt)
  sẽ có raw RX, phân loại rejection cụ thể, và 5 mốc UART1 độc lập để xác nhận hoặc loại giả thuyết này.

## Lệnh PowerShell kiểm thử phần cứng sau khi được phê duyệt

Chưa chạy. Chạy sau khi người vận hành xác nhận máy không có giao dịch/tiền mặt đang chờ, đúng quy
trình đã có của script:

```powershell
pwsh tools/adb/common-cash-discovery.ps1 `
    -Serial '192.168.1.166:5555' `
    -RunHardware `
    -OperatorConfirmedIdle `
    -Timeout 15 `
    -BaselineSeconds 60
```

Thêm `-AllowParameters` chỉ khi đã xác nhận firmware `17111.8` và muốn chạy thêm dãy O3/28/63/64/65/68/69.
Thêm `-CashMonitorUri`/`-CashTokenFile` nếu Phase 9 đã có máy chủ giám sát thật để đối chiếu hàng chờ.
