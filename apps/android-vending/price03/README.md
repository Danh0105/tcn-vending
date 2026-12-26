# Kiểm tra giá khay 03 trên INBOX310

Đây là công cụ bảo trì riêng cho máy 192.168.1.94, firmware 17111.8, Android API 17. App bán hàng chỉ đọc vẫn tách biệt. Build bằng `apps/android-vending/passive/build.ps1 -Price03`.

Khi chạy mặc định, dịch vụ chỉ truy vấn giá. Dịch vụ yêu cầu quyền Android DUMP. Chỉ một ứng dụng được giữ cổng /dev/ttymxc1. Công cụ kiểm tra cấu hình 38400 8N1 và không thay đổi cấu hình cổng.

## Kết quả ngày 24/12/2026

- Người vận hành đổi giá khay 03 từ 5 lên 6 bằng bàn phím. App chỉ đọc nhận RX25 với giá 6.
- Lệnh C không trả về bảng giá trong 12 giây. Công cụ dùng O74 tuần tự vì RX35 không chứa số khay. Khay 03 được đọc ở đầu và cuối mỗi lượt để đối chiếu.
- Lúc 11:54:50 theo giờ máy, công cụ gửi một lần `|P|74|3|3|5|`. Bo trả `|36|74|` sau 30 ms. RX35 trả giá 5 ở cả hai lần đọc khay 03 sau đó. Người vận hành xác nhận bàn phím hiển thị 5. Giá 48 khay khác giữ nguyên.
- App gốc đã mở lại và nhận số dư 10. Không thử bán hàng hoặc khởi động lại bo.

## Giới hạn

Cờ ghi chỉ dùng cho lần thử này. Công cụ lưu dấu trước khi gửi và không tự gửi lại. Không xóa dữ liệu ứng dụng để thử lại. Dấu này thuộc bản cài ứng dụng, không nằm trong bộ nhớ bo. Kết quả VERIFIED so sánh hai bảng giá. Phản hồi xác nhận ghi được kiểm tra riêng trong log.

Log trong `reports/hardware/inbox94/price03-checked.txt` gồm cả các phiên trước. Lọc PID 8816 để xem phiên thành công.
