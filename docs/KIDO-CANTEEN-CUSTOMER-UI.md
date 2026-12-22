# Giao diện chọn món KIDO CANTEEN trên INBOX310

## Khôi phục giao diện máy bán hàng · 0.3.11

Theo yêu cầu mới nhất, tab Máy bán hàng trở lại bố cục trước bản KIDO: header tối,
banner lớn, lưới khay theo sơ đồ máy, khu vực thanh toán phía dưới. Layout gốc từ
commit `d7661be` được giữ trong `vending_machine.xml`, nhúng vào khung hai tab.
Các phương thức dựng lưới/thẻ sản phẩm và phần đầu payment panel được phục hồi
từ cùng baseline. Giữ kiểm tra sản phẩm trước checkout và cơ chế bảo vệ đổi tab.
`CanteenWebPanel` và website không thay đổi trong lần khôi phục này.

Đã build/ký API17 và cập nhật đè lên INBOX310: versionCode 24, versionName 0.3.11.
Ảnh thiết bị xác nhận bố cục cũ; kiểm tra chuyển sang Căn tin rồi trở về đạt,
tab web vẫn hiển thị lỗi tải như trước. SQLite đạt `ok`, 2 sản phẩm, 17 giao dịch.
Giữ `cash_maintenance=1` từ lần trước; không thử nhận tiền hoặc xuất hàng.
Backup trước cập nhật: `build/inbox310-install-backup/vending-0.3.10.apk`.
Ảnh nghiệm thu: `build/inbox310-install-backup/restored-machine.png`.

## Hai tab trên INBOX310 · 0.3.10

- **Máy bán hàng**: giữ catalog cục bộ, chọn khay và luồng thanh toán/xuất hàng.
- **Căn tin**: WebView mở trực tiếp `https://fe.kidocanteen.kidoedu.vn/`;
  không thay đổi source hoặc cấu hình website. Trang `/review/order` là bản xem thử,
  không dùng làm điểm đặt đơn thật mặc định.
- Chặn đổi sang Căn tin khi đang có phiên tiền mặt, QR, giao dịch chưa hoàn tất
  hoặc chưa xác nhận tắt nhận tiền. Khi ở Căn tin, các thao tác vending nhận trạng
  thái bận; không có JavaScript bridge gọi phần cứng từ website.
- WebView không cho truy cập file/content, không bỏ qua lỗi chứng chỉ HTTPS;
  nút Tải lại mở lại trang gốc. Nút Quay lại duyệt lịch sử web rồi về Máy bán hàng.

Đã kiểm tra bản 0.3.10 trên máy: chuyển qua lại hai tab được, hai sản phẩm vẫn
hiển thị. Website trả HTTP 200 trên máy tính nhưng HTML chỉ có script `type=module`;
WebKit Android 4.2.2/API17 trên INBOX310 không hỗ trợ thực thi kiểu trang này.
Thử tải trên thiết bị nhận `WebViewClient` error `-11` (SSL handshake), không vào
được luồng đặt món. Tab hiển thị lỗi tải web; có thông báo tương thích cho trường
hợp tải trang thành công trên engine cũ. Không coi đặt món căn tin là đã hoạt động.
Sau cập nhật, kiểm tra lại SQLite đạt `ok`, còn 2 sản phẩm và 17 giao dịch;
thiết bị được để lại ở tab Máy bán hàng.

Trước khi cập nhật từ 0.3.9, màn hình đang có cảnh báo chưa xác nhận tắt nhận tiền
sau chọn khay 17 (`RX2=0`, không xác nhận được cấu hình). Đã giữ chặn tiền mặt qua
`cash_maintenance=1` trước khi restart để không xóa cảnh báo chỉ vì thay phiên app.
Chưa xác minh bo đã tắt nhận tiền; cần xử lý kết nối/đối soát bo trước khi mở lại
nhận tiền. Lần thay đổi hai tab không thử nhận tiền hoặc xuất hàng.

## Phạm vi mới nhất ngày 22/12/2026

Người dùng xác nhận chỉ cần INBOX310 điều khiển bo chọn món và xuất hàng;
màn hình nhỏ cạnh bàn phím vật lý do bo tự hiển thị. Không xây giao thức cập nhật
màn hình riêng. Đây là phạm vi điều khiển máy mới nhất, thay cho hướng chỉ nhận tại
quầy trong ghi chú khảo sát bên dưới.

Đối chiếu source hiện tại: `VendingActivity.select` chọn sản phẩm ở giao diện và
khởi động luồng tiền mặt theo cấu hình. Sau khi thanh toán được xác nhận,
`vendSlot` gọi `VendController.runVend`: gửi chọn khay Common, chờ RX27 đúng khay,
rồi gửi xuất từ xa và chờ kết quả. Không có lệnh chọn khay gửi ngay tại lần chạm
thẻ sản phẩm. Giá truyền trong lệnh xuất từ xa hiện là `0`; số tiền giao dịch được
quản lý ở tầng ứng dụng. Vì vậy chưa được khẳng định màn hình nhỏ hiển thị đúng
giá bán/tổng tiền từ catalog Android. Cần quan sát thực tế nếu yêu cầu hiển thị giá.

Đã cài bản giao diện 0.3.9 (versionCode 22) lên INBOX310 `192.168.1.59:5555`.
Không tìm thấy khóa ký cũ; người dùng đã cho phép gỡ/cài lại và phục hồi dữ liệu.
Đã phục hồi 2 sản phẩm, 17 giao dịch, preferences, ảnh và tệp cấu hình; SQLite
`integrity_check` trả `ok`. Bản sao lưu nằm tại `build/inbox310-install-backup/`.

Build dùng thư viện ARM `libtcn_vend_serial.so` lấy từ APK trước đó trên chính máy,
không biên dịch lại native bằng NDK. Sáu JNI entrypoint cần thiết đều có trong
thư viện. `build.ps1` có thêm `-PrebuiltSerialLibrary` và `-PlatformJar` để tái lập.
APK mới ký v1, xác minh cho API 17 đạt; 13 nhóm protocol test đạt.
SHA256 APK: `444683669E197235FC30E2F93911CB1E365910814856499A26A4824F83A27A88`.

Đã dừng `com.tcn.vending` trước khi mở bản mới để tránh tranh cổng. Activity mở
thành công, ảnh chụp thiết bị xác nhận giao diện mới và 2 sản phẩm; không thấy
crash trong log kiểm tra. Trạng thái khay hiện lấy từ dữ liệu lưu trên máy;
header số dư vẫn báo chưa nhận. Chưa xác minh lại RX số dư hay xuất hàng thật
trong lần cài này. Ảnh kiểm tra: `build/inbox310-install-backup/kido-0.3.9-screen.png`.

## Khảo sát trước đó: nhận món tại quầy (không phải luồng điều khiển máy hiện tại)

Học sinh chọn nhiều món trên INBOX310 để **nhận tại quầy căn tin**. Giỏ hàng căn tin
không được gọi `VendingActivity.select`, `CashAcceptanceSession` hay lệnh motor xuất khay.
Các mô tả giao diện gắn với khay ở phần dưới là bản thử trước khi làm rõ yêu cầu,
không phải luồng đặt món sẽ triển khai. Bản thử này chưa được cài lên thiết bị.

Đã đọc source đang có trên VPS `160.250.132.143`:

- `/var/www/FE_Kido_MBH/src/App.jsx`: `/review/order` dùng dữ liệu giả;
  `/order` là màn hình học sinh có `StudentRoute`, `/kitchen` có `KitchenRoute`.
- `/var/www/mbh/src/modules/cart/cart.controller.ts`: giỏ học sinh dùng JWT và
  chi nhánh từ token. `GET /cart/me`, `POST /cart/me/items` nhận `productId`,
  `quantity`, `note`; sửa/xóa qua `/cart/me/items/:itemId`.
- `POST /cart/me/complete` tạo đơn từ giỏ; DTO hỗ trợ `TAKEAWAY`, `PRE_ORDER`
  và phương thức `WALLET`, `CASH`, `MOMO`. Phải chọn rõ phương thức thanh toán,
  không dựa vào mặc định WALLET của backend.
- `/var/www/FE_Kido_MBH/src/api/orders.js` dùng mã đơn do backend trả về
  (`orderNumber` hoặc `code`), và giữ ID nội bộ riêng để cập nhật trạng thái.
- Backend có danh sách `/orders/pending-cash`, `/orders/preparing`,
  `/orders/ready-to-pickup` và thao tác xác nhận nhận món. Thao tác của quầy cần
  tài khoản đúng vai trò; không nhúng tài khoản root hoặc token nhân viên vào kiosk.

Các đường dẫn API trên là đường dẫn controller, cần áp dụng base URL của cấu hình
căn tin. Chưa thực hiện giao dịch tạo đơn hoặc trừ tiền thật để kiểm tra tích hợp.
Số dư bo mạch là quan sát riêng, không được coi là số dư ví học sinh hay chứng cứ
thanh toán đơn căn tin. Đang chờ xác nhận thanh toán ở quầy, qua ví hay qua bo mạch
để hoàn thiện luồng. Cần xác định chi nhánh và phiên đăng nhập học sinh cho INBOX310.

Admin `https://admin.vending.kidoedu.edu.vn/` đã triển khai HTTPS từ source
`vending_machine_admin` commit `97796811de4ca8d115ae8da1106c598c5c73d6e5`.
Ứng dụng này hiện lưu dữ liệu mô phỏng trong localStorage, chưa nối backend căn tin.

## Phạm vi bản thử trước khi làm rõ yêu cầu

Giao diện Customer của `vn.tcn.vending` dùng bố cục tham chiếu từ
[`fe.kidocanteen.kidoedu.vn/review/order`](https://fe.kidocanteen.kidoedu.vn/review/order):
đầu trang nhận diện căn tin, ô tìm món, lưới sản phẩm và giỏ hàng ở bên phải. Trang tham chiếu được
đối chiếu ngày 21/12/2026 và tải danh sách món từ bundle tĩnh; trong lượt kiểm tra không có request
XHR/fetch cung cấp hợp đồng catalog, học sinh, số dư hoặc tạo đơn.

Ứng dụng Android vì vậy không sao chép dữ liệu mẫu trên trang. Tên, giá, ảnh, trạng thái bật bán và
tồn kho tiếp tục lấy từ `ProductStore` cục bộ. Khay chỉ được chọn khi thuộc sơ đồ thật, Mainboard báo
trạng thái cho phép và sản phẩm còn bán. Mỗi lượt chỉ có một sản phẩm vì một phiên Common chỉ chọn và
xuất một khay.

Không hiển thị tên, lớp hoặc số dư tài khoản học sinh giả. Ô số dư trên đầu trang mang nhãn rõ
**Số dư bo** và chỉ đổi khi nhận được quan sát Common hợp lệ.

## Cấu hình Common đã tìm lại

- Cổng chính: `/dev/ttymxc1`.
- Đường truyền đã đo: `38400`, 8 data bits, không parity, 1 stop bit, không RTS/CTS hoặc XON/XOFF,
  noncanonical.
- `G` (`$$$|G|319%%%`) đọc số dư và nhận RX5. RX2 mang mệnh giá tiền giấy cùng số dư tuyệt đối.
- Chú thích lịch sử trong `VendingActivity` ghi: một tờ thật `10.000đ` trên INBOX310 ngày
  10/12/2026 cho số dư bo `10000`; với phần cứng đó đơn vị bo bằng VND theo tỉ lệ 1:1. Nếu RX22/RX23
  khai báo scale khác, giá trị do bo khai báo được ưu tiên. Capture gốc không có trong checkout này;
  chưa xác minh lại tỉ lệ trên bo mới sau khi thay ngày 19/12.
- Luồng bán hiện tại vẫn dùng `CashAcceptanceSession`: tắt đầu nhận giấy/xu, xác nhận `G=0`, đọc giới
  hạn O68 và lỗi O63/O64, giữ O66 (xu) bằng 0, bật giấy qua P65, nhận RX2, rồi tắt lại P65/P66 trước
  khi cho phép xuất hàng. Không có lệnh tiền hoặc motor mới trong thay đổi giao diện.

`P98 ENTER/EXIT` là quy trình bảo trì riêng để kiểm tra đầu nhận giấy, không được dùng cho checkout
của học sinh.

## Bố cục và hành vi

- Header xanh KIDO CANTEEN × TCN, trạng thái số dư bo tách biệt.
- Tìm theo tên món hoặc mã khay; không tự suy diễn danh mục khi dữ liệu catalog chưa có trường danh
  mục.
- Chỉ hiện sản phẩm đã cấu hình trong sơ đồ khay; ô khóa, hết hàng hoặc lỗi vẫn hiển thị nhưng không
  thể chọn.
- Giỏ hàng hiển thị tên món, khay và tổng tiền. Các trạng thái nhận tiền, VietQR, đối soát và tự động
  xuất hàng dùng nguyên logic hiện có.
- Màn hình INBOX310 hiện đo được `1920 × 1080`, density `160`; Activity giữ portrait như bản đang
  vận hành và dùng bố cục hai cột trong vùng nội dung.

## Xác minh

Ngày 21/12: resource AAPT2, 59 source Java với `--release 7` và D8 `--min-api 17` đạt.
13 nhóm protocol và CashAdapterTests đạt. CashAcceptanceTests dừng ở assertion kỳ vọng coin bật,
trong khi source hiện tại giữ coin tắt ở chế độ PAPER_ONLY; chưa sửa phần này trong thay đổi UI.
Chưa có APK cài được: checkout thiếu NDK và keystore ký bản đang vận hành. Chưa kiểm tra trực quan
giao diện mới trên thiết bị hoặc emulator. Cầu nối `kido-commerce.js` hiện phục vụ tạo đơn/VietQR;
chưa xác minh API thực đơn hay tài khoản học sinh của căn tin.

Build phải tiếp tục đạt Java 7, minSdk 17, ký APK v1 và bộ kiểm thử protocol/cash hiện có. Việc cài
APK lên INBOX310, chạy nhận tiền thật hoặc điều khiển motor cần phê duyệt vận hành riêng; build cục bộ
không chứng minh hành vi trên máy thật.
