# Web admin lấy dữ liệu từ bo mạch chính

Nguồn web là `BOARD_UART`. INBOX310 chỉ giữ vai trò cầu nối UART/HTTPS. Giá đến từ
`BoardPrices` sau khi ghép đúng phản hồi O74/RX35 hoặc RX25; tồn và trạng thái khay
chỉ đến từ RX25. Số dư lấy từ phản hồi tiền/số dư hợp lệ. Không đọc ProductStore,
TransactionStore, catalog.txt hoặc nhập danh mục/lịch sử cũ của ứng dụng vào web.

`ReadProbe` vẫn là tiến trình duy nhất sở hữu cổng. `BoardSync` quan sát các frame
đã qua parser và gửi HTTPS ở luồng riêng mỗi 15 giây; nó không mở cổng, gửi lệnh
ghi giá, chọn khay, xuất hàng hay nhận/hoàn tiền. Dùng cấu hình và khóa thiết bị
hiện có, TLS 1.2 với chứng thư ghim sẵn; không đưa khóa vào mã nguồn.

## Dữ liệu và thời hạn

- Firmware, mã bo và số khay cần phản hồi nhận diện bo; khởi động cầu nối không tự
  tạo 49 khay mặc định. Thông tin nhận diện xung đột không được coi là trực tuyến.
- Giá hết hạn sau 60 giây. Tồn kho là quan sát RX25, không phải tồn suy ra bằng
  cách trừ sau khi bán. Tồn cũ hiển thị cùng thời điểm đọc và nhãn dữ liệu cũ.
- Kết nối cầu nối và phản hồi bo được theo dõi riêng. Heartbeat không làm mới
  thời gian quan sát bo. Thiếu dữ liệu là null, không đổi thành 0.
- Giao dịch bàn phím/tiền mặt được ghi từ `KeypadSales` trong phiên UART. Cơ sở
  dữ liệu riêng `board-observations.db` chỉ giữ các quan sát mới để gửi lại khi
  mất mạng. Không nhập lịch sử cũ, không coi là bộ đếm doanh thu trọn đời của bo.
  Luồng thanh toán QR/căn tin riêng chưa nằm trong thống kê này.
- Mỗi giao dịch có ID và revision. Máy chủ chống cộng trùng và không hạ trạng
  thái đã kết thúc khi nhận lại bản tin cũ. ACK chỉ xóa cờ pending đúng revision.
- Giá nguyên bản là đơn vị bo. Hệ số đổi sang đồng là cấu hình tại máy; giá trị
  giao dịch được lưu theo hệ số tại lúc quan sát. Không tự suy đoán hệ số.

## API

- `POST :8444/api/sync/board`: xác thực cùng registry thiết bị; nhận schemaVersion 1,
  source BOARD_UART, session/sequence, identity, tuổi quan sát, slots và sales.
- `GET /api/sync/boards`: cookie quản trị; chỉ trả quan sát bo. Thiết bị chỉ có
  dữ liệu legacy xuất hiện ở trạng thái WAITING và không có khay/doanh thu.
- Luồng `/api/sync/device` cũ vẫn giữ dữ liệu legacy riêng. Web mới không đọc nó.
- POST sửa sản phẩm cục bộ trả 409. Chỉnh giá tại máy để dùng luồng ghi/đọc lại
  hiện có; không hiển thị việc đổi SQLite là đã đổi trên bo.

## Cấu hình, kiểm thử, triển khai

Khóa đồng bộ đọc từ thiết lập khóa thiết bị hiện có hoặc file riêng ứng dụng
`files/board-device-token`. Khi chuyển từ ứng dụng cũ, quản trị viên có thể sao
chép khóa đã provision sang file này với đúng chủ sở hữu và quyền 0600. Không
ghi nội dung khóa ra log. Việc cấp khóa đồng bộ không tự cấu hình thanh toán QR.

Chạy `tools/test.ps1`, `node --test services/vending-sync/*.test.js`,
`npm test -- --run tests/board-view.test.ts` và `npm run build` tại app web.
Build APK với `apps/android-vending/passive/build.ps1 -Kiosk` và SDK/JDK hiện có.
`deploy-board.sh` thay service và static web, có backup trước và rollback khi lỗi;
không đổi firewall hoặc service thanh toán.

Kiểm tra trên máy thật: nguồn dữ liệu BOARD_UART, model chỉ là cầu nối; so sánh
giá/tồn/số dư với phản hồi bo. Cài APK, build thành công hoặc heartbeat lên VPS
không chứng minh bo có phản hồi. Không thử mua hàng chỉ để xác minh đồng bộ.
