# Giai đoạn 3 · Tích hợp phần cứng TCN

## Kết quả bench

Người vận hành xác nhận đã nối dây nguyên bản khi tắt nguồn và bảo đảm khu vực cơ khí an toàn. Baseline kéo dài 60,4 giây, từ 13:57:16 đến 13:58:17 giờ Bangkok ngày 07-12-2026. APK gốc PID 2882 giữ FD 43 tới `/dev/ttymxc1` và FD 39 tới `/dev/ttymxc2` ở đầu và cuối phép đo. Cổng chính tăng TX **72**, RX **0**. Logcat lọc theo PID không cho thấy ACK hoặc frame RX. Kết quả `TX_WITHOUT_RX` chặn chuyển quyền UART và truy vấn 3C. [Bằng chứng baseline](../reports/hardware/baseline-20261207-065715/summary.json)

| Phần | Kết quả |
| --- | --- |
| 3A | JNI C và công cụ procfs ARMv7 build với NDK r23c/API 17. Fixture kiểm tra native và protocol trong [báo cáo test](../reports/phase-3-test-results.txt) |
| 3B | `HARDWARE_VERIFIED` cho chủ sở hữu FD, IRQ và chiều tăng counter. Không có phản hồi từ bo trong cửa sổ đo |
| 3C | Luồng inspector, guard, allowlist và capture đã triển khai. Dữ liệu truy vấn TCN161114, stop bits, flow control đầy đủ và termios thực tế vẫn `UNKNOWN` |

## Build và kiểm thử

Pipeline dùng JDK 17, Android Platform 36, Build Tools 36.0.0 và NDK r23c `23.2.8568313` nhắm `armv7a-linux-androideabi17`. Gói Windows của NDK được đối chiếu SHA-1 `f2c5def76a9de371f27d028864fe301ab4fe0cf8`. Đặt NDK dưới SDK, truyền `-NdkRoot`, hoặc giải nén NDK vào `build/ndk/android-ndk-r23c`. [Gói NDK chính thức](https://github.com/android/ndk/wiki/Unsupported-Downloads#r23c)

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File apps/android-diagnostic/build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/test.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/install-diagnostic.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/verify-diagnostic-runtime.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/adb/check-uart-ownership.ps1
```

Build tạo `build/tcn-diagnostic-debug.apk` và `build/tcn-uart-audit`. Instrumentation có bài test JNI bằng file fixture app-private và socketpair, cùng test query từ byte stream MOCK. Cổng thật chỉ có thể mở trong phiên bảo trì đã được xác nhận riêng. Mỗi lần khởi động app mặc định ở MOCK và Hardware Mode khóa.

## Luồng phần cứng đã chuẩn bị

Người vận hành xác nhận trên màn Hardware, sau đó JNI kiểm tra lease từ tiến trình root qua [quy trình sở hữu UART](SERIAL-OWNERSHIP.md). App chạy I/O trên worker, đọc termios kế thừa, chờ audit sau open rồi mới bật [truy vấn C/D](HARDWARE-QUERY-ALLOWLIST.md). Giao diện hiển thị ownership, cấu hình đo được, counters, slot, nhiệt độ, firmware/ID nếu có frame 31, raw frame đã lọc và nút ngắt. Kết nối khóa lại khi mất lease hoặc hết hạn truy vấn. Hướng dẫn phục hồi nằm ở [rollback](HARDWARE-ROLLBACK.md).

SDK giữ nguyên parser giai đoạn 1. Bộ capture tái sử dụng parser và decoder SDK. Cần một baseline có RX và dữ liệu thật trước khi sửa cách decode theo firmware.
