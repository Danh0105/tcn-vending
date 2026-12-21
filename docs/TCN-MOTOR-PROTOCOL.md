# Điều khiển motor · TCN Common

INBOX310 và TCN161114 đã trao đổi Common trên `/dev/ttymxc1` ở 38400/8N1, noncanonical, không flow control. `P|96` dưới đây được xác nhận từ mã stock. Phản hồi của lệnh này và chuyển động motor trên bo còn chờ lần chạy đã duyệt.

| Thao tác | Payload ASCII | Bằng chứng |
| --- | --- | --- |
| Motor Test riêng | `\|P\|96\|slot\|` | `CommunicationCommon.reqWriteTestMotor`, dòng 2854–2863, nhận mã khay logic. Ví dụ khay 17 là `$$$\|P\|96\|17\|791%%%`. |
| Chọn khay Common | `\|H\|slot\|` hoặc `\|H\|S\|slot\|` | `reqSelectGoods` và hai builder, dòng 727–741, 777–785. RX 27 trả mã khay và giá. |
| Xuất từ xa | `\|A\|price\|slot\|16\|\|` | `shipWithRemout` và `shipCmdRemout`, dòng 476–533. Stock chờ RX 27 trùng khay khi chưa có lựa chọn hiện hành. |
| Xuất quà trên firmware cũ | `\|A\|price\|slot\|15\|\|` | `shipWithGifts` và `shipCmdGifts`, dòng 436–473. Test stock cũ dùng giá logic của `Coil_info`. |

Checksum là tổng byte ASCII của toàn bộ payload, gồm các dấu pipe. Frame giữ tiền tố `$$$` và hậu tố `%%%`. Common chấp nhận giá có chữ số với tối đa hai chữ số thập phân theo `isValidPrice` và `Utility.isContainDeciPoint`. Đơn vị tiền trên firmware đích chưa được xác minh. Lệnh P/96 không mang giá, phương thức thanh toán hoặc ID giao dịch.

## Đường gọi stock

- `TcnVendIF.reqWriteDataShipTest` định tuyến Common tới `HandlerThreadVend.reqWriteDataShipTest` (623–628). Message nội bộ 63 gọi `OnWriteDataShipTest` (1017–1027, 2821). Firmware ở nhánh `isVersionMoreThan22()` gửi P/96 trực tiếp. Firmware Common có chuỗi chuẩn hóa bắt đầu `16055` và giá trị `<= 1605522` đi theo nhánh xuất quà. `HandlerThreadVend` đọc phiên bản từ RX 31 và lưu `info_config/Version` qua `TcnShareUseData` (675–686). Firmware `17111.8` của thiết bị qua nhánh P/96 theo logic stock.
- `VendControl.reqShipTest` và `VendProtoControl.reqShipTest` là đường driver nhiều bo. `VendProtoControl.reqWriteDataShipTest` lấy `getAddrSlotNo()` và `getBoardGrpNo()`, rồi chọn DriveControl, Lattice hoặc Lifter theo board type 5, 6 hoặc 7. `DriveControl.shipTest` (574–590) dùng driver binary, có kiểm tra busy, tham số cảm biến và thời hạn 5000 ms của driver. Common P/96 không có trường địa chỉ driver. Ánh xạ motor vật lý từ mã khay Common vẫn `UNKNOWN`.
- `TcnVendIF.reqSelectGoods` chọn Handler Common hoặc `VendControl` theo data type. `reqShip` ở các lớp controller chuyển yêu cầu xuất và mode thanh toán theo nhánh tương ứng. `HandlerThreadVend.OnShipSuccess` và `OnShipFailure` cập nhật hoặc thông báo kết quả cấp ứng dụng. Source cũng có thể tạo message lỗi nội bộ, vì vậy các callback này không đủ để chứng minh có frame RX thật.

## RX, kết quả và điều kiện khóa

| Bằng chứng | Diễn giải |
| --- | --- |
| RX 36, trường đầu 96 | `commondAnalyse` dispatch `what=36`; `HandlerThreadVend` xử lý `arg1=96` để kết thúc hoặc tiến tới khay sau trong test stock. Xác nhận nhánh giao thức, chưa xác nhận chuyển động hoặc rơi hàng. Diagnostic thực hiện tối đa một khay và chờ quan sát trực tiếp. |
| RX 10 hoặc 16 | Nhánh kết quả bán hàng: giá, khay và trạng thái. Stock dùng trạng thái `1` cho thành công, còn nhánh khác báo thất bại. Chỉ dùng trong flow bán hàng, không suy ra kết quả P/96. |
| RX 25 và RX 33 | RX 25 chứa mã khay và work status; chọn test với status `0`. Stock dùng `255` cho một số khay bị vô hiệu. RX 33 chứa khay và mã lỗi, được ghi khi khớp khay thử. Ý nghĩa chi tiết các mã lỗi chưa xác định. |
| Cảm biến rơi | Stock có lệnh cấu hình cảm biến tổng và theo khay. Chưa xác định được một trường phản hồi P/96 báo rơi hàng. Giá trị UI giữ `UNKNOWN` cho tới khi có bằng chứng mới. |
| RX 20/25/38 | Có thể đến chủ động. Các mã này không xác nhận chuyển động hoặc kết quả bán hàng. |

`protocolAnalyse` tách frame theo marker rồi chuyển `commondAnalyse`. Diagnostic kiểm checksum trước dispatch. Common không có transaction ID cho RX 36/96, nên chỉ liên hệ ACK trong một phiên một lệnh có timestamp. Ứng dụng đặt cửa sổ theo dõi 15 giây. Thời hạn nội tại của firmware Common vẫn `UNKNOWN`; timeout của binary driver không áp dụng cho P/96.

Firmware cũ, khay không có trong inventory, fault/work status khác 0, mất lease hoặc sai `termios` đều chặn lệnh test trong Diagnostic. Source Common có `H|K|11|` cho hủy chọn. Chưa tìm thấy lệnh dừng motor đang chạy được xác nhận trên TCN161114. Đóng UART chỉ kết thúc I/O phía Diagnostic.
