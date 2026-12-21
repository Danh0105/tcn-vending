# Innovative Technology CBA9 trên INBOX310

**Cập nhật 19/12/2026.** Người vận hành xác nhận hộp tiền CBA9 hoạt động bình thường trên bo mạch chính mới. Địa chỉ IP hiện tại của INBOX310 là `192.168.1.218`. Chưa xác định nguyên nhân sự cố trên bo cũ.

**Cập nhật 17/12/2026.** [Báo cáo tờ 20.000đ bị trả và bản vá 0.3.5](../reports/hardware/common-cash-diagnostics/CBA9-20261217.md) ghi lại phiên thử trên máy thật, phản hồi RX22 chưa xác thực và các bước phân biệt lỗi nhận dạng với khóa mệnh giá trên MDB. Các mục Phase 12C và Phase 13 bên dưới mô tả những đợt kiểm tra trước đó.

Phase 13 đã cô lập UART của Mainboard để kiểm thử đọc độc lập. Kết quả VPS và UART chỉ chứng minh điều kiện bảo trì. Cần đối chiếu đường dây, phản hồi và trạng thái tờ tiền để xác minh giao thức CBA9. [Báo cáo Phase 13](../reports/hardware/common-cash-diagnostics/PHASE-13.md)

Phase 12C chuẩn bị hai phiên đọc độc lập qua mainboard TCN161114. RX22/RX23, nếu xuất hiện, chỉ mô tả dữ liệu thanh toán do bo báo. RX5 chỉ là số dư nguyên bản. Chưa có kết quả B/G thật trong Phase 12C hay bằng chứng CBA9 đã nhận, giữ hoặc stack tờ tiền. [Báo cáo Phase 12C](../reports/hardware/common-cash-diagnostics/PHASE-12C.md)

| Thuộc tính | Bằng chứng |
| --- | --- |
| Bộ nhận | Innovative Technology Ltd. CBA9, serial CBA18032691, do người vận hành đọc trên máy |
| Tem xanh trên thân CBA9 (ảnh người vận hành, 17/12/2026) | Serial `CNS4713671`, tuần 16 năm 2018, firmware 3.76. `INTERFACE MDB`, `DATASET CNY06K16`. Bảng kênh: kênh 1–6 = 1, 5, 10, 20, 50, 100; kênh 7–8 = 0. Tem ghi cấu hình xuất xưởng. Chưa đọc trực tiếp dataset đang nạp. Serial trên tem khác serial ghi ở dòng trên, cần đối chiếu. |
| Nguồn và đầu nối | 12 V DC, đầu nối 16 chân. Tài liệu ITL ghi dải nguồn 10,8–13,2 V, đỉnh dòng CBA9 1,5 A. Tín hiệu trên giắc thay đổi theo chế độ giao tiếp. |
| Chế độ có thể hỗ trợ | SSP/eSSP, MDB, ccTalk, Parallel, Pulse. Tài liệu còn liệt kê CC4, SIO/SI2 và Binary cho dòng sản phẩm. Chế độ và dataset của thiết bị này chưa được xác định. |
| Trả tiền | Phần tùy chọn recycler thuộc cấu hình riêng. CBA9 được xác nhận có khả năng giữ một tờ trong escrow theo chế độ được mô tả trong manual. Trả tờ escrow và trả tiền thừa từ hộp là hai khả năng khác nhau. |

[ITL CBA9 Range User Manual, tr. 15–16, 30–42, 58–60](https://www.innovative-technology.com/wp-content/uploads/CBA9-Range-User-Manual-v1-1.pdf)

## Hai đường kết nối còn khả dĩ

| Đường | Dấu vết |
| --- | --- |
| CBA9 → TCN161114 → INBOX310 | APK stock xử lý tiền giấy trên luồng Common qua `CommunicationCommon` và `HandlerThreadVend`. Bản sao cấu hình đặt `MAINDEVICE=/dev/ttymxc1`. Mã nguồn xác nhận kiến trúc mà stock hỗ trợ. Chưa capture RX 2 khi đưa tiền trên máy này. |
| CBA9 → adapter MDB/serial/USB → INBOX310 | Stock có `MdbControl.initialize` gọi `openSerialPortMDB("DEVICEMDB", "MDBBAUDRATE")` khi `isCashPayOpen()` đúng. Bản sao cấu hình đặt `isopencash=false` và thiếu giá trị `DEVICEMDB`. Manual yêu cầu IF5 nếu CBA9 dùng MDB. |

`SERVERDEVICE=/dev/ttymxc2` trong `research/backup/config/com.tcn.vending_preferences.xml` là cấu hình cổng server của stock. Kiểm tra thụ động trên INBOX310 tại `192.168.1.108` thấy app vend giữ `ttymxc1`, còn `ttymxc2` không có holder và TX/RX đều bằng 0. **Đính chính:** `ls -la /dev/ttymxc2` trên thiết bị thật (`192.168.1.166`, 2026-12-10) cho thấy cổng này thuộc nhóm `gps` (`crw-rw-rw- system gps`), không phải một cổng ứng viên cho cash. Số TX/RX=0 trên `ttymxc2` chỉ xác nhận GPS không hoạt động lúc đo, **không** còn được dùng làm bằng chứng "không có thiết bị cash" như ghi trước đây trong `FUNCTIONAL-PARITY-MATRIX.md` (D-09) — mục đó cần đọc cùng phần dưới.

## Đường thứ ba mới phát hiện: SC16IS7x2 (`/dev/ttyES0`, `/dev/ttyES1`)

`cat /proc/tty/drivers` trên thiết bị thật liệt kê driver `sc16is7x2` cấp node `/dev/ttyES0`.."`/dev/ttyES1` (major 254, minor 0–7) — một chip cầu SPI-sang-UART-đôi gắn ngoài, **chưa từng được ghi nhận** trong các đợt kiểm tra trước. Không tiến trình nào (`/proc/[0-9]*/fd`) đang mở hai cổng này tại thời điểm kiểm tra.

`cat /proc/tty/driver/sc16is7x2` trước khi đo (baseline tích lũy từ lúc boot): cả hai cổng `tx:0 rx:128 brk:2 oe:2`. Sau 10 giây đọc thụ động bằng `cat /dev/ttyESx > file` (không ghi gì vào cổng):

| Cổng | Δtx | Δrx | Δbrk | Δoe | Byte thật ghi được vào file |
| --- | --- | --- | --- | --- | --- |
| ttyES0 | +717 248 | +717 376 | +11 209 | +11 209 | **0** |
| ttyES1 | +727 040 | +727 168 | +11 362 | +11 362 | **0** |

Bốn con số tăng cùng tỷ lệ trong 10 giây nhưng `cat` không ghi được byte nào vào file đầu ra ở cả hai cổng, kể cả cổng không ai mở. Đây **không giống** một khung giao thức tiền mặt bình thường (CBA9/Common đều gửi khung ngắt quãng, không phải dòng liên tục ~70 KB/giây với tỷ lệ lỗi break/overrun ~1,5% không đổi) và cũng không phải bằng chứng xác nhận có hoặc không có thiết bị cash đang nói chuyện qua đây — số liệu này chỉ được ghi lại nguyên trạng, **không suy ra kết luận** theo đúng yêu cầu không bịa kết quả kiểm thử của MASTER TASK. Khả năng hợp lý nhất là dây tín hiệu của chip này đang hở/thả trôi hoặc baud rate cấu hình sai gây lỗi liên tục ở lớp điện, nhưng cần đo bằng oscilloscope hoặc logic analyzer để xác nhận — việc này chưa thực hiện được qua ADB.

## Bằng chứng cần để kết luận

SDK có bộ giải mã riêng cho TCN MDB Bridge Protocol. `ttymxc3` là ứng viên chưa xác minh đường dây. Hai cổng `ttyES` tiếp tục khóa vì dấu hiệu lỗi driver đã quan sát. RX `48` đủ trường, checksum đúng và status `00` cho biết bridge báo có bộ nhận giấy. CBA9 và trạng thái tờ tiền vẫn cần đối chiếu tại máy. [Discovery](TCN-MDB-DISCOVERY.md)

1. Lần theo dây 16 chân đến nhãn cổng của bo hoặc adapter. Ghi lại mã phụ kiện như IF5 nếu có, vị trí đầu dây và ảnh tem.
2. Xác nhận dataset tiền tệ, mệnh giá, chế độ kết nối từ tài liệu cấu hình hiện hành hoặc phép đọc đã được duyệt. Manual mô tả thao tác người vận hành bấm đúp nút đỏ để xem số nháy chỉ giao thức hiện tại. Nhấn giữ là thao tác chuyển chế độ. Ghi số nháy và trạng thái bezel; manual minh họa một nháy cho SSP.
3. Sau xác nhận của người vận hành, thu một lượt có tờ tiền đã biết mệnh giá và quan sát vật lý xem tờ đang giữ, được trả hay vào hộp. So khớp timestamp với Common RX và log đầu nhận. Nếu không có Common RX tương ứng, tiếp tục kiểm tra nhánh dây và thiết bị đang sở hữu cổng.
4. Mở vỏ máy, tìm chip cầu SPI-UART (nhãn thường là NXP/SC16IS752 hoặc tương đương) trên bo mạch và lần theo hai cặp chân UART của nó ra đầu nối nào — xác định xem `ttyES0`/`ttyES1` có nối tới giắc 16 chân của CBA9 hay tới một thiết bị khác hoàn toàn (ví dụ modem, máy in, cổng mở rộng). Đây là cách duy nhất để biết dòng tín hiệu nhiễu đo được ở trên có liên quan đến CBA9 hay không.

Manual ITL mô tả SSP/eSSP ở cấp giao tiếp và cung cấp bộ đặc tả SDK theo yêu cầu. Cần đặc tả đúng chế độ/dataset trước khi ánh xạ trực tiếp các mã poll, stack và error. Giai đoạn này sử dụng dữ liệu sẵn có, giữ nguyên firmware và cấu hình bộ nhận.

Manual còn liệt kê mã đèn cho kẹt tờ, nguồn và checksum. Mã đèn này phục vụ quan sát tại máy. Đối chiếu với tín hiệu báo lỗi của Common hoặc giao thức CBA9 cần capture riêng. [ITL User Manual, tr. 46–49 và 56](https://www.innovative-technology.com/wp-content/uploads/CBA9-Range-User-Manual-v1-1.pdf#page=46)
