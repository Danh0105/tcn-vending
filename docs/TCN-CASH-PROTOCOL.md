# Tiền mặt trong giao thức TCN Common

Nguồn là APK stock đã decompile trong `research/protocol-analysis/funcommon/vend/`. Cột trường dùng chỉ số SDK kể từ mã RX ở 0. Stock tách chuỗi từ tiền tố nên chỉ số tương ứng trong `strarr` lớn hơn một.

| Sự kiện | Dạng payload Common | Bằng chứng và giới hạn |
| --- | --- | --- |
| Tiền giấy vào | RX `2`, mệnh giá ở 1, số dư mới ở 2 | `CommunicationCommon.commondAnalyse` yêu cầu 5 phần stock kể cả tiền tố và checksum. `HandlerThreadVend.OnInputPaperMoney` đọc `money[2]`, thay số dư bằng `money[3]` và gửi UI 49. Trong phiên nạp tiền lẻ nội bộ, cập nhật `m_strPreMoney`. Nguồn chưa chứng minh RX 2 đi sau tín hiệu stack vật lý của CBA9 trên máy này. |
| Xu vào | RX `1`, số tiền ở 1, số dư mới ở 2 | `OnInputCoins`, luồng riêng với tiền giấy. |
| Tiền giấy hoặc xu trả ra | RX `4` hoặc `3`, giá trị ở 1, số dư mới ở 2 | `OnChangeInPaperMoney` và `OnChangeInCoins`. Đây là các nhánh chung của stock, khả năng payout của thiết bị lắp thực tế chưa xác minh. |
| Số dư tuyệt đối | TX `G` → RX `5` trường 1, hoặc RX `38` subtype `1` trường 2 | `reqBalanceInfo`, `OnBalance`, nhánh message 38. Đây là credit do bo báo. Số đếm trong hộp vật lý cần bằng chứng riêng. |
| Xuất hàng tiền mặt | RX `6`, giá ở 1, khay ở 2, trạng thái ở 3 | `commondAnalyse` và nhánh message 6. Trạng thái `1` là thành công theo stock. Các mã ngoài `1` đi nhánh lỗi, ý nghĩa riêng chưa xác minh. |
| Thông tin bộ nhận | TX `B` → RX `22` tiền giấy, RX `23` xu | `reqPayInfo`, `CommonPaperMoneyInfo`. Stock đọc decimal point, scale factor, amount và thông tin thiết bị. Code gọi lặp cùng setter đếm mệnh giá, chưa đủ tin cậy để suy ra bảng VND, số tờ trong hộp hoặc mức scale của máy. |
| Escrow, inhibit, mệnh giá | Các ID config `3` escrow, `28` khóa tiền giấy khi thiếu tiền thừa, `65` enable loại tiền giấy, `69` mệnh giá non-MDB | `reqRead/WriteBillEscrowEnable`, `reqRead/WriteLowChangeDisableBill`, `reqRead/WriteBillTypeEnable`, `reqRead/WriteNotMDBBillFaceValue`. Các nhánh config không xác định được event chuyển trạng thái của từng tờ. |
| Lỗi nhận tiền | ID config `63` lỗi truyền thông thanh toán, `64` mã lỗi, `43` lỗi checksum tiền giấy | Các hàm tương ứng trong `CommunicationCommon`. Chưa có bảng giá trị đã xác minh cho CBA9. |
| Reject, stack và ID tờ | Chưa nhận diện frame Common riêng | Manual ITL mô tả giữ/trả/stack và inhibit cho Parallel/Binary/Pulse. Ở chế độ escrow của nhóm này cần phân biệt xung giữ và xung xác nhận credit. Chưa có capture xác định chế độ, tín hiệu hoặc ID tờ của chính CBA9. |

Stock có nhánh MDB riêng. `VendControl.initialize` mở `MdbControl` theo cấu hình cash. `OnSelectedSlotNo` lấy `MdbControl.getPayBalance()` trước khi yêu cầu xuất. Nhánh `ship(..., "1", ...)` là lời gọi nội bộ trong đường MDB; cần đối chiếu mã thực phát trước khi kết luận phương thức TX cho cấu hình Common hiện tại.

## Các điểm vào trong APK stock

| Chủ đề | Class và phương thức |
| --- | --- |
| Bill validator và note acceptor | Source đang xét biểu diễn bộ nhận qua `CommonPaperMoneyInfo`, `CommunicationCommon.reqPayInfo`, `MdbProtocol.queryPaperMoney`; chưa tìm được driver mang tên `BillValidator` hoặc `NoteAcceptor` cho CBA9. |
| Tiền, credit và balance | `HandlerThreadVend.OnInputPaperMoney`, `OnBalance`, `getBalance`; `MdbControl.getPayBalance`; `VendControl.MDBHandler` phát UI event 312 khi báo số dư MDB. |
| CashBox | `PrepareMoney` dựng màn hình, `HandlerThreadVend` giữ số dư nạp nội bộ, `CommunicationCommon.reqClearPaperMoneyBalance` có đường xóa bộ đếm. Chưa có căn cứ coi số dư màn hình đó là lượng tiền trong hộp vật lý. |
| Payment | `PayControl.OnRequestPay`, `VendControl.OnSelectedSlotNo`, `PayMethod` và consumer kết quả cash trong `HandlerThreadVend`. |

Nhánh `MdbProtocol.protocolAnalyse` của Android stock có parser frame nhị phân riêng, kiểm tra chiều dài và checksum. Trong `commondAnalyse`, tiền giấy có đầu frame `0x4B`, trường amount 3 byte và exponent thập phân 1 byte. Stock chia 10 hoặc 100 cho mã `01` hoặc `02`, cập nhật balance ở hai nhánh đó và phát message nội bộ 28. Kích hoạt/tắt tiền giấy dùng đầu lệnh `0x46` với tham số khác nhau trong `openPaperMoneyAll` và `closePaperMoneyAll`. Đây là định dạng host-side mà stock gọi MDB. Chưa có bằng chứng các byte này áp dụng cho giắc CBA9 hoặc rằng tiền giấy vào có kèm tín hiệu stack được chống replay.

`CashPaymentAdapter` decode thụ động những trường đã có bằng chứng. Credit là snapshot được gán lại. Không tạo `noteId` bằng cách hash payload RX: hai tờ hợp lệ và một frame phát lại có thể cùng byte. Ví dụ `|2|5000|10000|` dùng trong test là fixture tổng hợp, đơn vị tiền của frame thật chưa đo.

[TCN Common hiện có](TCN-COMMON-PROTOCOL.md) · [ITL CBA9 Range User Manual, tr. 30–42, 58–60](https://www.innovative-technology.com/wp-content/uploads/CBA9-Range-User-Manual-v1-1.pdf)

## Giai đoạn 9 · Điều kiện và dữ liệu còn thiếu

| Câu hỏi | Kết quả đối chiếu |
| --- | --- |
| Bật và khóa bộ nhận | `VendControl.initialize` mở nhánh MDB khi `isCashPayOpen()` bật. `MdbProtocol.openPaperMoneyAll` và `closePaperMoneyAll` đều là lệnh host-side đầu `0x46`. Common có cấu hình escrow, loại tiền và khóa khi thiếu tiền thừa. Chưa biết đường bật/khóa có hiệu lực với CBA9 hiện tại. |
| RX 2 đầy đủ | Envelope Common có tiền tố, payload gồm mã `2`, mệnh giá, số dư tuyệt đối mới và checksum ASCII, rồi hậu tố. Stock không đọc thêm trạng thái tờ hay số thứ tự tờ trong nhánh này. |
| RX 5 đầy đủ | Payload đã xác định là mã `5` và số dư tuyệt đối. Stock chuyển trường số dư vào `OnBalance` và UI 80. Trường phụ, nếu firmware phát, chưa xác minh. |
| RX 6 đầy đủ | Mã `6`, giá, mã khay, trạng thái. `1` được stock coi là thành công. Trường mở rộng và ý nghĩa từng giá trị lỗi khác chưa xác minh. Cần quan sát motor và hàng rơi trước khi ghi nhận giao hàng. |
| Đơn vị và hệ số | Common giữ số dưới dạng chuỗi. RX 22 chứa decimal point và scale nhưng chưa capture trên máy. Exponent của host-side MDB là đường khác. Chưa đủ bằng chứng chuyển đơn vị bo sang VND hoặc tính số tiền còn thiếu. |
| Escrow, stack, reject | CBA9 có mô tả phần cứng theo chế độ trong manual. Common chưa có ánh xạ event vật lý của từng tờ. RX 2 độc lập chỉ được sổ ghi là một báo cáo credit cần đối soát. |
| Hộp đầy và kẹt tiền | Manual mô tả đèn lỗi kẹt, nguồn và checksum. Source có nhóm lỗi thanh toán; chưa có capture nối lỗi cụ thể của CBA9 với event Common. |
| Dùng số dư sau mua | Stock có `reqCleanBalance` và gán trường subtype 1 của RX 38 vào biến số dư. Bản triển khai giữ RX 38 ở dạng telemetry cho đến khi đối chiếu được trên máy thật. Riêng MDB có `m_fPayBalance` và các nhánh trừ/cộng hoặc payout. Chưa quan sát số dư trước/sau một lần mua thật theo phương thức tiền giấy. [Common Cash Diagnostics](TCN-COMMON-CASH-PROTOCOL.md) |
| Hủy và tiền thừa | `reqSelectCancel` là đường hủy chọn stock. `reqRetureCoin`, RX 3/4 và RX 38 subtype 5 phản ánh các nhánh trả tiền của stock. `VendControl.OnShipWithMethod` có payout riêng cho nhánh MDB 120. Phần cứng lắp đặt chưa xác minh khả năng trả tiền thừa và hoàn tiền. |

Giai đoạn 9 chỉ xử lý RX và ghi sổ đối soát. Không đặt lệnh Common lên đường đọc để xóa credit, hủy chọn, enable validator, phát tiền thừa hoặc chạy vend.
## Chẩn đoán độc lập · Phase 12C

Query B và G có thể dùng trong hai phiên chỉ đọc độc lập khi được duyệt. RX18 có checksum không khớp tiếp tục bị loại trong FULL. RX22/RX23 cung cấp thông tin do mainboard báo. RX5 cung cấp số dư nguyên bản theo đơn vị bo. Chưa có bằng chứng phần cứng ở các phiên Phase 12C cho CBA9, tình trạng nhận tiền hoặc hệ số VND. [Quy trình](TCN-CASH-DIAGNOSTICS.md)

