# Giai đoạn 5 — Điều khiển từ xa qua VPS và xuất hàng thật

Mục tiêu: cho INBOX310 nhận lệnh "xuất khay N" từ một VPS công khai và chạy đúng luồng bán thật
(`|A|price|slot|16||`, không qua nhánh bảo trì `P/96`), không có bước thanh toán, giống hệt luồng
chạm tại máy. Giai đoạn này build trên nền Vend Engine đã `HARDWARE_VERIFIED` ở
[Giai đoạn 4](PHASE-4-MOTOR-CONTROL.md).

## Đã xây

- **API hàng chờ lệnh trên VPS** (`apps/admin-web/server.js`, chạy dưới `tcn-vending-api.service`,
  cổng `8097`, người dùng hệ thống riêng `tcn-vending`, thư mục `/opt/tcn-vending`): hàng chờ lệnh
  vend theo thiết bị, lưu trong `data.json` (ghi tạm + rename nguyên tử), xác thực bearer token so
  sánh bằng `crypto.timingSafeEqual`. Route chính: `POST /api/devices/:id/vend` (enqueue),
  `GET /api/devices/:id/next` (dequeue oldest pending), `POST /api/devices/:id/commands/:cmd/result`
  (báo kết quả), `GET /api/devices/:id` (trạng thái/lịch sử đầy đủ), `GET /` (trang web, không cần
  token). Đã kiểm end-to-end cả từ VPS (loopback) và từ Internet công khai: enqueue → dispatch →
  report kết quả đúng thứ tự, và từ chối đúng khi token sai/thiếu.
- **`RemoteVendPoller`/`RemoteConfig`** trong `apps/android-vending`: poll VPS mỗi 4000ms bằng
  `HttpURLConnection`/`org.json` (không thêm dependency ngoài), không chạy khi đang bận
  (`SlotVendor.isBusy()`), và khi có lệnh thì gọi đúng `VendController.vend()` — cùng engine với
  lượt chạm tại máy. `VendingActivity` triển khai `SlotVendor`, dùng cờ `vending`
  (`volatile boolean`) để chặn dequeue lệnh mới khi đang có một lượt chạy (xem C-13 trong
  [FUNCTIONAL-PARITY-MATRIX.md](FUNCTIONAL-PARITY-MATRIX.md)).
- **Sửa lỗi backlog UART mới phát hiện trong giai đoạn này**: `VendController` giữ UART mở liên tục
  qua nhiều lượt vend (không đóng giữa các lần). Khi đường truyền rỗi và không ai gọi `read()`, các
  broadcast `MACHINE_STATE(38)` tự phát của bo tích tụ trong buffer kernel của TTY. Lượt đọc kế tiếp
  đổ nguyên backlog này ra trong vài chục ms, khiến `VendSession` nhận liên tiếp nhiều tín hiệu hủy
  chọn giả trong một phiên thật, báo `UNKNOWN` hoặc `TIMEOUT` dù không có vấn đề ở chính lượt đó.
  Sửa bằng `nativeFlushInput()` (`tcflush(fd, TCIFLUSH)`), gọi vô điều kiện ở đầu mỗi `runVend()`
  (`apps/android-vending/.../VendController.java`, `transport/NativeSerialTransport.java`,
  `src/main/c/serial_jni.c`), thay cho `passiveListen()` một lần cũ.
- **Trang web điều khiển từ xa** (`apps/admin-web/public/index.html`): đăng nhập theo Device ID +
  Token (lưu `sessionStorage`, xác thực qua `GET /api/devices/:id`), lưới khay 17–45, lịch sử 15
  lệnh gần nhất theo thời gian thực (poll 3000ms). Phục vụ qua chính `tcn-vending-api.service` đã
  có — không thêm cổng/service mới trên VPS, không ảnh hưởng các dịch vụ khác (Kido/nginx/PM2).

## Kết quả kiểm thử

Sau khi vá lỗi backlog UART, chạy lại một lượt xuất hàng thật cho khay 17 qua đúng luồng bán thật
qua VPS, commandId `6b99d924-247e-444c-9d3a-d1d6379dd087`. Theo log logcat và trạng thái VPS thu
được trong phiên làm việc đó (xem [reports/phase-5-test-results.txt](../reports/phase-5-test-results.txt)):

1. `SELECTED(27)` — bo xác nhận đã chọn khay 17 kèm giá.
2. `remoteVend` ghi lệnh xuất (`A|price|17|16||`) lên UART.
3. Một frame trung gian loại `37`.
4. `MACHINE_STATE(38)` — bo báo cập nhật trạng thái máy.
5. Frame kết quả `RX kind 10`, `status=1` — theo [TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md#bảng-phản-hồi-và-sự-kiện-rx),
   đây là nhánh kết quả bán hàng, `status="1"` là thành công.
6. VPS ghi nhận lệnh ở trạng thái `SUCCESS`.

Đây là xác nhận ở **tầng giao thức**: bo báo đã xử lý lệnh xuất thành công. Đây **không tự động là**
xác nhận hàng đã thực sự rơi vào khay nhận — xem khoảng trống C-08 (cảm biến hàng rơi, vẫn
`UNKNOWN`) trong ma trận chức năng.

Sau lượt test có kiểm soát này, người vận hành đã tự dùng trang web để thử thêm các khay 17, 45, 19
trong quá trình dùng thực tế — đa số `SUCCESS`, một lượt báo `UNKNOWN` và retry ngay sau đó thành
công. Đây là bằng chứng bổ sung không chính thức (không phải một lượt test có kiểm soát riêng) cho
thấy bản vá flush và trang web hoạt động ổn định, nhưng không thay thế một lượt xác nhận hàng rơi
có quan sát trực tiếp.

## Còn mở

- **Xác nhận vật lý hàng rơi vào khay nhận** cho lượt test khay 17 (commandId
  `6b99d924-247e-444c-9d3a-d1d6379dd087`) nói riêng, và cho luồng xuất từ xa nói chung — vẫn đang
  chờ người vận hành xác nhận trực tiếp bằng mắt. Đây chính là khoảng trống của C-03/H-07 trong
  [FUNCTIONAL-PARITY-MATRIX.md](FUNCTIONAL-PARITY-MATRIX.md): cập nhật hai mục đó (và mục này) khi
  có xác nhận.
- B-06 (ánh xạ motor vật lý từ mã khay Common) và C-08 (cảm biến hàng rơi) vẫn `UNKNOWN` — cho tới
  khi có bằng chứng riêng, mọi xác nhận "đã bán hàng thành công" vẫn phải dựa vào người vận hành
  nhìn trực tiếp, không thể tự động hoá hoàn toàn.
