# PriceSync trên TCN RK3399, ngày 24/12/2026

## TCN Universal 1.5

Gói thử nghiệm `build/tcn-universal.apk` dùng cùng mã gói `vn.tcn.vending.pricesync` với PriceSync 1.4. APK có versionCode 6, minSdk 17, targetSdk 25, thư viện armeabi-v7a và chữ ký thử nghiệm của dự án. Máy .94 vẫn chạy bản cũ. Bản mới chưa được kiểm thử trực tiếp với bo của hai máy.

- App chọn đường dẫn nối tiếp theo model Android đã biết, kiểm tra 38400 8N1 và truy vấn F. RX17 cung cấp số khay và RX31 cung cấp firmware, mã bo. Máy không thuộc hai model đã xác định sẽ không mở cổng. Nếu thông tin nhận diện mâu thuẫn, app dừng đồng bộ giá.
- Các lệnh chọn và ghi giá đòi hỏi firmware đã nhận diện cùng hệ số tiền dương. Với bo RK3399 mới, app khởi đầu ở chế độ chỉ truy vấn. Không nhập hệ số khi chưa xác nhận đơn vị thực tế. Với INBOX310 firmware 17111.8 và 49 khay, giá trị mặc định là 500 đ.
- Trong màn hình quản trị, chạm dòng hệ số ở cuối màn hình, nhập số đồng trên một đơn vị bo, kiểm tra và lưu. Giá trị 0 tắt chọn và ghi giá từ app. Hệ số được lưu tại máy theo cổng, firmware, số khay và mã bo. Không tính lại giao dịch cũ. Nếu chưa có hệ số hoặc không thể quy đổi chính xác sang đồng nguyên, nhật ký hiển thị chưa quy đổi.
- Giá dùng số nguyên theo phần trăm đơn vị bo. 2.5 được lưu là 250 và khi ghi trở lại thành 2.50. 5000.0 được lưu là 500000 và khi ghi trở lại thành 5000. Chưa thử ghi P74 hoặc chọn hàng bằng cảm ứng trên RK3399.

Đã kiểm tra 10 khung nhận diện và 1.118 khung dữ liệu trong nhật ký .98. Bộ đọc mới nhận **60/60 khay**, so với 0/60 ở bản cũ. Đây là kết quả phát lại ngoại tuyến. Trình cài sẵn của Rockchip chuyển tiếp đến trình cài Android và không cài được gói. Hai quyền lưu trữ cấp tạm cho trình cài Rockchip đã được thu hồi. Chưa xác định được nguyên nhân chính xác của lỗi cài đặt.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/test.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File apps/android-vending/passive/build.ps1 -PriceSync
javac --release 7 -Xlint:-options -encoding UTF-8 -cp build/tcn-protocol.jar -d build tools/PriceSyncReplay.java
java -cp 'build;build/tcn-protocol.jar' PriceSyncReplay --model=rk3399_mid_zj reports/hardware/rk98/machine.txt reports/hardware/rk98/rx.txt
```

Sau khi cài thành công qua quy trình được hỗ trợ, có thể xem giao diện mẫu bằng lệnh sau. Chế độ xem trước không mở cổng UART.

```powershell
& C:\platform-tools\adb.exe -s 192.168.1.98:5555 shell am start -W -n vn.tcn.vending.pricesync/vn.tcn.vending.uartread.Shop --ez preview true
```

## Đối chiếu ban đầu với PriceSync 1.4

Máy 192.168.1.98 dùng Rockchip rk3399_mid_zj, Android 7.1.2 API 25, màn hình 1080 × 1920. Hệ thống hỗ trợ armeabi-v7a. App gốc có phiên bản TCN_SD_05_V03.02.20210923.05.

| Hạng mục | INBOX310 .94 | RK3399 .98 |
|---|---|---|
| Cài và mở PriceSync | Đã chạy | Android từ chối cài |
| UART | /dev/ttymxc1 | /dev/ttysWK2 theo log app gốc |
| Baud | 38400 | 38400 |
| Firmware bo theo log | 17111.8 | 16055.61 |
| Khay | 49 | 60 |
| Giá RX25 quan sát | 5, 6 | 2.0, 2.5, 4.5, 5000.0 và các giá khác |
| Quy đổi tiền | Khoảng 500 đ mỗi đơn vị | Chưa xác định |

## Cài đặt

Máy .98 trả `INSTALL_FAILED_TEST_ONLY` qua ADB, kể cả với cờ -t. Bản thử nhắm API 25 có testOnly=false và chữ ký v1/v2 hợp lệ trên máy tính. Tệp đọc lại từ máy có cùng SHA-256. Trình cài Android báo gói có vẻ hỏng. Bản ký riêng v1 cũng bị từ chối. Chưa xác định được nguyên nhân. Không thay đổi quyền, cấu hình bảo mật hoặc app gốc.

## Chạy lại bản tin ngoại tuyến

Lấy các khung phản hồi liên quan từ nhật ký app gốc tháng 11 và 12 trong /sdcard/TcnLog. Không có lệnh UART gửi từ PriceSync. Từ thư mục dự án, sau khi build thư viện giao thức, chạy trong PowerShell

```powershell
javac --release 7 -Xlint:-options -encoding UTF-8 -cp build/tcn-protocol.jar -d build tools/PriceSyncReplay.java
java -cp 'build;build/tcn-protocol.jar' PriceSyncReplay reports/hardware/rk98/rx.txt reports/hardware/inbox94/price-frames2.log
```

1.118 khung hợp lệ, gồm 199 bản tin số dư, 8 bản tin chọn khay và 661 bản tin RX25 có giá thập phân. BoardPrices nhận giá cho 0/60 khay từ mẫu RX25 này. Mẫu đối chiếu .94 có một RX25 và được nhận đúng. Chưa thử O74, P74, chọn hàng, nạp tiền hay xuất hàng trực tiếp trên .98.

## Điều kiện để thử tiếp

Xác nhận quy trình cài APK được nhà cung cấp hỗ trợ. Cần cấu hình UART, số khay, định dạng giá và đơn vị tiền riêng cho từng máy. Kiểm tra ở chế độ chỉ đọc trước khi bật thao tác ghi hoặc mua hàng.
