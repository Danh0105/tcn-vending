# Rollback phiên UART

1. Bấm **Disconnect Hardware** trên Diagnostic. Dừng host supervisor nếu còn chạy. Native transport hủy poll, đóng FD, xóa trạng thái phiên trong bộ nhớ. Nếu app crash hoặc bị dừng, kernel đóng FD.
2. Review `restore-original-app.ps1` ở chế độ mặc định. Khi người vận hành cho phép rollback, chạy với `-Apply`. Script đặt marker root `revoke`, thu hồi lease và đợi auditor xác nhận cả hai UART đã vắng holder ngoài stock. Nếu vẫn còn holder, script dừng.
3. Nếu phiên có capture, có thể thêm `-CaptureDirectory reports/hardware/captures/<session>` để kéo file riêng của Diagnostic sau khi đóng UART. Trace capture thật được giữ cục bộ. Thư mục captures đã được Git ignore.
4. Nếu stock chưa chạy, script gọi lại Activity gốc đã xác định `com.tcn.vending/.MainAct`. Kiểm tra PID, UART owner, counters và log. Nếu stock đã chạy lại, script giữ process hiện tại.
5. Nếu supervisor chết và để lại thư mục claim `active`, có thể restore stock sau khi đặt revoke và kiểm tra FD. Giữ marker revoke, kiểm tra host cũ đã kết thúc rồi mới dọn thư mục claim trống để một phiên mới có thể bắt đầu. Không dọn claim trong khi host cũ còn hoạt động.

Đã chạy preview script và audit thụ động. Chưa chạy rollback làm thay đổi thiết bị vì không có phiên chuyển quyền nào được mở trong lần bench này.
