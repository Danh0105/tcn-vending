# Kiểm tra tiền trả lại trên INBOX310 ngày 25/12/2026

Máy 192.168.1.94, firmware 17111.8. Màn hình thử vn.tcn.vending.uartread chỉ đọc. Truy vấn G từ ADB kiểm tra số dư. Không gửi lệnh xuất hàng, xóa số dư hoặc chi tiền từ ADB. Giờ trong bảng lấy theo đồng hồ máy.

| Giờ | Dữ liệu quan sát |
|---|---|
| 10:29:53 | RX5 xác nhận số dư 0 |
| 10:30:58 và 10:31:12 | RX2 báo 5 rồi 10. Người vận hành nạp hai tờ 5.000đ |
| 10:32:55 | Bàn phím phát RX20, số dư 10 |
| 10:33:05 | RX4 báo trả tiền giấy, RX38 xác nhận số dư 0. Người vận hành nhận đủ hai tờ 5.000đ |
| 10:34:27 và 10:34:32 | RX2 báo 5 rồi 10 |
| 10:34:36–10:34:39 | RX27 khay 03 giá 5, RX38/20, RX28 rồi RX6 báo thành công. Số dư giảm từ 10 xuống 5 |
| 10:35:12 và 10:35:58 | RX5 xác nhận vẫn dư 5 sau khoảng 34 và 80 giây. Chưa thấy RX3 hoặc RX4 sau khi mua |
| 10:36:45 | RX38 vẫn báo số dư 5 |
| 10:37:05.952 | RX4 báo trả tiền giấy, số dư về 0 sau 147,05 giây tính từ RX6. Người vận hành xác nhận nhận một tờ 5.000đ sau khi bấm Cancel. Khoảng này gồm thời gian chờ trước khi bấm Cancel |
| 10:37:06 và 10:38:02 | RX38 và truy vấn RX5 đều xác nhận số dư 0 |

Người vận hành xác nhận đã nạp tổng cộng 10.000đ, nhận hàng khay 03 giá 5.000đ và máy giữ 5.000đ cho đến khi bấm Cancel. Cả hoàn tiền trước mua và trả phần dư sau mua bằng Cancel đều hoạt động. Không quan sát thấy tự thối trước khi bấm Cancel. Chưa thử chi tiền bằng lệnh từ Android.

Phiên này dùng 1.000đ mỗi đơn vị theo mệnh giá nạp thực tế. Phần quy đổi 500đ của màn hình thử cũ không còn đúng. Không dùng số tiền quy đổi ở nhật ký thử cũ để đối soát. Dữ liệu gốc tại `reports/hardware/inbox94/change-1225.log`.

## Thử Cancel trên Android trước khi mua

Ứng dụng riêng `vn.tcn.vending.cancelprobe` chỉ cho thử một lần. Lệnh `H|K|11` tương ứng với `reqSelectCancel()` trong giao thức Common. Không gửi lệnh xóa tiền, đặt giá hoặc chọn khay.

| Giờ máy | Quan sát |
|---|---|
| 10:44:09 | RX5 xác nhận số dư 0 |
| 10:45:13 | RX2 báo nhận 5, RX38 xác nhận dư 5 |
| 10:45:17.452 | Sau thao tác chạm, RX5 xác nhận lại dư 5 |
| 10:45:17.782 | Android gửi một lần `H|K|11`. Bo phản hồi RX38 loại 1 rồi loại 5, chưa trừ tiền |
| 10:45:35.872 | Sau 18,09 giây, RX4 báo trả 5 và dư 0. Không thấy RX20 giữa lệnh và RX4 |
| 10:45:36.962 | Sau RX38, truy vấn G nhận RX5 xác nhận dư 0 |

Người vận hành xác nhận đã nhận 5.000đ và số dư về 0 sau khi chạm nút trên Android. Lúc 10:46:03 có RX2 mới báo nhận 5, RX38 xác nhận dư 5. Nút thử vẫn khóa. Bản thử ban đầu giữ thông báo của lần trả trước khi số dư thay đổi. Mã nguồn đã sửa để dừng hiển thị kết quả cũ khi có số dư mới.

Lúc 10:47:52.632, phím vật lý phát RX20 mã 11. Bo trả cùng chuỗi RX38 loại 1 rồi loại 5 như lần chạm trên Android. RX4 lúc 10:47:57.112 báo trả 5, RX38 xác nhận dư 0. Người vận hành nhận đủ 5.000đ. Ứng dụng thử đã đóng, cổng UART đã được giải phóng.

Nhật ký tại `reports/hardware/inbox94/cancel-android-1225.log`. Lần thử này chưa kiểm tra lệnh Android với tiền dư sau mua hoặc trên máy khác.
