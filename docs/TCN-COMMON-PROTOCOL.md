# TCN Common Protocol

**Giai đoạn 4.** Stock dùng payload `|P|96|slot|` cho Motor Test riêng trên nhánh firmware tương thích. RX 36/96 là ACK của nhánh test. Chuyển động và cảm biến rơi cần bằng chứng riêng. [Phân tích motor và đường gọi stock](TCN-MOTOR-PROTOCOL.md)

Phạm vi là nhánh Common của APK `com.tcn.vending` `v2.1.1712.2701`. Mã Java và thư viện gốc được phân tích cục bộ. Các bảng mô tả hành vi của APK. Log thụ động từ TCN161114 đã có RX 20 và 38 hợp lệ. Phiên bản firmware của bo vẫn `UNKNOWN`.

**Đối chiếu giai đoạn 3B.** Baseline mới xác nhận stock có TX +15/RX +306 trên UART chính trong 75,167 giây. Có 14 frame RX hợp lệ được đếm từ `commondAnalyse` trong cửa sổ này. RX 18, 31 và 33 chưa xuất hiện trong các log đã phân tích. [Bằng chứng thụ động](../reports/hardware/baseline-3b-20261207/README.md) · [Allowlist](HARDWARE-QUERY-ALLOWLIST.md)

**Đối chiếu giai đoạn 3C.** Baseline thụ động 120,04 giây (2026-12-07, không có C/D nào được gửi) cho thấy RX 25 (thông tin khay) xuất hiện 4 lần với checksum hợp lệ và đúng hình dạng 11 trường, theo cùng chu kỳ ~35 giây với các sự kiện 20/38 đã biết — **không được yêu cầu bởi bất kỳ truy vấn nào**. RX 25 được nâng lên `HARDWARE_OBSERVED`. Vì bo phát 25 theo chu kỳ nội tại độc lập với truy vấn, một RX 25 nhận được sau khi gửi C thật **không thể coi là chắc chắn là phản hồi của C đó** chỉ dựa trên thời điểm — Common không có trường ID tương quan (xem mục dưới). [Chi tiết 3C](PHASE-3C-HARDWARE-QUERY.md) · [Bằng chứng](../reports/hardware/baseline-20261207-090802/)

## Nguồn đối chiếu

| Nguồn cục bộ | Vai trò |
| --- | --- |
| `CommunicationCommon.java`, `communication/Utility.java` | Tạo frame TX, cộng checksum, tách frame RX, dispatch theo mã |
| `HandlerThreadVend.java`, `TcnVendIF.java`, `TcnShareUseData.java` | Các nhánh Common, xử lý kết quả, đọc và lưu phiên bản phần mềm bo |
| `PayMethod.java` | Giá trị được chèn vào payload và các hằng dùng để so sánh mã RX |
| `VendControl.java`, `VendProtoControl.java`, `ProtoCMDDef.java` | Đường đi của yêu cầu và mã IPC/driver nội bộ. Các hằng nội bộ thuộc ngữ cảnh riêng |
| `SerialPort.java`, `SerialPortController.java`, `libserial_port.so` | JNI, luồng đọc ghi và cờ UART được áp dụng |

## UART

- Theo thông tin thiết bị đã cung cấp, INBOX310 ARMv7 chạy Android 4.2.2/API 17. Cổng chính là `/dev/ttymxc1` ở 38400 baud. Cổng phụ là `/dev/ttymxc2`.
- **Xác nhận từ ELF ARM trong APK.** Các bản `armeabi` và `armeabi-v7a` của `libserial_port.so` giống hệt nhau theo SHA-256 (`94a2efb1700d5ba5990c44051b8b48c1c9724c8d5634b87270dce3ad7b998ec3`). Symbol JNI `Java_android_1serialport_1api_SerialPort_open` bắt đầu tại địa chỉ Thumb `0xd3c`. Nhánh 38400 nạp `0x0f` (`B38400`). Native gọi `open` với `O_RDWR | flags`. Java truyền `flags=0` ở đường mở cổng chính.
- Native gọi `ioctl(TCGETS=0x5401)`, chỉnh `termios` hiện tại và gọi `ioctl(TCSETS=0x5402)`. Vùng `0xf58–0xf8c` xóa `CSIZE` và `PARENB`, đặt `CS8`, cập nhật `CBAUD`. Kết quả tĩnh xác nhận **8 data bits, parity disabled**.
- `CSTOPB`, `CRTSCTS`, `IXOFF`, `IXANY`, `VMIN` và `VTIME` được giữ theo cấu hình cổng trước khi mở. Mask `c_iflag=0xfffffa14` xóa `IXON`. Mask `c_oflag` xóa `OPOST`. Mask `c_lflag=0xffff7fb4` xóa `ICANON`, `ECHO`, `ECHONL`, `ISIG` và `IEXTEN`.
- **Đo trực tiếp trên INBOX310 (2026-12-07, `HARDWARE_VERIFIED`).** TCN Diagnostic mở thật `/dev/ttymxc1` với `TIOCEXCL` trong một phiên bảo trì đã được xác nhận và đọc `termios` kế thừa ngay trên FD của chính nó: 38400 baud, 8 data bits, không parity, **1 stop bit**, RTS/CTS tắt, IXON/IXOFF/IXANY đều tắt, VMIN 1, VTIME 0, noncanonical (`ICANON` tắt). Khớp hoàn toàn với phân tích tĩnh ARM ở trên. Không có thay đổi cấu hình nào được thực hiện — chỉ đọc. Chi tiết: [reports/hardware/uart-termios.json](../reports/hardware/uart-termios.json), [giai đoạn 3C](PHASE-3C-HARDWARE-QUERY.md).

## Frame và checksum

`$$$ + payload + checksum + %%%`. Các lệnh trong APK dùng payload dạng `|code|field1|…|`. Checksum cộng mã từng Java `char` trong payload, tính cả các dấu `|`, rồi in số thập phân. Ví dụ `|B|` có tổng `124 + 66 + 124 = 314`. Không có CR/LF trong các frame dựng bởi `CommunicationCommon`.

APK ghi chuỗi bằng `getBytes()` và đọc bằng `new String(...)` theo charset mặc định. Nhánh RX `commondAnalyse` tách chuỗi frame nguyên vẹn bằng pipe và dispatch. SDK áp dụng envelope ASCII in được cùng checksum thập phân chính tắc cho hai chiều. Các frame RX 20 và 38 trong capture phù hợp với quy tắc này. Streaming parser tách frame rời hoặc nối liền, bỏ nhiễu trước header, tái đồng bộ ở header tiếp theo và đếm frame lỗi. Giới hạn 8192 byte bao gồm marker là mặc định SDK.

| Payload | Frame tham chiếu |
| --- | --- |
| `\|B\|` | `$$$\|B\|314%%%` |
| `\|C\|` | `$$$\|C\|315%%%` |
| `\|D\|` | `$$$\|D\|316%%%` |
| `\|E\|` | `$$$\|E\|317%%%` |
| `\|F\|` | `$$$\|F\|318%%%` |
| `\|G\|` | `$$$\|G\|319%%%` |
| `\|L\|30\|` | `$$$\|L\|30\|547%%%` |
| `\|L\|0\|` | `$$$\|L\|0\|496%%%` |

## Bảng lệnh TX

Các mẫu dưới đây là payload. Cột RX nêu mã liên quan trong nhánh nhận. Quan hệ yêu cầu–phản hồi và số frame trên mỗi yêu cầu chưa được đo trên bo.

| Mã | Payload hoặc trường sau mã | Chức năng quan sát trong APK | RX liên quan |
| --- | --- | --- | --- |
| A | `price, slot, method, extra` | Yêu cầu xuất. `2` MDB, `4` thẻ TCN, `5` thẻ ngân hàng mang số thẻ ở `extra`. `11` WeChat, `13` Alipay, `15` quà, `16` từ xa, `17` xác minh và `A` thanh toán khác dùng `extra` rỗng | Các nhánh kết quả `6–16` có cách gọi trong APK riêng. Không suy ra RX bằng cách sao chép trường method |
| B | `\|B\|` | Đọc thông tin thanh toán | `22`, `23`, `24` có nhánh đọc dữ liệu tương ứng |
| C | `\|C\|` | Đọc danh sách khay | `25` |
| D | `\|D\|` | Đọc nhiệt độ | `18` |
| E | `\|E\|` | Đọc thông tin phím | `30` key map. `20` là sự kiện phím |
| F | `\|F\|` | Đọc thông tin khác | `31` thời gian, phiên bản và ID máy là cặp dùng trong MOCK |
| G | `\|G\|` | Đọc số dư | `5` |
| H | `slot` hoặc `S, slot` | Chọn khay theo version gate | `27` xác nhận. `28` hủy. Các tín hiệu khác có thể đến cùng lúc |
| H | `K, key` hoặc `B, code` | Phím `10` xác nhận, `11` hủy qua `K`. Nhánh `B` nhập mã lấy hàng | Chưa có capture tương quan |
| I | `time` | Chỉnh thời gian phiên thao tác. `OnAdjustTimer` truyền `490`. Đơn vị wire chưa xác nhận | Chưa xác định |
| J | Không có | Xóa số dư | Chưa xác định |
| K | `amount` | Trả xu. Stock nối `String.valueOf(float)` | Nhánh nhận `3` liên quan trả xu |
| L | `30` hoặc `0` | Thông báo mạng kết nối hoặc mất kết nối | Chưa thấy ACK riêng trong dispatcher |
| M | `O` hoặc `C` | Bật hoặc tắt đèn | Chưa xác định |
| N | `C`, `H`, `S` | Làm lạnh, sưởi, tắt hai chế độ. Nhánh sưởi luôn dựng `H` | Chưa xác định |
| O | `id[, args…]` | Đọc tham số cấu hình | `35` mang dữ liệu cấu hình |
| P | `id[, args…]` | Ghi cấu hình hoặc kích hoạt thao tác theo ID | `36` được dùng cho phản hồi thao tác cấu hình |

### ID cấu hình O/P

ID dưới đây được lập từ các hàm dựng lệnh của `CommunicationCommon`. Với ID `1–69`, hình thức thông thường là `|O|id|` và `|P|id|value|`.

| ID | Nội dung theo thứ tự ID |
| --- | --- |
| 1–8 | Ngôn ngữ, cảm biến rơi toàn máy, escrow tiền giấy, thối xu, nhiệt độ 1, nhiệt độ 2, bật làm lạnh 1, bật làm lạnh 2 |
| 9–16 | Ngưỡng nhiệt trên, ngưỡng nhiệt dưới, hành vi khi khay tốt nhưng cảm biến rơi lỗi, số lỗi để khóa, trả tiền trực tiếp, trả tiền khi xuất lỗi, sấy kính, giá trị cảm biến rơi 1 |
| 17–24 | Giá trị cảm biến rơi 2, giá trị cảm biến rơi 3, số khay tối đa mỗi tủ, bật IC card, bật GPRS, trả tiền khi không bán, thời gian xóa số dư, thời gian dừng khi nhiệt độ ngoài ngưỡng |
| 25–32 | Ngưỡng dòng kẹt, bật xuất qua app, tùy chọn khóa khi đầy nhật ký, cấm nhận tiền giấy khi thiếu tiền thối, chế độ máy cà phê, tổng số tủ, loại POS, khay nạp tiền |
| 33–41 | Thời gian rung, số động cơ rung, ngoài phục vụ, hiển thị lựa chọn thanh toán, dừng khay không tặng hàng, chế độ nhả tiền giấy, điều khiển từ xa, bật Alipay, bật WeChat |
| 42–51 | Lỗi checksum của xu, tiền giấy, thẻ 1, thẻ 2, thời gian gửi, thời gian lưu, RAM lưu, RAM gửi, vị trí dấu thập phân, tủ chính. `P 42` có biến thể trống |
| 52–62 | Độ nhạy cảm biến 1–3, loại đầu ra báo động, thời gian báo động, bật báo động, cảnh báo bật/tắt điện, bật drive, drive 12×8 hoặc 10×8, có thang nâng, sector IC |
| 63–69 | Lỗi giao tiếp thanh toán, mã lỗi thanh toán, bật loại tiền giấy, bật loại xu, ngưỡng hiển thị thiếu tiền thối, mức tiền nhận tối đa, mệnh giá tiền giấy ngoài MDB. `P 63` và `P 64` ghi `0` |
| 70–76 | Cảm biến rơi, sức chứa, tồn kho, trạng thái vận hành, giá, số lượng bán, doanh thu theo khay. O mang `slot`. P mang `slot,value` hoặc `start,end,value` |
| 77 | Key map. O đọc toàn bộ hoặc theo phím. P ghi chuỗi map hoặc dạng xóa map |
| 78–82 | Không thấy hàm dựng O/P tương ứng trong lớp này |
| 83 | Domain của mã QR gộp. Hàm đọc dựng `P 83` không kèm giá trị. Hàm ghi dùng `P 83 address` |
| 84–91 | Domain, APN, ba số điện thoại báo động, mật khẩu trả lời cuộc gọi, xung khay 100, khóa IC. Bảng chỉ ghi ID và chức năng |
| 92–93 | P xóa số dư tiền giấy hoặc bản ghi bán hàng |
| 94 | Mã hàng. O mang `start,end`. P thêm `code` |
| 95 | O đọc khóa AES. Chỉ ghi nhận ID. SDK không cung cấp thao tác này |
| 96 | P thử động cơ, mang `slot` |
| 97 | O đọc thời gian. P ghi thời gian |
| 98 | P mang `ENTER` hoặc `EXIT` cho chế độ nạp tiền |
| 99–100 | O đọc cấu hình tặng/gộp khay. P mang cặp khay nguồn/đích tương ứng |

SDK có builder định kiểu cho B–H (hai dạng chọn khay), L và A/16. Bảng mở rộng ghi nhận lệnh của APK để đối chiếu, ngoài luồng thao tác SDK.

## Bảng phản hồi và sự kiện RX

Chỉ số dữ liệu dưới đây tính sau mã RX. Ví dụ trong `|27|11|12.50|`, `11` là dữ liệu đầu tiên. Chỉ số trong source gọi `split` trên wire nguyên vẹn là `strarr[2]`. Bảng bao phủ các nhánh dispatch thực tế, kể cả các nhánh lớp nhận chuyển lên handler hoặc mới biết một phần cấu trúc.

| Mã | Hành vi hoặc dữ liệu đọc trong APK |
| --- | --- |
| 1, 2 | Tiền xu / tiền giấy đưa vào. Số tiền được báo, số dư |
| 3, 4 | Thối xu / thối tiền giấy. Số tiền được báo, số dư |
| 5 | Số dư ở trường đầu tiên. Predicate dùng hằng có giá trị `"5"` |
| 6, 7, 8, 9 | Kết quả gắn nhãn tiền mặt, WeChat, Alipay, quà trong handler |
| 10 | Kết quả được handler gắn nhãn xuất từ xa |
| 11 | Kết quả được handler gắn nhãn lấy hàng bằng mã. Predicate dùng hằng WeChat có giá trị `"11"` |
| 12, 13 | Kết quả được handler gắn nhãn thẻ ngân hàng 1/2. `13` dùng hằng Alipay trong predicate |
| 14, 15 | Kết quả được handler gắn nhãn thẻ TCN offline/online. `15` dùng hằng quà trong predicate |
| 16 | Kết quả được handler gắn nhãn thanh toán khác. Predicate dùng hằng xuất từ xa có giá trị `"16"` |
| 17 | Nhánh VERIFY đọc hai số nguyên. Ý nghĩa từng số và quan hệ với lệnh cần capture |
| 18 | Thông tin nhiệt độ. APK chuyển chuỗi trường, chưa xác minh sơ đồ và đơn vị với bo |
| 19 | Trạng thái cửa. `C` là đóng, các giá trị khác vào nhánh mở |
| 20 | Sự kiện phím, đọc hai trường số. Cập nhật thời điểm phím gần nhất |
| 21 | Hằng mang tên timeout, chuyển các trường lên handler. Ý nghĩa từng trường chưa xác minh |
| 22 | Thông tin tiền giấy. Dùng `strarr[3..6]` cho decimal point, scale factor, amount và production info. Phần sau chứa các mục mệnh giá |
| 23 | Thông tin xu. Dùng `strarr[2..5]` cho decimal point, scale factor, amount và production info. Phần sau chứa các mục mệnh giá |
| 24 | Thông tin đầu đọc thẻ, chuyển các trường |
| 25 | Thông tin khay. Trường lần lượt là giá trị đầu chưa rõ ngữ nghĩa, slot, giá, sức chứa, tồn, trạng thái vận hành, cảm biến rơi, lượng bán, doanh thu, mã hàng |
| 26 | Thông tin hiển thị số, chuyển các trường |
| 27 | Xác nhận chọn khay. Hai trường đầu là slot và giá |
| 28 | Hủy thanh toán và xóa cờ chọn. Đọc slot, chuyển các trường còn lại |
| 29 | Hoàn tiền. Đọc slot, chuyển các trường còn lại |
| 30 | Key map. Dữ liệu sau dấu `~` đầu tiên gồm các nhóm `key\|price\|slot…`, phân cách bằng `~` |
| 31 | Thời gian, phiên bản bo, ID máy. Handler lưu phiên bản và ID từ `strarr[3]` và `strarr[4]` |
| 32 | Thông tin tổng bán hàng. Chuyển chuỗi nguyên frame |
| 33 | Thông tin lỗi khay. Hai trường đầu là slot và mã/trạng thái lỗi |
| 34 | Cấm thao tác. Trường đầu `H` khiến APK báo thất bại nội bộ nếu đang xuất |
| 35 | Dữ liệu cấu hình. Handler phiên bản mới lấy ID và giá trị. Nhánh cũ dùng ID yêu cầu đang chờ và đọc giá trị |
| 36 | Phản hồi cấu hình. Đọc số đầu tiên. `98` được dùng để chuyển trạng thái nạp tiền nội bộ |
| 37 | Chọn hàng khi mất mạng theo tên hằng trong APK. Đọc số đầu tiên nếu có |
| 38 | Thông báo trạng thái máy. `15` đánh dấu cửa mở, `1` đánh dấu cửa đóng, `4` hủy việc chọn và phát thất bại nội bộ nếu đang xuất. Các nhánh UI quan sát thêm `3,5,9,10,13,17,18,19,20` |
| 39 | Dữ liệu QR gộp. APK chuyển nội dung hoặc lấy đoạn có chiều dài dự kiến |

### Đối chiếu sự kiện RX 20 và 38

`CommunicationCommon.java:3357–3369` cập nhật `m_lastKeyTime` cho mã 20, chuyển hai trường số vào `Message.arg1/arg2` và giữ mảng gốc trong `obj`. Mẫu `20|16|0` chỉ xác nhận giá trị hai trường. Chưa xác định phím vật lý hoặc ngữ nghĩa của `16/0`.

`CommunicationCommon.java:3549–3571` đọc subtype 38 từ `strarr[2]`. Với `1`, APK xóa cờ mở cửa và cờ chọn. Với `15`, APK đặt cờ mở cửa và hủy chọn. Với `4`, APK hủy chọn và có thể tạo thông báo thất bại nội bộ khi đang xuất. Sau nhánh tùy theo subtype, APK chuyển `what=38`, subtype qua `arg1` và mảng gốc qua `obj`.

| Subtype RX 38 | Hành vi trong source |
| --- | --- |
| 1 | `HandlerThreadVend.java:3588–3597` dùng trường đầu sau subtype (`strFrame[3]`) làm số dư nếu phù hợp, phát UI 90 và hủy trạng thái đang chọn. |
| 14 | `CommunicationCommon` chuyển sự kiện lên handler. Đoạn `HandlerThreadVend.java:3588–3625` không có nhánh riêng. Ý nghĩa vẫn `UNKNOWN`. |
| 17 | Handler phát UI 107 với tham số 17. `MainAct.java:1211–1217` hiển thị `m_RestockWithOnekey` nếu đã khởi tạo. |
| 18 | Handler phát UI 107 với tham số 18. `MainAct` đóng hộp thoại đó. Ý nghĩa tín hiệu phía bo vẫn `UNKNOWN`. |

Diagnostic xử lý RX 20/38 qua dispatcher cả khi chờ C/D và khi UART đã được cấp lease nhưng chưa có truy vấn. Log Diagnostic giữ mã, checksum và subtype 38. Các sự kiện này không hoàn tất C/D hoặc chốt kết quả xuất. SDK giữ chính sách khóa phiên xuất về `UNKNOWN` khi nhận biến cố 38/1, 38/4 hoặc 38/15 trong phiên đang hoạt động.
Các mã `32/33` ở đầu frame có nghĩa tổng bán hàng và lỗi khay. Giá trị `32/33` ở `Message.arg1` là cách APK biểu diễn thành công/thất bại sau khi decode. Tên các hằng `COMMAND_TOTAL_SLOT_NUMBER` và `COMMAND_SHIPPING` trong lớp có số trùng với nhánh thực tế `17` và `31`. Bảng ưu tiên hành vi của dispatcher và consumer.

## Xuất từ xa, giá và gating phiên bản

1. Stock `shipWithRemout(price, slot)` dùng khay hiện hành nếu đã chọn đúng slot. Trường hợp còn lại ghi nhớ yêu cầu rồi gửi H. `27` phải mang slot trùng theo so sánh số nguyên. Khi đang chờ xuất, `shipWithPayType` dùng giá đã lưu từ yêu cầu.
2. `TcnVendIF.isVersionMoreThan22()` bỏ dấu chấm trong phiên bản bo. Với Common, chuỗi bắt đầu bằng `16055` và chuyển được sang số `<= 1605522` dùng `|H|slot|`. Các trường hợp còn lại dùng `|H|S|slot|`, kể cả giá trị lỗi trong gate stock. Phiên bản được lấy từ RX `31`. Phiên bản APK và số hiệu TCN161114 chưa xác định giá trị RX này.
3. Gate sửa hàng loạt dùng ngưỡng `< 1605522` cho nhóm cùng tiền tố. Gate trì hoãn báo lỗi xét các tiền tố `16055.2`, `16055.3`, `16055.4`, `16055.5` trong phiên bản gốc có dấu chấm.
4. TX xuất từ xa là `|A|price|slot|16||`. Giá stock chấp nhận ít nhất một chữ số, có thể có dấu chấm và 0–2 chữ số sau dấu chấm. Giá chuỗi được giữ nguyên. Đơn vị tiền, quy đổi và các quy tắc cài đặt giá theo máy chưa được xác minh.
5. Cả nhánh `10` và `16` của `commondAnalyse` đọc `strarr[2]` là giá, `strarr[3]` là slot, `strarr[4]` là trạng thái. So sánh chuỗi chính xác với `"1"` sinh `arg1=32`. Nhánh còn lại sinh `arg1=33`. Guard là `strarr.length > 4` cho `10` và `> 5` cho `16`. Với envelope chuẩn, phần tử checksum sau dấu pipe cuối đã cho đủ sáu phần tử trong phép split của APK. SDK yêu cầu trường status thực sự hiện diện và có nội dung.
6. `HandlerThreadVend` chuyển `10` thành nhóm kết quả Remote và `16` thành Other Pay. `sendMessageShipResultFail` cũng có thể tự tạo message nội bộ `10` khi phương thức yêu cầu là `16`. Vì vậy phải thấy raw RX mới xác định nhánh wire phát thật trên TCN161114. Không có mã lỗi cụ thể nào được suy ra từ các giá trị khác `1`.

## Timer và state machine của SDK

| Nguồn | Hành vi |
| --- | --- |
| Stock, `startCmdGetDataTimer` | Đợi 3000 ms rồi hỏi key/slot, lặp mỗi 10000 ms cho tới điều kiện dừng |
| Stock, `startDataTimer` | Sau 6000 ms kể từ bản ghi khay gần nhất, phát message nội bộ `25/-99` nếu số bản ghi không đổi |
| Stock, `isCanShip` | Yêu cầu cách thời điểm phím gần nhất hơn 3000 ms trong những call site dùng guard này |
| Stock, `OnShipFailureWithMedthod` | Trì hoãn báo thất bại nội bộ 4000 ms trên nhóm phiên bản mang gate lỗi |
| Stock, timer hiệu lực thanh toán | Giá trị từ cấu hình lưu, đếm xuống mỗi 1000 ms. Kết thúc phiên dùng H/K/11 hoặc H/1001 tùy version |
| SDK/MOCK | Đồng hồ đơn điệu do caller truyền. Simulator đặt 3000 ms cho cửa sổ chọn và 15000 ms cho kết quả xuất. Đây là thời hạn phần mềm của simulator, chưa xác định giới hạn phần cứng |

`IDLE → SELECTING → SELECTED → VENDING → SUCCESS/FAILED`. Frame `27` hợp lệ phải cùng khay. Caller gọi `vendSelected` trong cửa sổ lựa chọn để lấy duy nhất một frame A, và session chuyển sang `VENDING` trước khi trả frame. Chỉ RX `10/16` cùng khay và cùng giá theo giá trị thập phân mới chốt kết quả, đồng thời giữ nguyên giá gửi ban đầu. RX có mã/slot phù hợp nhưng thiếu status hoặc sai định dạng giá dẫn tới `UNKNOWN`. Tín hiệu hủy cửa/chọn, cấm thao tác và mất transport trong phiên cũng dẫn tới `UNKNOWN`. Hết thời hạn local dẫn tới `TIMEOUT`. Frame đến sau hạn không thay đổi kết quả.

Một session xử lý tuần tự trên một owner thread. Bên gọi giữ ID yêu cầu ổn định. Session giữ lịch sử ID và các khay đã phát A trong bộ nhớ. Sau khi chốt, chỉ yêu cầu mới cho khay khác có thể bắt đầu trong cùng session. Giới hạn này tránh nhận nhầm phản hồi muộn do Common chưa có trường ID tương quan. `TIMEOUT` và `UNKNOWN` khóa session cùng mọi đường retry. Lịch sử bộ nhớ không thay thế đối soát sau khi khởi động lại.
