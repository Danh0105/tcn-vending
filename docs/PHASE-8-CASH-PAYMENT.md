# Giai đoạn 8 · Cash Payment

Mức triển khai là **Common read-only và luồng tiền mặt mô phỏng**. Đường dây CBA9, chế độ giao tiếp, bộ mệnh giá và sự kiện stack vật lý vẫn cần nghiệm thu trên máy.

| Thành phần | Kết quả |
| --- | --- |
| Nghiên cứu | [CBA9 và cáp nối](CBA9-HARDWARE.md), [RX tiền mặt và truy vết source](TCN-CASH-PROTOCOL.md) |
| SDK / Hardware Service | `CashPaymentAdapter` chuẩn hóa RX Common, `VendController` phát quan sát trong cùng lượt đọc |
| Android Customer | Mục **Thử thanh toán tiền mặt** trong app Chọn Nước, hiển thị đang giữ, đã vào hộp, còn thiếu và kết quả mô phỏng |
| Backend và quản trị | `CashTransactionManager`, Android Admin và Web Admin có tổng ca, lịch sử, đối soát và chốt ca |
| Vend Engine | Khóa trước khi chạy `VendSession` với transport giả lập. Luồng điều khiển UART và vend từ xa hiện tại giữ nguyên hành vi. |

## Chạy thử cục bộ trên Windows

```powershell
$cashDemo = Join-Path $env:TEMP ('tcn-cash-demo-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $cashDemo | Out-Null
$env:TCN_PORT = '8098'
$env:TCN_TOKEN_FILE = Join-Path $cashDemo 'token'
$env:TCN_DATA_FILE = Join-Path $cashDemo 'devices.json'
$env:TCN_CASH_SIMULATION = '1'
[Guid]::NewGuid().ToString('N') | Set-Content -Encoding ASCII $env:TCN_TOKEN_FILE
node apps/admin-web/server.js
```

Mở Web Admin tại `http://localhost:8098`, nhập mã máy thử và token trong file vừa tạo. Trên Android thử nghiệm, nhập URL của host đang chạy server, cùng mã máy và token. Dùng mạng thử nghiệm hoặc HTTPS khi thiết bị kết nối từ xa. Mẫu Customer có sản phẩm giá 10.000 ₫, tờ giả lập 5.000 ₫ và 10.000 ₫. Thử từ chối tờ đang giữ rồi nạp đủ giá, xuất mô phỏng và chốt ca với số kiểm đếm.

Build bằng `apps/android-vending/build.ps1` và `apps/android-admin/build.ps1`. Kiểm tra bằng `tools/test.ps1` và `node --test apps/admin-web/cash-transactions.test.js`.

## Kết quả kiểm thử

- Bộ protocol Java và fixture Cash đã pass. Mock Vend Engine bao phủ thành công và timeout.
- Backend cục bộ đã được restart giữa lúc nhận tiền và báo kết quả. Phát lại cùng thao tác hoặc cùng tờ đã stack giữ nguyên số tiền. Lượt reserve thứ hai bị từ chối. Kiểm tra Web Admin chốt ca và hiển thị chênh lệch đã pass.
- Android API 17 x86 đã chạy luồng Customer nhận/từ chối/stack/xuất mô phỏng qua bản UI kiểm thử không có JNI ARM. Android Admin chạy APK đã ký, kiểm tra cùng API thật ở chế độ mô phỏng, tổng tiền hộp, chốt ca và chênh lệch. Hai APK giao hàng đều build và xác thực chữ ký tương thích API 17. Lượt UI mô phỏng không dùng INBOX310 hoặc phần cứng CBA9.

## Mốc mở khóa phần cứng thật

1. Đối chiếu hai đầu dây CBA9, giao thức và dataset. Ghi hình tình trạng bộ nhận và mã bộ chuyển đổi nếu có.
2. Sau khi người vận hành xác nhận phiên thử, capture một tờ đã biết mệnh giá và đối chiếu credit, escrow, stack hoặc reject theo quan sát. Kiểm tra khả năng nhận lại event và cơ chế xác định tờ sau restart.
3. Xác nhận tiền tệ, đơn vị, khả năng inhibit và hướng khôi phục khi mất kết nối. Chỉ thiết kế nhánh live sau khi xác định cách khóa nhận tiền an toàn và đối soát kết quả chưa rõ.
