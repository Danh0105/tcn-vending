# Kiến trúc Cash Payment

## Đường quan sát thiết bị

`NativeSerialTransport` và `VendController` vẫn có một luồng sở hữu UART. Sau checksum, `CashPaymentAdapter.decode` nhận bản sao `Response` trong vòng đợi vend. Giao diện khách hiển thị số dư tuyệt đối bo báo nếu nhận được. Đường đọc hiện chỉ hoạt động trong cửa sổ chờ phản hồi của Vend Engine, giữ nguyên hành vi flush UART của luồng vend cũ. Chưa dùng giá trị này để ghi nhận một tờ tiền, mở giao dịch hoặc cấp quyền xuất hàng.

Để bật vận hành thật cần service sở hữu đường đọc liên tục, nguồn sự kiện có ID ổn định qua replay/restart hoặc cơ chế đối soát tương đương, xác nhận chuyển trạng thái stack và giá trị VND, cùng giao thức ủy quyền xuất hàng tiền mặt đã thử. Hai cửa sổ xử lý phải cùng tuân theo một quyền sở hữu UART. Kết quả chưa rõ sau khi gửi lệnh phải đi đối soát, giữ nguyên trạng thái thiếu xác nhận.

## Sổ mô phỏng

- Node API hiện tại lưu riêng sổ tiền mặt theo mã máy. Mỗi máy có tối đa một giao dịch hoạt động, một tờ đang giữ, lịch sử giao dịch và lịch sử chốt ca.
- `escrow` ghi nhận một tờ đang giữ. `stack` tăng tổng tiền vào hộp. `reject` kết thúc tờ đang giữ với số thu bằng 0. Giá và mệnh giá dùng số nguyên VND; chỉ chấp nhận mức nạp đúng giá, không triển khai trả tiền thừa.
- `reserve` ghi trạng thái `VENDING` trước khi chạy `VendSession` với `MockSerialTransport` trên Android Customer. `result SUCCESS` hoàn tất bán hàng; kết quả khác hoặc lần chạy gián đoạn cần đối soát. Android không tự gửi lại lượt xuất sau khi tiến trình khởi động lại.
- `operationId` được lưu cùng nội dung thao tác và cùng lần ghi sổ. Lặp lại nội dung với cùng ID không thực hiện lần hai. `noteId` bảo vệ ghi nhận tờ đã stack ngay cả khi thao tác đến dưới ID khác. Cùng ID nhưng khác nội dung bị từ chối.
- Chốt ca ghi điểm kết thúc, tiền vào hộp trong ca, doanh thu hoàn tất, số kiểm đếm và chênh lệch. Sổ trước đó được giữ để đối soát. Chốt ca thay đổi sổ mô phỏng tại backend.

## Giao diện và vận hành

`GET /api/devices/:id/cash` đọc ca, giao dịch hiện tại và 50 mục lịch sử mỗi loại. `POST /api/devices/:id/cash/actions` thực hiện thao tác có khóa idempotency. Cả hai dùng bearer token hiện có. API chỉ bật với `TCN_CASH_SIMULATION=1`; dùng backend/token riêng cho thử nghiệm. Vai trò khách và quản trị trong triển khai thật cần phân quyền riêng. Android Customer và Android Admin nhập thông tin máy chủ thử nghiệm. Web Admin dùng kết nối hiện có.

Backend Node một tiến trình tuần tự hóa phần đọc/sửa/ghi, ghi và flush file tạm rồi rename. Tệp tiền mặt sai định dạng sẽ trả lỗi thay vì khởi tạo lại. Giữ các khóa đã xử lý trong toàn bộ tuổi thọ sổ. Nhiều tiến trình ghi, đồng bộ offline và khôi phục sau mất điện host cần kho giao dịch riêng trước khi vận hành tiền thật.
