# Trạng thái triển khai TCN Vending

## INBOX310 · 22/12/2026

- Android 0.3.12 trên `192.168.1.59` giữ lưới khay cũ ở tab Máy bán hàng.
  [Tab Căn tin](KIDO-CANTEEN-CUSTOMER-UI.md) còn lỗi HTTPS trên Android 4.2.2.
- [Đồng bộ web quản lý](INBOX310-ADMIN-SYNC.md) đã xác nhận 2 sản phẩm, 17 giao dịch
  và biên nhận cập nhật khay 1 với giá trị giữ nguyên. Tiền mặt vẫn ở chế độ bảo trì.

## INBOX310 · 19/12/2026

Người vận hành xác nhận [hộp tiền CBA9](CBA9-HARDWARE.md) hoạt động bình thường trên bo mạch chính mới. IP hiện tại của INBOX310 là `192.168.1.218`. Các kết quả kiểm tra bên dưới được ghi nhận trước khi thay bo.

## Phase 13B · Local Admin Active Cash Discovery

- Diagnostic 0.4.4 và Admin 0.2.4 đã cài trên INBOX310 sau phê duyệt. Hai chế độ chủ động chỉ dùng một B hoặc G theo lease được cấp. Trình giả lập API 17 đạt 41 nhóm kiểm thử và đã mở Local Admin khi mất mạng. [Báo cáo Phase 13B](../reports/hardware/common-cash-diagnostics/PHASE-13B.md)
- Phân tích source xác nhận RX38 là bản tin trạng thái. Chưa có bằng chứng nó là heartbeat bắt buộc. B nhận RX23 qua checksum nhưng phiên dừng vì một frame khác sai checksum. G nhận RX5 hợp lệ với số dư bo nguyên bản `0`. UART đã giải phóng. Tình trạng CBA9 và khả năng nhận tiền còn chờ xác minh. [Chi tiết kỹ thuật](PHASE-13B-LOCAL-CASH-DISCOVERY.md)

## Phase 13 · Cash Payment Integration

- VPS đã bật `CASH_MAINTENANCE` cho `inbox310-1` và trả 0 lệnh dispatched. Cash API phần cứng trả HTTP 200 với trạng thái chưa có dữ liệu và số dư chưa xác định. [Báo cáo vận hành](../reports/hardware/common-cash-diagnostics/PHASE-13.md)
- Đã cô lập Android Customer, MotorTest và ShelfCheck. Diagnostic 0.4.3 (versionCode 8, API 17, ARMv7) đã cài trên INBOX310 sau khi người vận hành phê duyệt. [Quy trình Phase 13](PHASE-13-CASH-PAYMENT.md)
- Hai phiên PAYMENT và BALANCE độc lập đều nhận 0 byte trong 60 giây. Thiếu RX38 hợp lệ nên Diagnostic đóng UART trước khi gửi B hoặc G. Backend vẫn ở chế độ bảo trì. [Log và bộ đếm](../reports/hardware/common-cash-diagnostics/PHASE-13.md)
- Sổ tiền mặt lưu báo nhận, trả, kết quả giao hàng và báo hoàn theo bằng chứng giao thức. Các sự kiện chưa xác định cần đối soát. Việc nhận tiền và giao thức vật lý CBA9 chưa được nghiệm thu.

## Phase 12C · BUILD độc lập PAYMENT/BALANCE

- Diagnostic 0.4.3 đọc marker lease cũ và mới, giới hạn PAYMENT phát B và BALANCE phát G. FULL giữ D → B → G. Metadata của frame bị từ chối không chứa ASCII/HEX hoặc exception gốc. [Chẩn đoán Common](TCN-CASH-DIAGNOSTICS.md)
- INBOX310 hiện được kiểm tra đọc-only và vẫn dùng Diagnostic 0.4.2. Đã sao lưu APK đang cài. Lượt preflight phát hiện một lệnh bán từ xa còn pending ở khay 01. Cài APK và hai lượt TX thật chờ xác nhận riêng. [Báo cáo Phase 12C](../reports/hardware/common-cash-diagnostics/PHASE-12C.md)

## Giai đoạn 11 · Active Common Cash Diagnostics

- Diagnostic có allowlist được tách theo lease cho D/B/G và bảy tham số O đọc. Admin mở giao diện đọc, còn Diagnostic giữ độc quyền UART. Customer chỉ tiếp tục dùng đường inventory C và luồng bán hiện có. [Allowlist](HARDWARE-QUERY-ALLOWLIST.md) · [Quy trình](TCN-CASH-DIAGNOSTICS.md)
- RX2/RX5 dùng số dư tuyệt đối và giữ thời điểm, độ mới cùng phiên. RX38 chỉ là telemetry trên Java và backend. RX22/RX23 giữ trường thô, còn RX35 chỉ ghép theo ID khớp. Bằng chứng vật lý vẫn cần cho escrow, stack và doanh thu. [Schema và source](TCN-COMMON-CASH-PROTOCOL.md)
- Phase 11 thực hiện offline. Không cài APK, tiếp xúc INBOX310 hoặc gửi UART. Chuỗi phản hồi thật và loại giao diện CBA9 còn chờ nghiệm thu sau khi phê duyệt. [Báo cáo Phase 11](../reports/hardware/common-cash-diagnostics/README.md)

## Giai đoạn 9 · TCN MDB Bridge Driver

- Có codec nhị phân, parser streaming, checksum, phân loại discovery và giải mã mệnh giá bằng `BigDecimal`. Android Customer giữ nhận tiền thật `DISABLED` và tách quan sát bridge khỏi số dư Common. [Giao thức](TCN-MDB-PROTOCOL.md)
- Android Admin có màn hình chọn cổng, duyệt truy vấn, xem TX/RX HEX, trạng thái, lỗi và lịch sử. Helper ARMv7 giới hạn `ttymxc3`, dùng primitive chung với Native Serial JNI và gửi đúng một Query Paper đã duyệt. Hai cổng SPI bị khóa. [Discovery](TCN-MDB-DISCOVERY.md)
- Đường dây `ttymxc3` chưa xác minh. ADB tới INBOX310 không phản hồi trong lượt thực hiện, chưa có TX/RX MDB trên máy thật. [Báo cáo](../reports/hardware/mdb-discovery/)
- Đã kiểm thử unit và chạy Android Admin, Android Customer trên trình giả lập Android API 17. Dữ liệu kiểm thử dùng riêng trên trình giả lập. APK Android Admin và APK Customer ARM đã build và kiểm tra chữ ký v1 cho API 17. [Kết quả kiểm thử](../reports/hardware/mdb-discovery/README.md)

## Inventory 25 khay · 10/12/2026

- INBOX310 `192.168.1.166`, bo TCN161114 firmware `17111.8`. Lệnh Common `C` trên `/dev/ttymxc1` ở 38400/8N1 thu 49 bản ghi RX 25. Hai bộ kiểm checksum đều chấp nhận 49 bản ghi. 25 mã lẻ từ 01 đến 49 thuộc sơ đồ 5 × 5 và báo `WorkStatus=0`. 24 mã chẵn báo 255 và nằm ngoài cấu hình bán. Xác minh mới các khay 01, 03, 05, 07, 09, 11, 13, 15, 47 và 49. [Báo cáo inventory](../reports/hardware/motor-test/inventory-20261210-094902.txt)
- Android Customer `0.2.2`, Android Admin `0.2.1` và Web Admin đọc kết quả từ cùng luồng phần cứng. Backend giữ mã khay, frame gốc, checksum, thời điểm, nguồn, WorkStatus và số lượng bo báo trong kho dữ liệu hiện tại. Giá trị số lượng 199 là dữ liệu do bo báo và chưa được đối chiếu bằng kiểm đếm tại từng khay.
- Nút **Đọc lại trạng thái khay** gửi yêu cầu inventory riêng. Cùng worker Hardware Service phục vụ vend và inventory nên hai tác vụ được tuần tự hóa. Bộ đọc dùng buffer 256 byte, kiểm tra đường đọc trước khi phát duy nhất một frame `C`, ghép khung bằng parser streaming và nghe thêm khi cần để chốt đủ khay. RX 25 có thể tự phát, vì vậy thời điểm từng bản ghi được lưu độc lập. Lượt đọc thiếu, hết hạn hoặc lỗi giữ các bản ghi còn thiếu từ lượt trước. Sau 24 giờ, dữ liệu cũ mang nhãn cần xác minh lại.
- Ứng dụng chỉ cho chọn khay thuộc sơ đồ bán, có `WorkStatus=0` từ dữ liệu thật và bo chưa báo hết hàng. Thống kê hiển thị riêng phần cứng, tồn kho và cấu hình bán. Phiên inventory không phát lệnh quay motor, xuất hàng hay thanh toán.
- Đã kiểm tra sau khi cài trực tiếp trên INBOX310. Android Customer hiển thị 25/25 ô có thể chọn. Android Admin hiển thị cùng số tổng và đã gửi yêu cầu đọc thật. API Web Admin trả về đủ 49 bản ghi, 25 khay trong cấu hình có thể chọn. [Kết quả đối chiếu](../reports/hardware/motor-test/inventory-20261210-094902.txt)

## Giai đoạn 9

- Quan sát INBOX310 tại 192.168.1.108 cho thấy app vend hiện tại giữ UART 1, UART 2 không hoạt động trong cửa sổ đo. Log có sẵn chỉ ghi nhận RX 10, 27, 37 và 38. Chưa quan sát credit tiền mặt hoặc số dư stock. [Bằng chứng](../reports/hardware/cash-payment/README.md)
- Đã thêm adapter Common chỉ đọc, importer có kiểm checksum và sổ đối soát phần cứng trên Android Customer, Android Admin và Web Admin. Số dư giữ nguyên đơn vị bo; stack và giao hàng chỉ vào báo cáo sau khi có đối soát. Hệ thống chưa bật nhận tiền thật hay vend thanh toán tiền mặt. [Giai đoạn 9](PHASE-9-REAL-CASH-PAYMENT.md)

## Giai đoạn 8

- Xác nhận bộ nhận CBA9 theo tem người vận hành. Source stock cho thấy Common RX 2 có mệnh giá và số dư, còn nhánh MDB lấy đường dẫn từ `DEVICEMDB`. Chưa xác định giao thức và hai đầu dây của bộ nhận trên máy. [Phần cứng](CBA9-HARDWARE.md) · [Sự kiện Common](TCN-CASH-PROTOCOL.md)
- Thêm adapter chỉ đọc dùng chung vòng nhận với Vend Engine. Sổ Node và hai app Android cùng Web Admin có luồng mô phỏng escrow, stack, reject, xuất hàng, đối soát và chốt ca. Khóa thao tác và ID tờ được lưu bền. [Kiến trúc](CASH-PAYMENT-ARCHITECTURE.md) · [Giai đoạn 8](PHASE-8-CASH-PAYMENT.md)
- Backend mô phỏng mặc định tắt. Lệnh tiền mặt thật, cấu hình CBA9 và nghiệm thu stack vật lý còn chờ xác nhận người vận hành.

## Giai đoạn 6

- Hoàn thành bản đầu [FUNCTIONAL-PARITY-MATRIX.md](FUNCTIONAL-PARITY-MATRIX.md): đối chiếu toàn bộ
  81 chức năng của 8 module A–H trong MASTER TASK với mã nguồn decompile của APK gốc
  (`research/protocol-analysis/`, 148 file Java) và với tiến độ thật của hệ thống mới. 12 mục
  `HARDWARE_VERIFIED`, 2 `IMPLEMENTED`, 13 `PARTIAL`, 28 `SOURCE_CONFIRMED`, 16 `NOT_IMPLEMENTED`,
  10 `UNKNOWN`. Không bịa lệnh/kết quả: mọi mục chưa gửi lệnh thật trên bo hoặc chưa đọc đủ sâu
  nguồn stock được đánh dấu `UNKNOWN`/`SOURCE_CONFIRMED` kèm lý do cụ thể, không suy diễn hành vi.
- Dựng khung ứng dụng Android Admin tiếng Việt mới, `apps/android-admin` (package `vn.tcn.admin`,
  APK riêng `build/tcn-admin-debug.apk`), theo bước 3 của thứ tự thực hiện MASTER TASK: màn hình
  chính liệt kê 8 module A–H kèm tỉ lệ "đã xây/xác minh trên bo" mỗi module, chạm vào module mở
  danh sách chức năng với badge trạng thái màu theo đúng thang của ma trận, chạm vào một chức năng
  mở chi tiết (trạng thái, rủi ro, ghi chú) qua hộp thoại. Có ô tìm theo mã hoặc tên ngay màn hình
  chính — đây chính là cách triển khai G-10. Dữ liệu trạng thái lấy từ
  `apps/android-admin/.../FunctionCatalog.java`, bản rút gọn trên máy của ma trận; cập nhật song
  song cả hai khi một chức năng đổi trạng thái.
- Build thành công với `javac --release 7 -Werror` và `d8 --min-api 17`. **Chưa cài/chạy trên
  INBOX310 thật trong phiên này** — ADB-over-WiFi tới `192.168.1.233:5555` mất kết nối ngay trước
  khi cài (cùng kiểu flakiness đã gặp ở các phiên trước, cần tắt/bật lại "network ADB debugging"
  trên thiết bị); người vận hành chọn xử lý sau. G-10 và toàn bộ app này đang ở mức `IMPLEMENTED`
  (build được), chưa `HARDWARE_VERIFIED`.

## Giai đoạn 5

- Xây API hàng chờ lệnh điều khiển từ xa trên VPS (`apps/admin-web/server.js`, chạy dưới
  `tcn-vending-api.service`, cổng `8097`, người dùng hệ thống riêng `tcn-vending`, không ảnh hưởng
  các dịch vụ VPS khác), xác thực bearer token bằng `crypto.timingSafeEqual`. Đã kiểm end-to-end cả
  từ VPS và từ Internet công khai: enqueue → dispatch → report kết quả, và từ chối token sai/thiếu.
- Thêm `RemoteVendPoller`/`RemoteConfig` vào `apps/android-vending`: poll VPS mỗi 4000ms, không
  thêm dependency ngoài, chạy đúng Vend Engine thật (không qua thanh toán) khi có lệnh, chặn dequeue
  khi đang bận bằng cờ `vending`.
- Phát hiện và sửa lỗi backlog UART: UART mở liên tục giữa các lượt vend khiến broadcast
  `MACHINE_STATE(38)` tự phát của bo tích tụ trong buffer kernel khi không ai đọc; lượt đọc kế tiếp
  đổ nguyên backlog ra trong vài chục ms, gây `UNKNOWN`/`TIMEOUT` giả. Sửa bằng
  `nativeFlushInput()`/`tcflush(fd, TCIFLUSH)` gọi vô điều kiện ở đầu mỗi lượt vend.
- Build trang web điều khiển từ xa (`apps/admin-web/public/index.html`), dùng chung
  `tcn-vending-api.service` đã có, không thêm cổng/service mới.
- Chạy lại xuất hàng thật qua đúng luồng bán thật cho khay 17 (commandId
  `6b99d924-247e-444c-9d3a-d1d6379dd087`): `SELECTED(27)` → `remoteVend` → frame `37` →
  `MACHINE_STATE(38)` → `RX kind 10 status=1`. VPS ghi `SUCCESS`. Xác nhận ở tầng giao thức, không
  tự chứng minh hàng đã rơi. **Chưa xác nhận:** người vận hành xác nhận bằng mắt hàng đã rơi vào
  khay nhận cho đúng lượt này — khoảng trống trực tiếp của C-03/H-07/C-08 trong ma trận chức năng.
  Chi tiết: [Giai đoạn 5](PHASE-5-REMOTE-VEND.md) và [báo cáo test](../reports/phase-5-test-results.txt).

## Giai đoạn 4

- Diagnostic 0.4.0 (versionCode 5) đã build, cài trên INBOX310 và đối chiếu SHA-256. SDK có Motor Test một lần và UI hiển thị inventory từ RX 25, preview frame, ACK, quan sát, fault và lịch sử cục bộ. [Giai đoạn 4](PHASE-4-MOTOR-CONTROL.md) · [Xác minh APK](../reports/hardware/motor-test/apk-verification.json)
- Firmware `17111.8` qua nhánh P/96 của stock. Khay 17 xuất hiện trong RX 25 với work status 0. Giữ UART ở stock, chờ người vận hành chọn khay và xác nhận chạy một lần. Motor thật và cảm biến rơi chưa được xác minh. [Inventory](../reports/hardware/motor-test/inventory.json)

## Giai đoạn 3

- Native Serial Transport ARMv7/API 17, kiểm tra lease, auditor procfs và giao diện query-only đã được triển khai. Build giai đoạn này có JNI C độc lập với APK stock.
- Ở baseline có xác nhận nối dây, stock PID 2882 giữ cả hai cổng. Cổng chính tăng TX 72 và RX 0 trong 60 giây, kết quả `TX_WITHOUT_RX`. Hardware Mode tiếp tục khóa. Chuyển quyền, đo termios trực tiếp, gửi C/D thật và xác minh parser trên bo đều chưa diễn ra.
- Lượt chẩn đoán 3B trước đó xác nhận INBOX310, Android 4.2.2/API 17 và ADB root. Lượt xác minh APK sau đó đã kết nối ADB thành công tại `192.168.1.176:5555`. [Báo cáo chẩn đoán](../reports/hardware/connectivity-diagnosis-20261207.md)
- APK đã cài có package `vn.tcn.diagnostic`, versionName `0.3.0`, versionCode `2`, tại `/data/app/vn.tcn.diagnostic-2.apk`. APK tải về từ thiết bị có kích thước 66088 byte. SHA-256 của bản build và bản tải về trùng khớp: `BE8C9BDD0B93BC59563AFC6335F8D115AD5DCDA23A70504B09590BD7C17D1AD0`. Kết quả **PASS — SHA-256 MATCH**.
- Người vận hành đã xác nhận dây nguyên bản nối INBOX310 với TCN161114. Đợt đầu chỉ có 3 mẫu trong 10 giây. Baseline mới có 16 mẫu/cổng trong 75,167 giây, UART chính TX +15/RX +306, UART phụ TX/RX +0. Stock PID 2956 giữ `/dev/ttymxc1` FD 40 và `/dev/ttymxc2` FD 35 ở cả hai đầu cửa sổ. [Bằng chứng baseline](../reports/hardware/baseline-3b-20261207/summary.json)
- `HARDWARE_OBSERVED` cho frame RX 20 và 38. `HARDWARE_VERIFIED` cho luồng UART thụ động với stock trong baseline 75 giây. SDK đã bổ sung decode và dispatch sự kiện với fixture từ năm frame thật. Firmware, dữ liệu khay, nhiệt độ và RX 33 vẫn `UNKNOWN`.
- Hardware Mode tiếp tục khóa. Đã review watchdog và đường khởi động stock. 3C chờ xác nhận riêng của người vận hành trước khi dừng stock và mở UART bằng Diagnostic. APK 0.3.0 đang cài là bản đã xác minh SHA-256 trước thay đổi source. [Sở hữu UART](SERIAL-OWNERSHIP.md)
- Xem [giai đoạn 3](PHASE-3-HARDWARE-INTEGRATION.md) và [báo cáo test](../reports/phase-3-test-results.txt).

## Giai đoạn 3C (ổn định kết nối và truy vấn chủ động)

- Đã xác minh một phiên kết nối Diagnostic, cấu hình 38400/8N1 không flow control, noncanonical và ba frame RX thật. Hai phiên còn lại thiếu errno, PID/FD Diagnostic và timestamp lỗi nên nguyên nhân vẫn `UNKNOWN`. Audit mới nhất xác nhận stock PID 7592 giữ cả hai UART.
- Đã bổ sung log sự kiện UART/lease và chuyển lời nhắc mở xuống sau khi host xuất bản lease. Query gate đối chiếu toàn bộ cấu hình đường truyền đã xác minh. Chuẩn bị nghiệm thu 5 phiên độc lập và chờ xác nhận mới trước mỗi lần chuyển quyền. [Kế hoạch ổn định 3C](PHASE-3C-HARDWARE-QUERY.md)
- Diagnostic 0.3.2 (versionCode 4) đã cài với SHA-256 laptop/thiết bị trùng khớp. Regression đạt Android 32/32, SDK 11/11 và simulator 12/12. Stock PID 7592 vẫn giữ hai UART sau test, watchdog giữ nguyên. [Xác minh APK](../reports/apk-verification/sha256-verification-0.3.2.json)

### Các mốc trước đợt ổn định

- Baseline thụ động 120,04 giây tại 192.168.1.176:5555: stock PID 2956 không đổi, TX +30/RX +719
  trên UART chính, FD ổn định, 29/29 frame RX checksum hợp lệ. Script tự báo
  `INCONSISTENT_BASELINE` chỉ vì vượt ngưỡng cứng 120 giây của chính nó (120,04 > 120); mọi chỉ số
  khác đều lành mạnh. Cần đo lại trong khung 60–119 giây trước khi dùng cho `enter-maintenance.ps1`.
- **Phát hiện mới:** RX 25 (thông tin khay) xuất hiện 4 lần trong cửa sổ trên **không được yêu
  cầu bởi bất kỳ C nào** (Diagnostic chưa mở UART), checksum hợp lệ, đúng hình dạng 11 trường,
  cùng chu kỳ ~35 giây với 20/38. Nâng RX 25 lên `HARDWARE_OBSERVED`. Hệ quả: khi gửi C thật ở
  mục VII, một RX 25 nhận được sau đó không thể coi là chắc chắn là phản hồi của chính C đó chỉ
  theo thời điểm — Common không có trường ID tương quan.
- Watchdog, BootBroadcastReceiver và tiến trình giữ UART đã rà soát lại, khớp hoàn toàn với
  snapshot đã ghi ở [SERIAL-OWNERSHIP.md](SERIAL-OWNERSHIP.md), không có thay đổi.
- Sao lưu APK gốc (SHA-256 khớp bản đã lưu trước, không trôi dữ liệu), `TcnVending.db` +
  `.db-journal` (copy đồng thời trên thiết bị để nhất quán ở chế độ rollback-journal), config và
  app-info vào `research/backup/` (git-ignored, không có khóa/thanh toán nào vào Git).
- Sửa khoảng trống thực sự trong `HardwareQuerySession.pollBoardEvents()`: frame không thuộc
  Response 20/38 (gồm RX 25 chủ động và mọi mã lạ) từng bị bỏ qua không log khi Diagnostic rỗi;
  giờ được ghi `RX unsolicited <code> kind <KIND>` dưới cùng chính sách che dữ liệu đã có. Nhánh
  log của `query()` gắn rõ `kind UNKNOWN` cho mã ngoài bảng. `BoardEventDispatcher` không bị sửa.
  31/31 nhóm test Android (tăng từ 29, +1 nhóm mới), 11/11 nhóm SDK, SHA-256 build/thiết bị khớp
  (versionName 0.3.1, versionCode 3). PID stock không đổi suốt build/cài/test.
- **Mục VII — mở UART thật, một phần đạt.** Sau xác nhận riêng của người vận hành (có mặt trực
  tiếp tại thiết bị) cho cả việc dừng stock và mở UART, chạy ba lượt `enter-maintenance.ps1
  -Apply`, mỗi lượt theo sau ngay bằng `restore-original-app.ps1 -Apply`. Stock luôn được khôi
  phục về trạng thái nhận dữ liệu bình thường sau mỗi lượt, không lần nào bị bỏ lại ở trạng thái
  dừng. Lượt 2 **thành công**: Diagnostic mở thật `/dev/ttymxc1` với `TIOCEXCL`, đọc `termios` kế
  thừa trực tiếp trên FD của chính nó — 38400 baud, 8 data bits, không parity, **1 stop bit**,
  RTS/CTS tắt, IXON/IXOFF/IXANY tắt, VMIN 1/VTIME 0, noncanonical — và nhận thụ động ba sự kiện
  board thật (RX 38/1, RX 20, RX 38/17) ngay trên FD của Diagnostic, không qua log stock. `termios`
  chuyển từ `UNKNOWN` sang `HARDWARE_VERIFIED`, khớp hoàn toàn phân tích tĩnh ARM trước đó. Lượt
  1 và 3 không kết nối được (không có bằng chứng native library nạp lại hay capture mới); không
  có dữ liệu giả định nào được tạo để lấp khoảng trống. Phiên hết hạn trước khi kịp gửi C hoặc D;
  người vận hành chọn dừng sau lượt 3 thay vì force-stop máy thật thêm lần nữa trong lượt này.
- **Chưa thực hiện:** gửi C/D thật. Firmware, machine ID, danh sách khay, nhiệt độ: vẫn
  `UNKNOWN`. C và D vẫn `MOCK_VERIFIED`. Cần xác nhận riêng mới của người vận hành cho lượt
  force-stop/mở UART tiếp theo trước khi thử gửi C/D.
  Chi tiết: [giai đoạn 3C](PHASE-3C-HARDWARE-QUERY.md) và [báo cáo test](../reports/phase-3c-test-results.txt).

## Giai đoạn 2

- TCN Diagnostic Java/XML đã được xây dựng và cài trên INBOX310 API 17, package `vn.tcn.diagnostic`. Sáu màn hình dùng Protocol SDK và peer MOCK của giai đoạn 1.
- Đạt 16/16 nhóm instrumentation trên thiết bị, 10/10 nhóm SDK và 12/12 lượt simulator Windows. Đã kiểm tra Activity recreate, process restart, file export, logcat theo PID và sáu ảnh màn hình thực tế.
- Hardware Mode giữ khóa, app không có mở UART/JNI. Công cụ shell đọc được counters i.MX qua procfs. Stop bits và flow control thực tế tiếp tục chờ xác minh trên bench.
- Xem [kết quả runtime và số test](../reports/phase-2-test-results.txt), [ảnh thiết bị](../reports/screenshots/), [tương thích API 17](ANDROID-API17-COMPATIBILITY.md) và [điều kiện kiểm thử bench](HARDWARE-BENCH-TEST-PLAN.md).

## Giai đoạn 1

### Đã hoàn thành

| Hạng mục | Kết quả |
| --- | --- |
| Phân tích Common | Đối chiếu mã Java và thư viện native từ APK gốc. Bảng TX bao phủ A–P và ID O/P quan sát được. Bảng RX bao phủ 1–39 và phân biệt mã wire với mã nội bộ |
| SDK Java | JAR riêng gồm frame builder, checksum, streaming parser, định nghĩa lệnh, decoder và state machine. Core không import Android Framework |
| Simulator | JAR chạy trên Windows, transport MOCK trong bộ nhớ, cả hai format chọn khay và sáu kịch bản |
| Chống lệnh lặp | Chờ `27` đúng khay, phát tối đa một A cho một lượt, chống tái dùng ID và khay đã phát trong cùng session. Session khóa khi kết quả không xác định hoặc hết hạn |
| Android Diagnostic UI | Đã chuẩn bị đặc tả sáu màn hình, nguồn dữ liệu và tiêu chí kiểm thử. APK để bước tiếp theo |
| Hướng dẫn | README có lệnh build/test và cách chạy từng kịch bản |

### Kiểm thử thực tế

- Môi trường Windows có Git 2.51.0, Temurin Java/javac 17.0.21.1, Node.js 22.20.0, Python 3.15.0a3 và Android SDK Platform 36/36.1. Đường dẫn ADB đã cung cấp tồn tại. Các thao tác giai đoạn 1 diễn ra cục bộ.
- Build JAR thành công với `javac --release 7 -Xlint:all,-options -Werror`. Unit tests qua **10 nhóm** gồm checksum, frame, phân mảnh, ghép, checksum lỗi, tái đồng bộ, version/giá, decode, timeout và chống xuất trùng.
- Đã chạy **12 tổ hợp CLI**, gồm sáu kịch bản trên cả legacy và modern. Kết quả đều đúng, timeout chọn khay có 0 frame A và mỗi kịch bản đã xác nhận chọn khay có đúng 1 frame A.
- D8 từ Android Build Tools 36.0.0 tạo `classes.dex` từ JAR SDK với `--min-api 17`. Library stubs cục bộ là API 36. Việc chạy trên thiết bị API 17 chưa kiểm chứng.
- `aapt` xác nhận package `com.tcn.vending`, versionName `v2.1.1712.2701`, minSdk 17 và thư viện ARMv7 trong APK gốc. Git ignore đã được kiểm tra cho APK, mã dịch ngược và sản phẩm build.

### Chưa xác minh ở thời điểm kết thúc giai đoạn 1

- Cấu hình `termios` thực tế của INBOX310, nhất là stop bit, RTS/CTS, IXOFF/IXANY, VMIN/VTIME. Phân tích ARM đã xác nhận 8 data bits, parity disabled, IXON bị xóa, các cờ còn lại nêu trong đặc tả được kế thừa.
- Phiên bản bo trả về trong RX 31, format H áp dụng, cấu trúc payload và checksum RX, charset, số frame theo truy vấn, sơ đồ và đơn vị của nhiệt độ.
- Nhánh RX `10`, `16` và trường giá/status mà TCN161114 phát thật. Timeout của simulator là cấu hình local. Khoảng thời gian chạy và phân bố độ trễ của bo chưa đo.
- INBOX310 đang tách khỏi bo theo thông tin đầu vào. Không có capture UART hoặc kết quả chạy APK Diagnostic trên thiết bị ở giai đoạn này.

### Kế hoạch bench tại thời điểm kết thúc giai đoạn 1

1. Chuẩn bị APK Diagnostic chạy Simulator Mode trên API 17 và kiểm thử các màn hình với fixture MOCK.
2. Trong phiên bench được cho phép, xác minh riêng cấu hình UART và mức điện của đường serial. Quan sát thụ động cả hai chiều từ bên ngoài khi APK gốc sử dụng cổng. Ghi timestamp và đối chiếu frame RX an toàn với parser SDK.
3. So sánh bản ghi hợp lệ của Machine Info, Slot Info và Temperature với đặc tả. Xác nhận checksum RX, format H từ phiên bản đọc được và thời điểm kết thúc lượt slot. Dùng trace lịch sử đã lọc thông tin nhạy cảm để đối chiếu nhánh xuất `10/16` nếu có.
4. Giữ Hardware Mode khóa cho tới khi có phương án sở hữu cổng độc quyền được kiểm chứng. Giữ firmware và APK gốc theo hiện trạng. Kế hoạch giai đoạn 1 chỉ có kiểm thử xuất trên MOCK.
