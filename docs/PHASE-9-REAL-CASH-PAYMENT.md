# Giai đoạn 9 · Tiền mặt phần cứng

## Trạng thái bàn giao

Đã triển khai giám sát Common thật và sổ đối soát độc lập với simulator. **Nhận tiền khách và vend trả bằng tiền mặt vẫn khóa trong app.** Chưa có dữ liệu của một tờ tiền thật được đối chiếu với màn hình và trạng thái vật lý. Firmware CBA9, cấu hình và quyền sở hữu UART trên máy được giữ theo hiện trạng.

| Hạng mục | Kết quả |
| --- | --- |
| Phần cứng | CBA9 CBA18032691, TCN161114 firmware 17111.8 theo thông tin đã xác nhận của dự án. Chưa lần được cáp và chưa xác nhận giao thức kích hoạt của CBA9. |
| UART | INBOX310 tại 192.168.1.108. App `vn.tcn.vending` PID 3251 giữ UART 1, không thấy stock trong danh sách gói. UART 2 không có holder hoặc hoạt động TX/RX qua hai mẫu. |
| Mẫu nền | 18:43:07–18:43:38 GMT+7 ngày 09/12/2026. UART 1 TX 227→227, RX 13682→13835; UART 2 TX/RX bằng 0. |
| Log đã giữ | 375 dòng log UART. Decoder tái tạo 20 frame có checksum, gồm 5 frame mỗi mã RX 10, 27, 37, 38. RX 2/5/6 và số dư trước khi nạp chưa quan sát được. Đây là log có sẵn, tách với cửa sổ lấy mẫu bộ đếm. |

[Ảnh chụp trạng thái UART](../reports/hardware/cash-payment/inbox310-baseline.txt) · [Log có sẵn](../reports/hardware/cash-payment/inbox310-retained-uart-log.txt) · [Frame decode](../reports/hardware/cash-payment/inbox310-decoded.json) · [Đối chiếu source](TCN-CASH-PROTOCOL.md)

## Đường dữ liệu

- `RealCashPaymentAdapter` ngồi trên callback RX của `VendController`, giữ số dư tuyệt đối và đánh dấu báo cáo tiền giấy cần đối soát. Callback hoạt động trong các cửa sổ mà phần cứng service vốn đọc. Không thêm quá trình đọc song song hoặc thay đổi hành vi flush của đường vend.
- `tools/adb/capture-cash-passive.ps1` lấy audit, counter và log đã có từ ADB. `tools/cash/parse-uart.js` tái tạo frame có checksum, gắn mã **bản ghi capture** và có thể nhập vào backend qua endpoint ingest. Không có ID tờ vật lý trong mã đó. Hai lần nhận cùng payload ở hai vị trí khác nhau vẫn là hai ứng viên cần đối soát.
- `CashTransactionRepository` lưu quan sát, nhật ký xác nhận và chốt ca riêng. RX 2 thay số dư quan sát. Chỉ xác nhận thủ công có bằng chứng vật lý mới được ghi stack/reject/escrow/fault. Giao hàng yêu cầu RX 6 thành công, bằng chứng giao hàng và tờ đã stack được liên kết đúng giá VND do người vận hành xác nhận.
- **Android Customer** hiển thị dữ liệu quan sát của máy thật qua token chỉ đọc. Giá và số dư bo giữ nguyên đơn vị wire. Giá chọn khay có cửa sổ hiển thị 30 giây, số dư cũ được đánh dấu. Mức còn thiếu vẫn chưa xác định.
- **Android Admin và Web Admin** hiển thị tiền đã xác nhận vào hộp, theo mệnh giá, doanh thu đã giao, hàng chờ đối soát, chốt ca và lịch sử. Ghi nhận lỗi hoặc đang giữ vẫn để quan sát trong hàng chờ. Hàng chờ chỉ có số quan sát; chưa tính tổng tiền cần đối soát bằng VND do thiếu hệ số và danh tính tờ tiền.

## Bật giám sát trên backend thử

Đặt `TCN_CASH_HARDWARE_OBSERVATION=1`, `TCN_CASH_HARDWARE_FILE` riêng, và cấu hình ba file token khác nhau. `TCN_TOKEN_FILE` dành cho quản trị, `TCN_CASH_INGEST_TOKEN_FILE` dành cho collector, `TCN_CASH_CUSTOMER_TOKEN_FILE` dành cho app khách chỉ đọc. Dùng kết nối HTTPS cho triển khai từ xa.

```powershell
node tools/cash/parse-uart.js reports/hardware/cash-payment/inbox310-retained-uart-log.txt 2026 +07:00
```

Lệnh trên chỉ decode cục bộ. Trong một phiên được duyệt, đặt `TCN_CASH_IMPORT_URL` và `TCN_CASH_IMPORT_DEVICE` cùng file token ingest để gửi dữ liệu về máy chủ quan sát. Dùng offset theo timezone của thiết bị và năm của cửa sổ log. Nhập lại cùng tệp giữ nguyên mã bản ghi. Không dùng hai snapshot log chồng thời gian làm hai bằng chứng tờ khác nhau.

Admin dùng **Giám sát hộp tiền thật**. Customer dùng **Số dư tiền mặt trên máy**. Cả hai màn hình đọc snapshot mới khi bấm làm mới; độ tươi phụ thuộc collector đưa log thật vào backend.

## Phiên tờ tiền đầu tiên

1. Người vận hành lần hai đầu dây, xác nhận mode CBA9 và ghi lại ảnh/tem của adapter. Nếu cần chạy stock trở lại, xác nhận kế hoạch bảo trì và quyền sở hữu UART riêng. Hiện stock không được cài trên INBOX310.
2. Xác nhận máy không phục vụ khách, mệnh giá của **một tờ**, cách thu hồi hoặc biên bản đối soát tiền bị giữ. Ghi số dư ban đầu trên màn hình stock và thời gian. Chuẩn bị log trước khi đưa tờ.
3. Trong phiên đã duyệt, quan sát bộ nhận, màn hình và nơi tờ tiền kết thúc. Thu RX 2/5 nếu xuất hiện, các sự kiện liên quan, số dư sau và timestamp. Không chọn mua hoặc gửi lệnh xuất ở bước này.
4. Nếu dữ liệu khớp, lập phiên thứ hai có xác nhận riêng cho một sản phẩm và một khay đã xác minh. Ghi RX 6, motor, hàng rơi, số dư trước/sau và sổ. Với kết quả chưa rõ, giữ credit và đưa vào đối soát.

[Biên bản ghi nhận tờ tiền](../reports/hardware/cash-payment/README.md) · [Kết quả kiểm thử](../reports/phase-9-test-results.txt)
