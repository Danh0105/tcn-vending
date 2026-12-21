# Tương thích Android API 17

Phần bên dưới ghi cấu hình giai đoạn 2. APK giai đoạn 3 bổ sung `lib/armeabi-v7a/libtcn_serial.so` build với NDK r23c target API 17. Dalvik trên INBOX310 đã load thư viện và chạy self-test trên socketpair. [Báo cáo giai đoạn 3](../reports/phase-3-test-results.txt)

| Thành phần | Cấu hình |
| --- | --- |
| Máy build | Windows, Temurin JDK/javac 17.0.21.1, source và classfile Java 7 |
| Android SDK | Platform `android-36`, Build Tools `36.0.0` |
| AndroidManifest | Package `vn.tcn.diagnostic`, `minSdkVersion=17`, `targetSdkVersion=23` |
| Bộ đóng gói | AAPT2 `2.20-13193326`, D8 `8.10.9-dev`, zipalign, apksigner `0.9` |
| Bytecode | Một `classes.dex` v035. D8 chạy với `--min-api 17` |
| Chữ ký | Debug RSA, xác minh chữ ký v1 bằng `apksigner verify --min-sdk-version 17 --max-sdk-version 17` |
| ABI | APK Java, không có `lib/` hoặc JNI. Runtime thực tế là ARMv7 |

Build dùng CLI của Android SDK đã có sẵn. Module Java/XML có một APK, cùng JAR SDK cục bộ và không có dependency Gradle. Vì vậy giai đoạn này dùng Platform 36 sẵn có thay cho cấu hình AGP/Gradle/Platform 34 đề xuất. `build.ps1` có tham số chọn SDK, platform và Build Tools. NDK không cần thiết cho adapter khóa và công cụ đọc counters bằng shell.

Các API phụ thuộc phiên bản đã được chủ động giới hạn. `Activity.recreate()` và lifecycle callbacks đã có trước API 17. `MemoryInfo.totalMem` và ClipData dùng API có sẵn trên 17. Dashboard dùng các accessor `StatFs` trả về int cùng phép chuyển unsigned. Các accessor `StatFs` dạng long được thêm từ API 18. App dùng Theme.Holo và resource qualifier `sw720dp` để tăng cỡ giao diện cho màn hình INBOX310.

`aapt dump badging` xác minh manifest và Activity. `dexdump -f` kiểm tra DEX v035. `aapt dump permissions` cho thấy app không khai báo permission. Bằng chứng chạy Dalvik và app restart trên Android 4.2.2 được ghi trong [báo cáo runtime](../reports/phase-2-test-results.txt).
