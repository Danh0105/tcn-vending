# TCN Universal 1.10.1 — bán hàng và căn tin số

Gói Android: `vn.tcn.vending.universal`, versionCode `13`, Android API 17 trở lên, ARMv7. APK: `build/tcn-universal-kiosk.apk`.

## Giao diện

- Tab **Mua hàng · QR / Tiền mặt**: chạm khay để chọn phương thức. QR dùng dịch vụ thanh toán TCN; tiền mặt do bo mạch thu tiền và xác nhận kết quả.
- Tab **Căn tin số**: đăng nhập thẻ, hiển thị tên/trường/số dư, thực đơn, thêm/sửa/xóa giỏ, thanh toán ví hoặc chờ trích nợ ngân hàng.
- Giữ số 0 đầu mã thẻ. Hỗ trợ đầu đọc nhập mã như bàn phím và kết thúc bằng Enter; không tự chuyển đổi hex/thập phân.
- Màn hình khách không hiển thị nhãn thử nghiệm hoặc dữ liệu mẫu. Chế độ xem trước không được mở trong bản kiosk.
- Có thể mở tab căn tin khi máy đang chờ nhận diện bo. Thanh toán vẫn yêu cầu đủ điều kiện về bo mạch, số dư và tồn kho.

## Cấu hình khi đưa máy vào sử dụng

Nhấn giữ **TCN**, đăng nhập PIN quản trị, chọn **Cấu hình QR và căn tin**:

1. Mã thiết bị phải trùng mã đăng ký tại dịch vụ QR.
2. Nhập khóa QR do dịch vụ cấp cho thiết bị. Để trống khi lưu sẽ giữ khóa hiện tại. Khóa được lưu trong vùng riêng của ứng dụng; không có khóa mặc định trong APK và Android backup đã tắt.
3. Ghép mỗi khay với mã sản phẩm tại dịch vụ QR và UUID sản phẩm tại Kido. Định dạng mỗi dòng: `số khay | mã QR | UUID Kido`. Một mã có thể để trống nếu khay không dùng phương thức đó. Không cho phép mã trùng giữa các khay.
4. Thời gian chờ thanh toán mặc định **120 giây**, có thể đặt **30–600 giây**. Đây là cấu hình phía máy, cần thống nhất với Kido khi nghiệm thu.

Máy dùng giá/khay/tồn kho đọc từ bo. Không dùng số tồn trong file danh mục đóng gói làm tồn kho bán được. Sau kết quả nhả hàng thành công, tồn hiển thị trên máy giảm một. Với căn tin, giới hạn lượng mua bằng số nhỏ hơn giữa tồn của chi nhánh và tồn khay.

QR chỉ sử dụng được khi dịch vụ TCN đã cấu hình ngân hàng, danh mục thiết bị và cho phép `/claim`. Máy kiểm tra giá tiền, sản phẩm, khay, số lượng và mã đơn trước khi giao hàng. Thiết bị chưa được cấp khóa/mã hàng sẽ thông báo QR chưa sẵn sàng và vẫn có lựa chọn tiền mặt.

## API và xác nhận thanh toán

Căn tin theo hợp đồng v1.0 ngày 28/12/2026 do người dùng cung cấp, base URL `https://be.kidocanteen.kidoedu.vn/api`:

- `POST /auth/login/student`, sau đó `DELETE /cart/me/clear`.
- Đọc danh mục tại `data.data`, phân trang danh mục 100 mục/trang; chỉ đưa lên màn hình các sản phẩm được ghép khay.
- `POST /cart/me/items`, `PUT /cart/me/items/:itemId`, `DELETE /cart/me/items/:itemId`; đọc lại `/cart/me` để lấy tổng tiền và đối chiếu sau lỗi kết nối. Không tự gửi lại thao tác cộng món.
- Trước thanh toán đọc lại giỏ chung của học sinh. Nếu giỏ đã thay đổi, yêu cầu xem lại; không tự thu số tiền mới.
- `POST /cart/me/complete` với `WALLET` và `TAKEAWAY` chỉ gửi một lần. Chỉ giao hàng khi `WAITING_FOR_PREPARATION` kèm `order.paymentStatus=PAID`, hoặc `/auto-debit/orders/:orderId` xác nhận `SUCCESS` đúng mã đơn và số tiền.
- Trích nợ `PENDING` được kiểm tra mỗi 3 giây. `FAILED`, chờ trả tiền tại quầy, hết thời gian, mất mạng hoặc thông tin không khớp đều không nhả hàng và hiển thị hướng dẫn gặp nhân viên.
- Token học sinh chỉ nằm trong bộ nhớ, xóa khi kết thúc phiên, gặp 401, chuyển khỏi tab, app ra nền hoặc không thao tác trong 2 phút. Không lưu mã thẻ, tên học sinh hoặc token trong nhật ký thanh toán.
- Chưa gọi đăng nhập gương mặt hay API báo kết quả nhả hàng tại mục 6 vì hợp đồng xác định các API đó chưa có.

QR dùng API đang có của `services/tcn-vending-pay`: tạo đơn với UUID `Idempotency-Key`, hiển thị ảnh QR do dịch vụ tạo, đọc trạng thái, nhận `PAID`, `/claim` một lần rồi mới giao hàng. Kết quả được gửi về `/delivered` hoặc `/review`; khi dừng chờ sẽ gọi `/cancel`.

## Nhả hàng và phục hồi

Một tiến trình giữ UART. Trước QR/căn tin, máy yêu cầu số dư tiền mặt bằng 0, tắt nhận tiền giấy/xu rồi đọc lại `O65`, `O66`, `G`. Khi đang chờ thanh toán, máy tiếp tục kiểm tra số dư. Tiền mặt và thao tác thanh toán khác bị khóa trong phiên này.

Từng lượt nhả hàng được ghi bền vững trước khi gửi chọn khay. Phản hồi khay và giá phải khớp mới gửi `A/16`, tối đa một lần cho mỗi lượt. Sai phản hồi, mất kết nối, lỗi lưu trữ hoặc hết thời gian chuyển sang đối soát; không tự gửi lại lệnh. Giỏ nhiều món được giao lần lượt và ghi kết quả riêng từng lượt.

Sau phiên, máy bật lại nhận tiền và đọc lại trạng thái trước khi cho mua tiếp. Nếu lệnh nhả bị gián đoạn, chờ ít nhất 60 giây trước bước này. Khởi động lại không phát lại đơn cũ; các lượt dang dở cần nhân viên kiểm tra.

**Lịch sử QR và căn tin** trong quản trị hiển thị mã đơn, trạng thái, tiền và kết quả từng khay, phục vụ đối soát và hoàn tiền thủ công. Cơ sở dữ liệu `payments.db` tách khỏi nhật ký tiền mặt hiện có. Kết quả giao hàng đã xác nhận nhưng gửi về dịch vụ thất bại vẫn được giữ trên máy.

## Build và kiểm tra mã nguồn

```powershell
$env:JAVA_HOME = 'F:\tcn-vending\build\jdk\jdk-17.0.21.1+2'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
powershell -NoProfile -ExecutionPolicy Bypass -File tools/test.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File apps/android-vending/passive/build.ps1 -Kiosk -SdkRoot F:\tcn-vending\build\sdk -BuildToolsVersion android-16
```

Kiểm thử JVM bao gồm chứng từ thanh toán, số tiền chuỗi thập phân, khóa nhận tiền, phản hồi sai khay/giá, kết quả trùng, giao nhiều món, mất kết nối, lỗi lưu trữ và hết thời gian. Build kiểm tra chữ ký APK cho Android API 17 và 25.

Theo yêu cầu, đợt này chỉ hoàn thiện mã nguồn và APK. Chưa cài máy, chưa gọi API bằng thẻ thật, chưa chuyển tiền hoặc chạy motor. Khi triển khai cần xác minh chứng chỉ HTTPS trên Android 4.2, định dạng đầu đọc thẻ, danh mục/khay thực tế, xác nhận ngân hàng và kết quả nhả hàng. Việc build thành công không thay thế các bước nghiệm thu đó.
