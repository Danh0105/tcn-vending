# Đồng bộ giá INBOX310 .94

Áp dụng cho firmware 17111.8, 49 khay, Android API 17. Bản `vn.tcn.vending.pricesync` dùng chung mã giao diện và nhật ký với ứng dụng bán hàng bằng bàn phím. Mỗi gói có dữ liệu riêng. Bản này không tự khởi động cùng máy và không sửa cơ sở dữ liệu của app gốc.

## TCN Universal 1.9.1 tự mở trên INBOX310

Bản `-Kiosk` tạo `build/tcn-universal-kiosk.apk` với tên gói `vn.tcn.vending.universal`. Trong lần cài đầu, mở biểu tượng **TCN Universal** một lần để Android cho phép nhận `BOOT_COMPLETED`. Khi bật máy, ứng dụng mở thẳng màn hình **Chọn sản phẩm**. Cả biểu tượng và trình nhận sự kiện khởi động đều chỉ mở chế độ khách.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File apps/android-vending/passive/build.ps1 -Kiosk
```

Build dùng NDK r23c. Trên INBOX310, riêng bản kiosk cấu hình cổng Android `/dev/ttymxc1` ở 38400 8N1 sau khi mở độc quyền và đọc lại cấu hình trước khi gửi truy vấn nhận diện bo. Các bản kiểm tra chỉ đọc không cấu hình cổng.

Gói kiosk lưu dữ liệu riêng. Kiểm tra lịch sử giao dịch, PIN và hệ số tiền trước khi chuyển máy có dữ liệu từ PriceSync. Chỉ để một ứng dụng bán hàng sử dụng UART. Không chạy `tools/inbox94-prices.ps1` trong phiên kiosk vì script đó mở gói thử nghiệm và khởi động lại app gốc khi thoát.

## Nhật ký cửa từ TCN Universal 1.9

Mở **Quản trị máy → Cửa máy** để xem 100 sự kiện gần nhất trong 2.000 bản ghi lưu trên máy. Chỉ ghi khi TCN Universal đang đọc UART. Phiên ngoại tuyến chỉ xem dữ liệu đã lưu. Không nhập lại lịch sử từ app gốc.

Ứng dụng theo dõi riêng RX19 (O/C) và RX38 (15/1) vì chưa đối chiếu từng nguồn với cửa vật lý. Mỗi nguồn ghi lần mở và thời gian đến khi nhận tín hiệu đóng. Các bản tin lặp không đặt lại đồng hồ. Cảnh báo màu vàng xuất hiện nếu thiếu tín hiệu đóng sau 60 giây, phiên dừng trước khi thấy tín hiệu đóng hoặc mã RX19 không xác định. Ngưỡng 60 giây do ứng dụng quy định. Cần kiểm tra tại máy để xác định nguyên nhân.

## Quản trị TCN Universal từ bản 1.8

Để tạo PIN lần đầu hoặc xem báo cáo khi app gốc vẫn chạy, mở phiên ngoại tuyến từ máy tính đã kết nối ADB.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/inbox94-prices.ps1 -OfflineAdmin
```

Chọn **Tạo PIN quản trị**, nhập hai lần từ 6 đến 10 chữ số rồi lưu. Đổi PIN cần PIN hiện tại. Không có PIN mặc định. Chỉ mở phiên ADB khi có người quản lý tại máy vì lệnh quản trị ADB cấp quyền trực tiếp. Nhấn **Thoát** sau khi dùng.

Trong màn hình bán hàng TCN Universal, nhấn giữ chữ **TCN** góc trên bên phải rồi nhập PIN. Cần có số dư 0 vừa được bo xác nhận và không có giao dịch hoặc yêu cầu hoàn tiền đang chờ. Nhập sai 5 lần sẽ khóa 60 giây trong tiến trình hiện tại. Phiên quản trị tự đóng sau 2 phút không thao tác.

**Tổng quan** cộng các lượt bán thành công theo số tiền đã lưu tại thời điểm giao dịch. Các lượt chưa quy đổi và cần đối soát được đếm riêng. **Giao dịch** hiển thị tối đa 100 bản ghi mới nhất của gói PriceSync. Phiên ngoại tuyến không mở UART. **Giá khay** và **Cài hệ số tiền** chỉ có trong phiên kết nối bo.

## Mở phiên kết nối bo từ PowerShell tại thư mục dự án

Đảm bảo không có giao dịch đang diễn ra. Đưa app gốc đến màn hình đăng nhập quản trị LoginMenu. Giữ kết nối ADB trong phiên thử. Chọn một trong hai lệnh sau.

- Màn hình khách — `powershell -NoProfile -ExecutionPolicy Bypass -File tools/inbox94-prices.ps1`
- Quản lý giá — `powershell -NoProfile -ExecutionPolicy Bypass -File tools/inbox94-prices.ps1 -Admin`

Công cụ kiểm tra model, gói đã cài và màn hình hiện tại, tạm dừng app gốc và kiểm tra cổng. Nhấn Quay lại từ màn hình chính của PriceSync để kết thúc phiên và mở lại app gốc. Nếu ADB bị ngắt, kiểm tra ứng dụng đang chạy trước khi vận hành. Không để hai ứng dụng cùng dùng UART.

## Chọn sản phẩm trên màn hình khách

Chạm một khay còn hàng đã có giá từ bo. Kiểm tra số khay và số tiền trong hộp thoại. **Hủy** hoặc để hộp thoại tự đóng sau 20 giây để bỏ qua. **Xác nhận chọn** có thể dẫn đến giao dịch thật nếu bo nhận đủ tiền. Chỉ xác nhận một lần và không bấm thêm trên bàn phím.

PriceSync kiểm tra lại giá với O74 rồi gửi một lệnh chọn `|H|S|khay|` cho firmware 17111.8 nếu giá không thay đổi. App không gửi lệnh xuất A và không tự trừ số dư. Khi bo trả RX27, app theo dõi kết quả như khi chọn bằng bàn phím vật lý. Nếu chưa có xác nhận, kiểm tra trạng thái máy, hàng và số dư trước khi thao tác tiếp. App không tự gửi lại lựa chọn.

## Sửa giá

1. Chờ giá từ bo. Trong màn hình quản trị chạm khay cần sửa, kể cả khay hết hàng. Không dùng bàn phím bán hàng để chọn khay.
2. Nhập giá nguyên theo đơn vị bo, từ 1 đến 9999. Đây là giới hạn của bản thử. Với cấu hình hiện tại 5 đơn vị tương ứng khoảng 2.500 đ.
3. Chọn **Tiếp tục**, kiểm tra số khay và giá cũ, giá mới. **Ghi giá** gửi yêu cầu thay đổi một khay sau khi kiểm tra lại giá hiện hành.
4. Chờ thông báo **Đã xác minh giá**. Nếu thiếu xác nhận hoặc có lỗi, kiểm tra giá trên bo trước khi thực hiện thao tác khác. Không tự động gửi lại lệnh ghi.
5. Thoát khi hoàn tất. Sau 120 giây không tương tác với màn hình chính, giao diện quản trị chuyển sang màn hình khách.

## Giao thức và kiểm thử

- Trong PriceSync, giá trên màn hình khách và trong phần quản trị đến từ bo. Ứng dụng chỉ lấy tên, mã khay và tồn kho, trạng thái ban đầu từ danh mục. Giá chưa xác nhận, hết hạn sau 60 giây hoặc đang chờ đọc lại sau khi ghi sẽ tạm ẩn. Giá trong nhật ký giao dịch lấy từ bản tin giao dịch của bo.
- App nhận RX25 khi bo phát thông tin khay, đồng thời đọc O74 tuần tự sau khi mở cổng và sau mỗi khoảng nghỉ 12 giây kể từ cuối lượt trước. Khoảng cách tối thiểu sau phản hồi thông thường là 60 ms. App tạm hoãn truy vấn khi có giao dịch.
- Nếu quá 3 giây, app giữ nguyên số khay để đọc lại. Khoảng chờ tăng dần từ 3,5 đến 10 giây. Khi nhận lại bản tin số dư hoặc phản hồi trễ, app có thể thử sớm hơn sau 500 ms. Hai kết quả đọc lại liên tiếp phải khớp trước khi tiếp tục quét. RX25 có số khay vẫn được tiếp nhận. Nếu một khay liên tục im lặng, quá trình quét tuần tự sẽ phải đợi. Không đổi giá trong thời gian phục hồi.
- Nếu cổng lỗi, PriceSync thử mở lại khi màn hình đang hoạt động và app gốc đã đóng. Thời gian chờ tăng từ 2 tới 10 giây. Phiên mới bắt đầu bằng đọc giá. App không phát lại thao tác ghi trước đó.
- RX35 không kèm số khay. Mỗi lần chỉ chờ một phản hồi. Giá chưa đọc được hiển thị là **Chờ giá**. App kiểm tra lại giá cũ trước khi gửi P74 với khay đầu và cuối trùng nhau. Sau RX36 hoặc khi hết thời gian chờ xác nhận, app truy vấn O74 để xác định giá thực tế.
- Build bằng `powershell -NoProfile -ExecutionPolicy Bypass -File apps/android-vending/passive/build.ps1 -PriceSync`. Từ phiên bản 1.5, APK nằm tại `build/tcn-universal.apk`. Cờ `-UartReadOnly` vẫn tạo bản sử dụng O_RDONLY và kiểm tra thư viện không nhập hàm write. Xem [phạm vi tương thích](TCN-RK3399-COMPATIBILITY.md) trước khi nâng cấp.
- Ngày 24/12/2026, log tại `reports/hardware/inbox94/pricesync-read.log` và `pricesync-admin.log` ghi nhận cả hai màn hình đọc đủ 49 giá và số dư 10. Bộ đếm TX của hai lượt liên tiếp ở màn hình quản trị tăng từ 5800 lên 6673, đúng 873 byte của một lượt O74. Bộ kiểm thử `tools/test.ps1` mô phỏng luồng ghi và lỗi.

## Thử hai chiều trên PriceSync ngày 24/12/2026

- Phiên 9706, giờ INBOX310. Lúc 12:10:44, lần kiểm tra trước khi ghi hết hạn. App báo chưa ghi, tạm ẩn giá và đọc lại được 5 lúc 12:11:02. Giá trị -1 trong log chỉ trạng thái chờ đọc.
- Sau khi xác nhận lại bằng giao diện quản trị, app gửi một lệnh ghi cho khay 03 lúc 12:11:33.586. Bo xác nhận và app đọc lại 6 lúc 12:11:33.946. Giao diện hiện 6 đơn vị, tương đương khoảng 3.000 đ. Xem `reports/hardware/inbox94/price-step4.log` và `price-step4-six.txt`.
- Người vận hành xác nhận bàn phím hiển thị 6 rồi đổi riêng khay 03 về 5. Ứng dụng tạm ẩn giá khay 03 lúc 12:13:09.596 do quá hạn và tự nhận lại 5 lúc 12:13:51.316. Khoảng 42 giây này tính từ lúc hết hạn đọc, chưa biết chính xác thời điểm người vận hành lưu. Màn hình khách hiện 5 đơn vị, khoảng 2.500 đ, số dư 10. Xem `price-step4-screen.txt`. Giá gần nhất của cả 49 khay là 5. Phiên chỉ có một lệnh ghi từ app. Đã mở lại app gốc sau khi kết thúc.

## Đo sau tối ưu ngày 24/12/2026

Phiên 10966 trên máy .94 hoàn thành ba lượt, mỗi lượt đủ 49 giá. Lượt đầu mất 6,84 giây từ khi mở cổng, trong đó thời gian từ phản hồi khay 01 đến khay 49 là 4,21 giây. Lượt thứ ba kết thúc sau lượt thứ hai 16 giây, đã gồm 12 giây nghỉ.

Khay 05 mất phản hồi lúc 12:18:51.226. Bo báo số dư trở lại lúc 12:19:00.246. App khôi phục giá lúc 12:19:01.506, sau 10,28 giây kể từ lần hết hạn đầu tiên. Đây là số đo của một lần mất phản hồi tự nhiên. Không ngắt dây hoặc thay đổi giá thật trong lần đo này. Số dư 10, giá gần nhất của 49 khay đều là 5. Xem `reports/hardware/inbox94/pricesync-step5-10966.log` và `price-step5-screen.txt`.
