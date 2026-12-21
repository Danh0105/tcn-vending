# Phase 13 · Tích hợp tiền mặt CBA9

## Cô lập bảo trì

Backend `tcn-vending-api` trên VPS chạy bằng systemd và lưu dữ liệu thiết bị qua JSON. Handler đọc, kiểm tra và ghi trạng thái bằng các thao tác đồng bộ trong một tiến trình. Khi `CASH_MAINTENANCE` bật, API trả HTTP 423 cho yêu cầu tạo hoặc lấy lệnh xuất hàng và cho yêu cầu bắt đầu hoặc nhận việc đọc inventory. Bật bảo trì chỉ thành công khi hàng chờ không còn lệnh dispatched hoặc inventory đang chạy. Các lệnh pending được giữ để đối soát trước khi có thể thoát bảo trì. Trạng thái và nhật ký có thời điểm, lý do, vai trò cùng mã phiên được lưu qua lần khởi động lại backend.

Script kiểm tra trạng thái bằng SSH đã xác thực vào VPS và gọi các API localhost chỉ đọc. Script dừng nếu mã phiên bảo trì thay đổi, phát hiện số dư dương, có hoạt động cần đối soát, ứng dụng bán hàng có thể mở cổng hoặc có tiến trình khác giữ UART. Người vận hành xác nhận trạng thái thực tế của máy, rồi phê duyệt từng phiên. `PAYMENT` chỉ cho phép B và `BALANCE` chỉ cho phép G. Cơ chế lease và allowlist của Diagnostic vẫn áp dụng. Khi phiên dừng hoặc lỗi, quyền truy cập UART của Diagnostic hết hạn và backend tiếp tục bảo trì.

## Quan sát và đối soát

Endpoint `/api/devices/:id/cash-hardware` trả `NO_EVIDENCE` và `balance: null` khi chưa có quan sát. `/cash` là endpoint mô phỏng. CASH TEST ở Admin đọc lịch sử, dấu thời gian, checksum, số dư bo, thông số mệnh giá và trạng thái đối soát. Số dư phần mềm và tổng tiền nạp hiện `chưa xác định` nếu chưa có giao dịch đã đối chiếu.

| Phản hồi | Xử lý |
| --- | --- |
| RX1, RX2 | Ghi mệnh giá báo nhận và số dư tuyệt đối. Chờ bằng chứng vật lý về tờ tiền hoặc đồng xu. |
| RX3, RX4 | Ghi mệnh giá báo trả và số dư tuyệt đối. |
| RX5 | Theo dõi số dư nguyên bản cùng độ mới và phiên quan sát. |
| RX6 | Lưu kết quả bo và đưa vào đối soát. Doanh thu cần bằng chứng giao hàng. |
| RX22, RX23 | Giữ thông tin thanh toán, trường nguyên bản và hệ số do bo báo. Việc quy đổi tiền cần đối chiếu thêm. |
| RX29 | Lưu thông tin báo hoàn tiền và đưa vào đối soát. |
| RX38 | Theo dõi hoạt động Mainboard. |

ID ổn định của bản ghi nhập chống nhập lại cùng một quan sát. Hai bản ghi có cùng frame vẫn có thể mô tả hai lần quan sát khác nhau. Số dư chỉ lấy từ trường số dư tuyệt đối. Giữ, từ chối, đưa tiền vào hộp và giao hàng dựa trên bằng chứng tại máy. Số dư dương đã cũ, lệch giữa các quan sát hoặc sự kiện tiền chưa đối chiếu đưa vào `REVIEW_REQUIRED`. Sổ đối soát và chốt ca giữ thông tin vật lý tách khỏi số dư Mainboard.

## Nghiệm thu tiếp theo

Mỗi truy vấn cấu hình O cần đối chiếu schema, firmware và phê duyệt riêng. Hồ sơ source xác nhận O3 và O28 có nhánh xử lý tương ứng, còn O63/O64/O65/O68/O69 có hàm TX và các trường RX35 cần xác minh khi quan sát. Sau B/G, cần xác định đường dây và bố trí thu hồi hoặc đối soát trước khi người vận hành phê duyệt thử từng tờ tiền. Customer chỉ được mở luồng trả tiền thật sau khi đã xác minh mệnh giá, vị trí tờ tiền, số dư và quy trình xử lý lỗi. [Schema Common](TCN-COMMON-CASH-PROTOCOL.md)

Kết quả hiện trường và kiểm thử được cập nhật trong [báo cáo Phase 13](../reports/hardware/common-cash-diagnostics/PHASE-13.md).
