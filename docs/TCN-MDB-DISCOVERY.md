# Discovery bộ nhận tiền giấy

| Cổng | Trạng thái |
| --- | --- |
| `/dev/ttymxc3` | Ưu tiên xác minh đường dây, cấu hình nối tiếp và UART ownership. Chưa có bằng chứng cổng nối tới bridge hoặc CBA9. |
| `/dev/ttyES0`, `/dev/ttyES1` | Khóa trước khi mở. Lượt trước ghi nhận bộ đếm break/overrun tăng mạnh và file đọc rỗng. |
| `/dev/ttymxc1` | Cổng Common nằm ngoài đường gửi của driver discovery. |
| `/dev/ttyUSB0–4` | Nhóm modem ngoài phạm vi. |

ADB tới `192.168.1.166:5555` không phản hồi trong lượt này. Kết quả phần cứng là `UNKNOWN`. Chưa có TX/RX MDB trên máy thật. [Báo cáo](../reports/hardware/mdb-discovery/)

## Chạy một phiên trên cổng đã duyệt

1. Build SDK bằng `tools/build.ps1`, Android Admin bằng `apps/android-admin/build.ps1` và helper bằng `tools/adb/build-mdb-probe.ps1`. Helper ARMv7 dùng chung primitive poll, ioctl và I/O với Native Serial JNI.
2. Chạy `tools/adb/mdb-discovery.ps1` để kiểm tra node, bộ đếm driver và log FIFO từ procfs mà không mở cổng. Đối chiếu dây, xác minh cổng nối tới TCN MDB Bridge và cấu hình 9600 baud, 8N1, không flow control.
3. Sau khi người vận hành phê duyệt, chạy `tools/adb/mdb-discovery.ps1 -Apply -ApprovedPort /dev/ttymxc3 -WiringEvidence "<mã biên bản hoặc ghi nhận đường dây>" -Verified9600_8N1NoFlow`. Supervisor dùng ADB root để kiểm tra tiến trình giữ UART. Probe kiểm tra console, ownership trước khi mở, và kiểm tra lại sau khi lấy độc quyền và ngay trước TX.
4. Trong Android Admin, mở **Tìm bộ nhận tiền giấy**, chọn `/dev/ttymxc3`, bấm **Query Paper Money** và xác nhận. Chấp thuận có hiệu lực tối đa 60 giây. Supervisor chỉ xử lý đúng một yêu cầu khớp nonce và cổng, gửi `48 01 0C 55` một lần rồi thu RX trong 600 ms. Các nút bật/tắt nhận tiền khóa mặc định.
5. Xem HEX, trạng thái, lỗi và lịch sử trong Admin. Dữ liệu lưu thêm trong `reports/hardware/mdb-discovery/`, gồm timestamp, termios, holder, errno, checksum và bộ đếm driver. Probe phục hồi termios và đóng cổng. Nếu ADB rớt trước khi dọn staging, nonce hết hiệu lực theo đồng hồ. Kiểm tra tiến trình và FD trước phiên kế tiếp.

## Mã kết quả

| Mã | Điều kiện |
| --- | --- |
| `NO_RESPONSE` | Đã ghi đủ 4 byte, không có RX trong cửa sổ và không lỗi I/O. |
| `INVALID_RESPONSE` | Chỉ có echo, frame lỗi hoặc RX `48 00` thiếu các trường thiết bị. |
| `BRIDGE_RESPONDED` | Có frame bridge hợp lệ, gồm resend hoàn chỉnh, nhưng chưa đủ bằng chứng về bộ nhận giấy. |
| `PAPER_DEVICE_REPORTED_PRESENT` | RX `48` checksum đúng, status `00` và đủ trường theo bố cục stock. |
| `PAPER_DEVICE_REPORTED_ABSENT` | RX `48` hợp lệ báo status `10`. |
| `UNKNOWN` | Chưa gửi, không đủ điều kiện mở cổng, lỗi I/O hoặc các phản hồi mâu thuẫn. |

Kết quả báo có thiết bị giấy chưa định danh CBA9 hoặc xác nhận một tờ đã escrow hay stack. [Chi tiết giao thức](TCN-MDB-PROTOCOL.md) · [CBA9](CBA9-HARDWARE.md)
