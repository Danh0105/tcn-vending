# Common Cash Protocol trên TCN161114

Android Customer dùng JNI `libtcn_vend_serial.so` cho bán hàng và inventory. TCN Diagnostic `0.4.3` dùng `libtcn_serial.so` và giữ độc quyền UART khi được cấp quyền truy vấn tiền mặt. Android Admin có thể mở Diagnostic hoặc xem sổ CASH TEST trên backend. Sơ đồ CBA9 vẫn cần xác minh tại máy.

## Truy vấn đọc

`CommunicationCommon.reqPayInfo` dựng `|B|`. `reqBalanceInfo` dựng `|G|`. Nhóm `reqReadBillEscrowEnable`, `reqReadLowChangeDisableBill`, `reqReadPayCommunicationError`, `reqReadPayErrorCode`, `reqReadBillTypeEnable`, `reqReadMaxAcceptMoney` và `reqReadNotMDBBillFaceValue` dựng `|O|id|`. Lệnh đổi giá trị tương ứng đi qua họ P. Java và JNI tự tính checksum bằng tổng ký tự ASCII của payload, biểu diễn thập phân giữa payload và `%%%`.

| Nhóm RX | Giải mã | Mức bằng chứng |
| --- | --- | --- |
| 1, 2 | `[mệnh giá báo nhận, số dư tuyệt đối]`. Giá trị hợp lệ được giữ chính xác. Đặt cờ cần đối soát. | `SOURCE_CONFIRMED` · `TEST_VERIFIED` |
| 3, 4 | Hai trường đầu là mệnh giá báo trả và số dư tuyệt đối. Stock đọc `money[2]` và `money[3]` trong `OnChangeInCoins` và `OnChangeInPaperMoney`. | `SOURCE_CONFIRMED` |
| 5 | `[số dư tuyệt đối]`. Chỉ frame có đúng hình dạng mới được dùng. RX5 hợp lệ trong cửa sổ G là phản hồi ứng viên. | `SOURCE_CONFIRMED` · `MOCK_VERIFIED` |
| 22 | `[22, trường gốc, decimal, scale, amount, production, danh sách mệnh giá…]`. Giữ toàn bộ các trường, gồm trường gốc chưa gán nghĩa và phần mở rộng. Không lặp lỗi stock ghi nhiều mục vào chung một setter. | `SOURCE_CONFIRMED` · `MOCK_VERIFIED` |
| 23 | `[23, decimal, scale, amount, production, danh sách xu…]`. | `SOURCE_CONFIRMED` · `MOCK_VERIFIED` |
| 29 | Stock chuyển trường đầu thành integer trong `commondAnalyse` và truyền nguyên mảng tới handler. Sổ giữ trường thô và đánh dấu cần đối soát. | `SOURCE_CONFIRMED` cho bố cục đầu frame. Ý nghĩa từng trạng thái và hành động vật lý chưa xác minh. |
| 35 | `[35, menu id, value, …]` ở nhánh batch modify. Chỉ ID trùng O đang chờ mới là ứng viên phản hồi. Bỏ qua khung legacy chỉ có value khi ghép truy vấn. | `SOURCE_CONFIRMED` cho bố cục có ID và nghĩa ID 3/28. Các ID còn lại chờ xác minh RX thật. |
| 38 | `[38, subtype, …]`. Đây là sự kiện trạng thái máy. | `SOURCE_CONFIRMED` cho hành vi stock, chưa xác minh cách dùng số dư trên máy hiện tại. |

Trong `CommunicationCommon.commondAnalyse`, RX35 chuyển nguyên mảng vào message 35. `HandlerThreadVend` đọc `strConfig[2]` làm menu ID và `[3]` làm value ở nhánh `isVersionBatchModify()`. Nhánh 3 đọc cấu hình escrow, nhánh 28 đọc khóa nhận giấy khi thiếu tiền lẻ. Các hàm TX O63/64/65/68/69 có trong source. Chưa thấy nhánh cùng ID xử lý đầy đủ từng giá trị RX35 trong handler này. UI hiển thị số lỗi, mặt nạ loại giấy, giới hạn và cấu hình non-MDB dưới dạng trường thô khi quan sát được.

`CommunicationCommon` dùng RX38 subtype 1 để đóng cờ cửa và bỏ lựa chọn. `HandlerThreadVend` đồng thời gán `strFrame[3]` vào `m_strbalance` khi stock coi đó là số. Bản triển khai giữ phần thô là telemetry, để RX2/RX5 hợp lệ xác lập số dư. Các nguồn khác đã có schema số dư được giữ theo hợp đồng trước đó. Dữ liệu RX38 từng lưu ở backend được loại khỏi phép chọn số dư hiện tại.

Số dư dùng giá trị tuyệt đối và giữ timestamp, phiên quan sát cùng cửa sổ freshness 30 giây. Frame lặp không cộng mệnh giá. Mâu thuẫn cùng timestamp hay quan sát tờ tiền cần đối soát. RX2 và RX6 không tự ghi nhận tiền vào hộp hoặc doanh thu. Số dư giấy báo trên RX22, hệ số quy đổi, trạng thái escrow và tình trạng vật lý của tờ tiền là các dữ liệu riêng.

Common không cung cấp transaction ID cho truy vấn này. Frame checksum hợp lệ đến trong cửa sổ đọc là phản hồi ứng viên hoặc sự kiện tự phát. Timeout không định danh được nguyên nhân hoặc tình trạng CBA9. [Allowlist](HARDWARE-QUERY-ALLOWLIST.md) · [Quy trình chẩn đoán](TCN-CASH-DIAGNOSTICS.md)
