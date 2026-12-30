# Thẻ trả sau KIDO · Universal 1.13.0

## Thử đầu đọc tại máy

Mở **KIDO · Thử thẻ** khi máy không có khách mua hàng. Màn hình tự nhận khi cắm lại đầu đọc. Quẹt thẻ nội bộ khi thấy “IC Reader đã kết nối”. Mỗi lần đọc hợp lệ sẽ hiện ba ký tự cuối, độ dài mã và tăng bộ đếm. Bấm **Quay lại máy bán hàng** để kết thúc. Bài thử chỉ kiểm tra đầu đọc USB và định dạng mã, không kiểm tra tài khoản, hạn mức hay giao hàng.

Ứng dụng thử dùng chung CardReader.java với kiosk. Build bằng `apps/android-vending/passive/build.ps1 -ReaderTest` với cùng SDK và build tools của kiosk. APK riêng `build/kido-reader-test.apk` không yêu cầu quyền mạng và không chứa mã điều khiển bo.

## Đăng ký và sử dụng

Trên web admin, mở **Thẻ trả sau & thu nợ**. Quẹt thẻ vào ô mã bằng đầu đọc trên máy tính hoặc nhập mã nội bộ gồm 4–32 chữ số hoặc chữ cái Latin, giữ nguyên số 0 đầu. Mã không phân biệt hoa thường. Nhập chủ thẻ và hạn mức bằng đồng. Hệ thống lưu dấu băm và ba ký tự cuối. Mã thẻ là định danh, không phải bằng chứng xác thực chủ thẻ. Chỉ dùng thẻ nội bộ.

Tại máy, chọn sản phẩm, bấm **Thẻ trả sau**, quẹt trong 20 giây. Đầu đọc USB Android có tên IC Reader IC Reader, kết thúc mã bằng Enter hoặc Tab. Quẹt ở Căn tin số vẫn theo phiên học sinh. Luồng ghi nợ độc lập với ví học sinh.

Máy cần số dư tiền mặt bằng 0 và bo sẵn sàng. Máy chủ cần dữ liệu bo và giá trong vòng 60 giây, giá khớp, có tồn, thẻ hoạt động và đủ hạn mức. Cần nhận xác nhận giữ hạn mức qua mạng trước khi giao. Mỗi thẻ chỉ giữ một đơn trên toàn hệ thống. Kết quả DELIVERED từ công việc xuất hàng trong payments.db mới làm tăng dư nợ. Khi gửi kết quả lỗi, BoardSync sẽ thử lại theo mã giao dịch. Không gửi lại lệnh xuất hàng.

Nếu chưa biết hàng đã ra hay chưa, kiểm tra mã giao dịch trong nhật ký máy và đối chiếu hàng thực tế. Chỉ gỡ giữ sau ít nhất ba phút khi xác nhận không giao hàng. Đơn giữ chưa có kết quả không được tính là nợ. Khi máy đang mất mạng, không gỡ giữ trước khi đối chiếu. Nếu có bằng chứng giao hàng nhưng máy chưa gửi kết quả, khôi phục kết nối và kiểm tra lại. Không có chức năng tự nhập nợ thủ công.

Sau khi thực nhận tiền, nhập số tiền và xác nhận **Thu nợ**. Có thể thu từng phần. Bấm tên chủ thẻ để lọc lịch sử. Khóa thẻ ngăn mua mới, vẫn cho thu tiền.

Dịch vụ dùng tài khoản admin hiện có cho /api/sync/cards và khóa thiết bị trên cổng 8444 cho /api/sync/card. Dữ liệu credit nằm trong sync.json và dùng chung giữa các máy. Giữ bản sao lưu sổ khi cập nhật. Không khôi phục bản cũ của sổ đè lên khoản nợ mới.
