# Đặc tả Android Diagnostic UI

Giai đoạn 3 bổ sung inspector termios, serial ownership, counters, raw/parsed hardware capture, C/D, disconnect và hướng dẫn rollback trong trang Hardware. Các trang MOCK giữ dữ liệu fixture. [Luồng bảo trì giai đoạn 3](PHASE-3-HARDWARE-INTEGRATION.md)

Ứng dụng dự kiến chạy trên InHand INBOX310, Android 4.2.2/API 17 và ARMv7. Màn hình sử dụng chuỗi dữ liệu từ SDK và cùng bộ MOCK với simulator Windows. Giai đoạn 1 bàn giao đặc tả màn hình và dữ liệu mẫu để phát triển APK ở bước sau.

| Màn hình | Nội dung và thao tác | Dữ liệu giai đoạn 1 |
| --- | --- | --- |
| Serial Monitor | Danh sách TX/RX có timestamp, chiều truyền, ASCII/hex, thông tin decode và bộ đếm frame bị loại. Cho phép tạm dừng cuộn và xóa nội dung trên màn hình | Dùng buffer vòng. Fragment RX hiển thị riêng với frame đã decode. Toàn bộ dữ liệu gắn nhãn MOCK |
| Machine Info | Hiển thị ID, giờ bo, phiên bản bo, format chọn khay và nguồn của mỗi giá trị. Nút Refresh đọc lại | Fixture F và RX 31. Giá trị UART do người dùng cung cấp và bằng chứng tĩnh được hiển thị riêng |
| Slot Info | Bảng slot, giá, sức chứa, tồn, trạng thái vận hành và mã hàng. Hiển thị trạng thái đang nhận, hoàn tất hoặc chưa có dữ liệu | Fixture C và nhiều record RX 25. Giữ mã vận hành thô khi chưa biết ý nghĩa |
| Temperature | Hiển thị mẫu gần nhất, thời điểm nhận và các trường gốc. Refresh theo yêu cầu | Fixture D và RX 18. Trường nhiệt độ thật giữ dạng dữ liệu thô cho tới khi xác minh sơ đồ và đơn vị |
| Simulator Mode | Mặc định mở. Cho phép chọn legacy/modern và sáu kịch bản MOCK. Hiển thị chuỗi trạng thái và số frame A trong phiên | `simulationMode=true`. Kết quả `TIMEOUT` hoặc `UNKNOWN` kết thúc phiên hiện tại. Có thể bắt đầu một phiên MOCK độc lập |
| Hardware Mode | Hiển thị `/dev/ttymxc1`, 38400, thông tin UART đã xác nhận và trạng thái khóa. Màn hình hiển thị lý do nếu phiên chẩn đoán chưa có quyền sử dụng cổng riêng | `enableHardwareCommands=false`. Giai đoạn này dùng màn hình trạng thái, cổng đóng và các nút gửi bị vô hiệu hóa |

## Luồng triển khai của APK

1. Một Activity và các view Android chuẩn dùng SDK qua JAR. Xử lý parser và state machine tuần tự trên một worker thread. Dùng `SystemClock.elapsedRealtime()` cho timeout, và chuyển snapshot bất biến về UI thread. Core giữ nguyên khả năng chạy trên JVM.
2. Mock dùng cùng byte stream với CLI. Mỗi lần mở Simulator Mode tạo parser mới và hiển thị nhãn MOCK trên màn hình và bản ghi. Mọi sự kiện TX/RX đi qua lớp monitor trước khi hiển thị.
3. Hardware Mode ban đầu chỉ hiển thị trạng thái. Sau khi có kế hoạch bench và xác nhận UART, adapter phần cứng chỉ được mở khi có quyền sở hữu độc quyền đã được xác minh. Nếu APK gốc đang giữ cổng, ứng dụng chẩn đoán giữ khóa. Capture thụ động bên ngoài là cách kiểm thử trong khi APK gốc hoạt động.
4. Khi triển khai truy vấn chẩn đoán phần cứng ở giai đoạn được phép, giao diện chỉ cung cấp thao tác đã kiểm chứng. Không có ô gửi frame tùy ý hoặc nút phát motor trên Hardware Mode. Từ chối xuất trace chứa khóa, thông tin cấu hình nhạy cảm, số thẻ hoặc QR.

## Tiêu chí kiểm thử UI sau khi có APK

- Khởi động trên API 17 vào Simulator Mode. Hardware Mode ở trạng thái khóa và không giữ file descriptor UART.
- Dữ liệu MOCK thể hiện đủ danh sách khay, phiên bản và ID máy, nhiệt độ thô và TX/RX. Frame phân mảnh hoặc gộp vẫn hiện đúng một dòng decode cho mỗi frame.
- Có thể tái hiện thành công, thất bại, timeout và kết quả không xác định. Timeout hoặc mất kết nối không tạo thêm frame A.
- Đổi màn hình, xoay màn hình và quay lại ứng dụng không nhân đôi lệnh hoặc listener. Buffer monitor bị giới hạn khi chạy lâu.
