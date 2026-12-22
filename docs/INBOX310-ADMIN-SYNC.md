# Đồng bộ web quản lý và INBOX310

## Triển khai ngày 22/12/2026

Đã cài 0.3.12 trên inbox310-1, triển khai web và dịch vụ tcn-vending-sync
với DynamicUser. Kiểm tra HTTPS trả 401 khi chưa đăng nhập, đăng nhập thành công
qua API, dữ liệu khớp 2 sản phẩm và 17 giao dịch. Yêu cầu gửi lại đúng giá trị
hiện tại của khay 1 được ghi APPLIED trên Android và trên VPS. Chưa thử đổi giá
hoặc tồn kho thực tế. Thiết bị vẫn bật cash_maintenance.

Tài khoản web là admin. Quản trị viên VPS có thể đọc mật khẩu đã tạo tại
`/var/www/tcn-vending-sync/config/admin-password` bằng SSH. Không lưu mật khẩu
vào source hoặc file frontend. Bản APK 0.3.11 trước cập nhật được lưu ở
`build/inbox310-install-backup/vending-0.3.11.apk`.

## Luồng dữ liệu

Android 0.3.12 gửi snapshot sản phẩm, 1.000 giao dịch gần nhất, tổng số giao dịch,
doanh thu đã xác nhận (loại MOCK), cờ vận hành, firmware đã lưu và số dư bo nếu
có quan sát. Đồng bộ không mở UART, không tạo giao dịch và không kích hoạt motor.
Mất mạng không ngăn máy bán hàng dùng dữ liệu cục bộ.

HTTPS thiết bị dùng TLS 1.2 và chứng chỉ được tin cậy riêng trong app, cùng cơ chế
token thiết bị hiện có. Không bỏ qua kiểm tra chứng chỉ/hostname. Dịch vụ riêng
nghe cổng 8444; admin chỉ nghe loopback 8098 sau Nginx HTTPS của
`admin.vending.kidoedu.edu.vn`. Không thay đổi dịch vụ thanh toán hoặc web căn tin.

Backend chạy bằng DynamicUser của systemd. Chứng chỉ, khóa TLS, registry và mật
khẩu được truyền qua LoadCredential, lưu trạng thái bằng StateDirectory. Thay
token hoặc chứng chỉ nguồn cần restart riêng `tcn-vending-sync` để nạp lại.

## Sửa sản phẩm

Web gửi dữ liệu trước/sau để đối chiếu. Chỉ sửa sản phẩm đã tồn tại, gồm tên,
giá, số lượng và bật/tắt bán; ảnh cục bộ giữ nguyên. Server chặn sửa khi máy đã
offline 60 giây, khi cùng khay có lệnh đang chờ hoặc bản dữ liệu web đã cũ.
Yêu cầu hết hạn sau 10 phút. Máy chỉ áp dụng khi đang ở trạng thái rảnh, không
chọn món, không có QR/giao dịch và không có cảnh báo tắt nhận tiền chưa xác nhận.

Android cập nhật bằng điều kiện SQL so khớp các giá trị cũ, trong cùng transaction
với biên nhận có UUID. Retry cùng UUID không ghi lại và không trừ tồn lần nữa.
Web giữ dữ liệu máy đã báo, chỉ chuyển trạng thái APPLIED sau biên nhận từ máy.

## Giới hạn

- Không bật lại tiền mặt từ web; giữ cờ bảo trì hiện tại.
- Không đồng bộ ví học sinh hay đơn căn tin, không giả lập các chức năng đó.
- Chưa có tải ảnh/banner hoặc thêm/xóa sản phẩm từ màn hình web mới.
- Snapshot chứa tối đa 1.000 giao dịch gần nhất; tổng số và doanh thu lấy từ sổ
  tại máy. Timestamp giao dịch phản ánh đồng hồ thiết bị; lastSeen dùng giờ VPS.
- Heartbeat chứng minh ứng dụng có mạng, không chứng minh UART/bo đang phản hồi.

## Kiểm tra và triển khai

`node --test services/vending-sync/sync.test.js`: xác thực thiết bị/admin tách
biệt, Origin, retry/biên nhận, offline, hết hạn và xung đột dữ liệu.
Frontend `npm run build`; Android Java7/minSdk17/v1 signing.
`services/vending-sync/deploy.sh` là bản triển khai đầu tiên, kiểm tra thư mục đích
chưa tồn tại trước khi cài. Backup cấu hình Nginx nằm trong `config/` của service.
Nguồn frontend tích hợp được giữ tại `apps/vending-machine-admin/`.
