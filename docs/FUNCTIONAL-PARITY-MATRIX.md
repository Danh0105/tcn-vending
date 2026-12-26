# Functional Parity Matrix — TCN Vending Pro

Đối chiếu từng chức năng của phần mềm TCN gốc (`com.tcn.vending` `v2.1.1712.2701`, decompile tại
`research/protocol-analysis/`, `research/decompiled/`) với hệ thống mới đang xây trong repo này,
theo khung 8 module A–H của MASTER TASK.

## Cập nhật Phase 13

| Luồng | Bằng chứng |
| --- | --- |
| Bảo trì tiền mặt | `TEST_VERIFIED` cho khóa tạo/dispatch đồng thời và bảo toàn pending qua restart. VPS đã bật gate cho `inbox310-1`. |
| Sổ tiền mặt và CASH TEST | `SOURCE_CONFIRMED` cho giải mã Common và `TEST_VERIFIED` cho đối soát số dư, replay, khởi động lại, báo hoàn và chốt ca dựa trên bằng chứng giao hàng. |
| Tiền giấy và thanh toán Customer | Chờ xác minh đường dây, đơn vị tiền, trạng thái tờ tiền và quy trình thu hồi hoặc đối soát. |

[Báo cáo Phase 13](../reports/hardware/common-cash-diagnostics/PHASE-13.md)

## Phương pháp

- Nguồn đối chiếu chính: `research/protocol-analysis/**/*.java` (mã Java decompile từ APK gốc,
  liệt kê tại `research/protocol-analysis/file-index.txt`), `research/decompiled/*/resources/AndroidManifest.xml`,
  `research/backup/config/*.xml` (cấu hình thật xuất từ máy), và các tài liệu giao thức đã có:
  [TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md), [TCN-MOTOR-PROTOCOL.md](TCN-MOTOR-PROTOCOL.md).
- Đối chiếu hệ thống mới: mã trong `apps/android-vending/`, `apps/android-diagnostic/`,
  `packages/tcn-protocol/`, `apps/admin-web/`, cùng bằng chứng trong `reports/` và `docs/PHASE-*.md`.
- **Không bịa lệnh UART hoặc kết quả kiểm thử.** Khi chưa đọc đủ sâu một lớp stock để xác nhận hành
  vi (không chỉ tên lớp), mục đó được đánh dấu `UNKNOWN` và ghi rõ phần còn thiếu, thay vì suy diễn.
- `protocolbjs/*` (`MachineInfo.java`, `ControllerBjs.java`, …) thuộc một họ giao thức bo khác
  (BJS), **không phải Common** mà TCN161114/INBOX310 đang dùng. Các lớp này được loại khỏi phạm vi
  đối chiếu trừ khi ghi chú riêng.

### Thang trạng thái triển khai

Thang có thứ tự tăng dần theo mức độ sẵn sàng của **hệ thống mới**, không phải của bản gốc:

| Trạng thái | Ý nghĩa |
| --- | --- |
| `UNKNOWN` | Chưa rõ cả hành vi giao thức/bo và lớp stock liên quan. |
| `NOT_IMPLEMENTED` | Hành vi/giao thức có thể đã rõ hoặc có lớp stock, nhưng hệ thống mới **chưa xây** gì cho chức năng này. |
| `SOURCE_CONFIRMED` | Đã xác định lớp/mã nguồn stock và (nếu có) lệnh giao thức liên quan qua phân tích tĩnh, nhưng hệ thống mới chưa xây hoặc chưa kiểm chứng trên bo. |
| `PARTIAL` | Hệ thống mới đã có một phần (UI, dữ liệu, hoặc đường gọi) nhưng chưa đầy đủ hoặc chưa xác minh hết. |
| `IMPLEMENTED` | Hệ thống mới đã xây đầy đủ cho phạm vi đã định, chạy được, có thể còn thiếu xác minh hardware. |
| `HARDWARE_VERIFIED` | Đã chạy và xác nhận trên INBOX310/TCN161114 thật, có bằng chứng log/report cụ thể. |

### Tổng quan theo module

| Module | Số chức năng | HARDWARE_VERIFIED | IMPLEMENTED | PARTIAL | SOURCE_CONFIRMED | NOT_IMPLEMENTED | UNKNOWN |
| --- | --- | --- | --- | --- | --- | --- | --- |
| A — Doanh thu & tiền mặt | 7 | 0 | 0 | 1 | 6 | 0 | 0 |
| B — Sản phẩm | 9 | 1 | 0 | 1 | 6 | 0 | 1 |
| C — Phần cứng | 13 | 6 | 0 | 1 | 2 | 0 | 4 |
| D — Kết nối & thanh toán | 11 | 0 | 0 | 3 | 4 | 4 | 0 |
| E — Bảo mật & quản trị | 10 | 1 | 0 | 1 | 3 | 3 | 2 |
| F — Hệ thống | 12 | 1 | 1 | 2 | 4 | 2 | 2 |
| G — Tình trạng máy | 10 | 2 | 1 | 4 | 1 | 1 | 1 |
| H — Giao diện khách hàng | 9 | 1 | 0 | 3 | 0 | 5 | 0 |
| **Tổng** | **81** | **12** | **2** | **16** | **26** | **15** | **10** |

Khớp 1:1 với 81 mục chi tiết ở các mục bên dưới và với `apps/android-admin/.../FunctionCatalog.java`
(bản rút gọn trên máy của chính ma trận này). Cập nhật cả ba nơi khi một chức năng đổi trạng thái.

---

## Module A — Doanh thu và tiền mặt

### A-01 — Thông tin doanh thu
- **Nguồn stock:** `background/SalesDataActivity.java`, `funcommon/db/Sell.java`
- **Giao thức hardware:** Không trực tiếp qua UART; tổng hợp từ lịch sử giao dịch đã lưu cục bộ (kết quả RX `10`/`16` của mỗi lượt bán, xem [TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md#bảng-phản-hồi-và-sự-kiện-rx))
- **Dữ liệu đầu vào:** Bản ghi giao dịch (`Sell` table): thời điểm, khay, giá, phương thức, kết quả
- **Dữ liệu đầu ra:** Tổng doanh thu, số giao dịch, theo ngày/ca
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp — chỉ đọc/tổng hợp dữ liệu đã lưu, không chạm phần cứng
- **Điều kiện nghiệm thu:** Màn hình admin khớp tổng doanh thu với ≥3 giao dịch `HARDWARE_VERIFIED` đã có trong `reports/`
- **Bằng chứng hiện có:** Chưa có màn hình; có bằng chứng giao dịch thật đơn lẻ trong `reports/hardware/motor-test/`, `reports/phase-4-test-results.txt`

### A-02 — Tổng hợp giao dịch
- **Nguồn stock:** `funcommon/db/Sell.java`, `funcommon/vend/controller/VendDBControl.java`, `VendSaveControl.java`
- **Giao thức hardware:** Không trực tiếp — ghi lại kết quả đã nhận từ RX `10`/`16`
- **Dữ liệu đầu vào:** Mỗi lượt vend đã chốt (thành công/thất bại)
- **Dữ liệu đầu ra:** Danh sách giao dịch lọc theo khay, thời gian, kết quả
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Danh sách khớp 1:1 với lịch sử lệnh trong `data.json` của VPS (`apps/admin-web/server.js`) cho cùng khoảng thời gian
- **Bằng chứng hiện có:** VPS đã lưu lịch sử lệnh (`GET /api/devices/:deviceId`) nhưng chưa có tầng "giao dịch doanh thu" tách riêng khỏi hàng lệnh kỹ thuật

### A-03 — Thống kê theo thời gian
- **Nguồn stock:** `background/SalesDataActivity.java`
- **Giao thức hardware:** Không trực tiếp
- **Dữ liệu đầu vào:** A-02 lọc theo khoảng ngày/giờ
- **Dữ liệu đầu ra:** Biểu đồ/bảng theo giờ, ngày, tháng
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Tổng theo khoảng thời gian khớp tổng A-01 cho cùng khoảng
- **Bằng chứng hiện có:** Chưa có

### A-04 — Thống kê theo phương thức thanh toán
- **Nguồn stock:** `funcommon/db/Sell.java` (trường phương thức), `funcommon/vend/def/TcnPayDef.java`
- **Giao thức hardware:** Phương thức mã hóa trong trường `method` của lệnh `A` (`2` MDB, `4`/`5` thẻ, `11` WeChat, `13` Alipay, `15` quà, `16` từ xa, `17` xác minh — xem bảng lệnh TX trong [TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md))
- **Dữ liệu đầu vào:** A-02 lọc theo `method`
- **Dữ liệu đầu ra:** Doanh thu/số lượng theo từng phương thức
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Mọi giao dịch `method=16` (xuất từ xa) hiện có trong VPS phải xuất hiện đúng nhóm "từ xa"
- **Bằng chứng hiện có:** Toàn bộ giao dịch thật tạo ra tới nay đều có `method=16` (xuất từ xa qua VPS) — chưa có giao dịch thuộc phương thức khác để đối chiếu

### A-05 — Chốt ca và thu tiền mặt
- **Nguồn stock:** `background/PrepareMoney.java`
- **Giao thức hardware:** Có thể liên quan đọc số dư tiền mặt hiện tại (lệnh `G`, RX `5`) trước khi chốt — xem bảng lệnh TX
- **Dữ liệu đầu vào:** Số dư tiền mặt hiện tại, người thực hiện, thời điểm chốt
- **Dữ liệu đầu ra:** Biên nhận chốt ca, số tiền đã thu, số dư còn lại = 0 sau chốt
- **Trạng thái:** PARTIAL — Android Admin và Web Admin chốt ca trên sổ mô phỏng, lưu tiền kiểm đếm và chênh lệch.
- **Rủi ro:** Trung bình — sai sót ảnh hưởng đối soát tài chính thật
- **Điều kiện nghiệm thu:** Sau chốt ca, A-06 (reset bộ đếm) phải chạy đúng và lịch sử ca trước vẫn còn trong A-02
- **Bằng chứng hiện có:** [Giai đoạn 9](PHASE-9-REAL-CASH-PAYMENT.md) bổ sung chốt ca phần cứng theo bản ghi được đối soát. Chưa có lượt thu tiền thật được xác nhận trên máy.

### A-06 — Reset bộ đếm hộp tiền nhưng giữ lịch sử
- **Nguồn stock:** ID cấu hình `92`/`93` của `CommunicationCommon` — "P xóa số dư tiền giấy hoặc bản ghi bán hàng" (xem bảng ID O/P trong [TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md#id-cấu-hình-op))
- **Giao thức hardware:** `|P|92|...|` hoặc `|P|93|...|` — payload chính xác và RX ACK tương ứng **chưa capture trên bo thật**
- **Dữ liệu đầu vào:** Lệnh reset do quản trị kích hoạt sau khi đã chốt ca (A-05)
- **Dữ liệu đầu ra:** Bộ đếm phần cứng về 0; bản ghi A-02 không bị xóa
- **Trạng thái:** SOURCE_CONFIRMED (ID lệnh đã có trong bảng, chưa gửi thật)
- **Rủi ro:** Cao — gửi sai ID có thể xóa nhầm bản ghi bán hàng (`93`) thay vì chỉ số dư tiền giấy (`92`)
- **Điều kiện nghiệm thu:** Gửi `P|92|` trên bo thật, xác nhận RX ACK, xác nhận A-02 không mất dữ liệu sau lệnh
- **Bằng chứng hiện có:** Chưa có; cần phiên bench riêng, có xác nhận người vận hành trước khi gửi `P|92`/`P|93` thật (theo nguyên tắc "không tự động chạy motor/lệnh nhạy cảm khi chưa được phép")

### A-07 — Đối soát thanh toán
- **Nguồn stock:** `funcommon/db/ServerData.java`, `background/PaySettingActivity.java`, `funcommon/vend/server/ServerController.java`
- **Giao thức hardware:** Không trực tiếp — đối soát là so khớp giữa bản ghi cục bộ (A-02) và máy chủ
- **Dữ liệu đầu vào:** Giao dịch cục bộ + giao dịch ghi nhận phía máy chủ (VPS)
- **Dữ liệu đầu ra:** Danh sách khớp/lệch giữa hai nguồn
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Trung bình — sai sót có thể che lệch tài chính thật
- **Điều kiện nghiệm thu:** 100% giao dịch `HARDWARE_VERIFIED` trong `reports/` phải khớp bản ghi trong `data.json` của VPS
- **Bằng chứng hiện có:** VPS đã là nguồn ghi lệnh độc lập (`apps/admin-web/server.js`) nhưng chưa có bước đối soát tự động với lịch sử cục bộ trên máy

---

## Module B — Sản phẩm

### B-01 — Thông tin sản phẩm
- **Nguồn stock:** `funcommon/db/Goods_info.java`, `background/GoodsEdit.java`
- **Giao thức hardware:** Không trực tiếp; một phần trường trùng với RX `25` (giá, sức chứa, tồn, trạng thái vận hành, mã hàng theo khay)
- **Dữ liệu đầu vào:** Tên, mã hàng, giá, khay gán
- **Dữ liệu đầu ra:** Bản ghi sản phẩm hiển thị cho B-02…B-07 và cho Module H
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** CRUD sản phẩm phản chiếu đúng khay/giá đã đọc được qua RX 25 thật
- **Bằng chứng hiện có:** `reports/hardware/motor-test/inventory.json` (chỉ work-status/firmware, chưa có tên/ảnh/giá sản phẩm)

### B-02 — Cài đặt giá
- **Nguồn stock** — `CommunicationCommon.reqWriteSlotPrice(startSlotNo, endSlotNo, price)` trên INBOX310 firmware 17111.8.
- **Giao thức** — Đọc `|O|74|khay|` nhận `|35|74|giá|`. Phản hồi thiếu số khay nên chỉ gửi từng yêu cầu và dừng khi hết thời gian chờ. Ghi một khay bằng cách đặt hai đầu khoảng trùng nhau. Lần thử `|P|74|3|3|5|` nhận `|36|74|`.
- **Dữ liệu đầu vào:** Khay, giá mới
- **Dữ liệu đầu ra:** Giá cập nhật phản ánh trong RX 25 của khay đó
- **Trạng thái** — Đã thử hai chiều trên INBOX310 .94 với PriceSync. App ghi khay 03 từ 5 lên 6 và đọc lại 6. Sau khi người vận hành đổi về 5 trên bàn phím, màn hình khách tự cập nhật về 5. Xem [kết quả thử](INBOX94-PRICE-SYNC.md).
- **Rủi ro** — Sai giá ảnh hưởng trực tiếp doanh thu thật khi máy bán thật (MDB/thẻ). Khi thiếu xác nhận, đọc lại giá trước khi xử lý tiếp.
- **Điều kiện nghiệm thu:** Gửi `P|74|` trên bo thật, đọc lại RX 25 xác nhận giá đã đổi
- **Bằng chứng** — `reports/hardware/inbox94/price-frames2.log` ghi nhận bàn phím đổi khay 03 từ 5 lên 6. Trong `price03-checked.txt` phiên PID 8816 lúc 11:54:50 ngày 24/12/2026 theo giờ máy, công cụ gửi đúng một lệnh ghi. Đọc lại bằng O74 xác nhận khay 03 về 5 và giá 48 khay còn lại giữ nguyên. Chưa thử khởi động lại bo.

### B-03 — Hình ảnh sản phẩm
- **Nguồn stock:** `funcommon/media/ImageController.java`, `ImageVideoController.java`, `funcommon/fileoperation/FileOperation.java`
- **Giao thức hardware:** Không áp dụng (lưu trữ cục bộ/đồng bộ máy chủ, không qua UART)
- **Dữ liệu đầu vào:** File ảnh theo mã khay/SKU
- **Dữ liệu đầu ra:** Ảnh hiển thị ở Module B (admin) và Module H (khách hàng)
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Ảnh tải lên qua admin hiển thị đúng khay tương ứng ở giao diện khách hàng
- **Bằng chứng hiện có:** Chưa có

### B-04 — Quản lý SKU
- **Nguồn stock:** `funcommon/db/Goods_info.java`; ID cấu hình `94` ("Mã hàng", `O|94|start,end|`, `P|94|code|`)
- **Giao thức hardware:** `O|94|`/`P|94|` — chưa gửi thật
- **Dữ liệu đầu vào:** Mã SKU, tên, đơn vị
- **Dữ liệu đầu ra:** SKU gán cho khay (xem B-05/B-06)
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** SKU tạo trong admin đồng bộ đúng mã hàng đọc được từ `O|94|`
- **Bằng chứng hiện có:** Chưa có

### B-05 — Quản lý khay
- **Nguồn stock:** `background/SlotInfoModifyActivity.java`, `background/goods/GoodsSlotNoMap.java`
- **Giao thức hardware:** RX `25` ("Thông tin khay": slot, giá, sức chứa, tồn, trạng thái vận hành, cảm biến rơi, lượng bán, doanh thu, mã hàng) — `HARDWARE_OBSERVED` theo [TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md#đối-chiếu-giai-đoạn-3c) (đến chủ động theo chu kỳ bo, chưa xác nhận là phản hồi trực tiếp của một lệnh `C` cụ thể)
- **Dữ liệu đầu vào:** Danh sách khay vật lý (17–45 theo `inventory.json` hiện tại)
- **Dữ liệu đầu ra:** Cấu hình khay: bật/tắt, SKU gán, giá
- **Trạng thái:** HARDWARE_VERIFIED cho việc **đọc** work-status qua RX 25 (slot 17, `WorkStatus=0`); SOURCE_CONFIRMED cho việc **sửa** khay (chưa gửi `P` nào để đổi cấu hình khay)
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Màn hình quản lý khay hiển thị đúng 29 khay (17–45) với work-status khớp `reports/hardware/motor-test/inventory.json`
- **Bằng chứng hiện có:** `reports/hardware/motor-test/inventory.json`, `apps/android-vending/src/main/java/vn/tcn/vending/SlotInventory.java` (đọc snapshot tĩnh, không phải truy vấn RX 25 sống)

### B-06 — Ánh xạ sản phẩm với motor
- **Nguồn stock:** `background/goods/GoodsSlotNoMap.java`; `funcommon/vend/protocol/DriveControl/*` (board type 5/6/7, `BoardGroupControl`, `GroupInfo`)
- **Giao thức hardware:** Common (`P|96|slot|`, `H|slot|`) chỉ dùng **mã khay logic**. Theo [TCN-MOTOR-PROTOCOL.md](TCN-MOTOR-PROTOCOL.md#đường-gọi-stock): "Ánh xạ motor vật lý từ mã khay Common vẫn `UNKNOWN`" — driver nhiều bo (`DriveControl`) có địa chỉ (`getAddrSlotNo()`, `getBoardGrpNo()`) nhưng nhánh Common không mang trường địa chỉ driver này
- **Dữ liệu đầu vào:** Mã khay logic ↔ địa chỉ driver/board vật lý (chưa xác nhận có cần thiết trên TCN161114 hay không)
- **Dữ liệu đầu ra:** Bảng ánh xạ
- **Trạng thái:** UNKNOWN
- **Rủi ro:** Cao — ánh xạ sai có thể quay nhầm khay vật lý
- **Điều kiện nghiệm thu:** Vend 3 khay khác nhau, người vận hành xác nhận trực tiếp đúng khay vật lý rơi hàng mỗi lần
- **Bằng chứng hiện có:** Slot 17 đã xác nhận đúng khay vật lý qua `|A|…|17|16||` → RX10 `status=1` (xem Giai đoạn 5); các khay khác chưa test chéo

### B-07 — Quản lý tồn kho
- **Nguồn stock:** RX `25` trường "tồn" (inventory); `background/StockCapacityActivity.java`
- **Giao thức hardware:** RX `25`, `HARDWARE_OBSERVED`
- **Dữ liệu đầu vào:** Tồn kho ban đầu nhập tay hoặc đọc từ bo
- **Dữ liệu đầu ra:** Tồn kho hiện tại, cảnh báo hết hàng
- **Trạng thái:** PARTIAL — `SlotInventory.java` đọc work-status (còn hàng/hết hàng dạng boolean qua `WorkStatus`), chưa đọc trường tồn kho số lượng thật từ RX 25 sống
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Sau mỗi lượt vend thành công, tồn kho hiển thị giảm đúng 1 đơn vị cho khay đó
- **Bằng chứng hiện có:** `reports/hardware/motor-test/inventory.json`

### B-08 — Nhập hàng
- **Nguồn stock:** `background/ReplenishActivity.java`, `StockReplenishActivity.java`, `RestockWithOnekey.java`; ID cấu hình `72` (tồn kho, `P|72|slot,value|`)
- **Giao thức hardware:** `P|72|slot,value|` — chưa gửi thật
- **Dữ liệu đầu vào:** Khay, số lượng nhập
- **Dữ liệu đầu ra:** Tồn kho cập nhật (liên kết B-07)
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Nhập hàng qua admin cập nhật đúng số RX 25 đọc lại sau đó
- **Bằng chứng hiện có:** Chưa có

### B-09 — Đồng bộ dữ liệu máy chủ
- **Nguồn stock:** `funcommon/db/ServerData.java`, `funcommon/http/HttpControl.java`, `funcommon/ftp/FtpControl.java`
- **Giao thức hardware:** Không áp dụng — đồng bộ catalogue/giá với máy chủ, không qua UART
- **Dữ liệu đầu vào:** Toàn bộ B-01…B-08 cục bộ
- **Dữ liệu đầu ra:** Trạng thái đồng bộ, log xung đột
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Trung bình — đồng bộ sai có thể ghi đè dữ liệu catalogue đúng
- **Điều kiện nghiệm thu:** Đổi 1 giá trên admin VPS, xác nhận máy nhận đúng giá trị mới trong vòng 1 phút
- **Bằng chứng hiện có:** VPS (`apps/admin-web/server.js`) hiện chỉ đồng bộ **lệnh vend**, chưa đồng bộ catalogue sản phẩm/giá/tồn kho

---

## Module C — Phần cứng

Module này đã trưởng thành nhất; phần lớn bằng chứng đã có trong `docs/PHASE-3*.md`,
`docs/PHASE-4-MOTOR-CONTROL.md`, `docs/TCN-COMMON-PROTOCOL.md`, `docs/TCN-MOTOR-PROTOCOL.md`.

### C-01 — Mở khóa động cơ theo giao thức đã xác minh
- **Nguồn stock:** `CommunicationCommon.shipWithRemout`/`shipCmdRemout` (`funcommon/vend/protocol/communication/common/CommunicationCommon.java`)
- **Giao thức hardware:** `|A|price|slot|16||` (xuất từ xa) → RX `27` (chọn khay) → RX `10`/`16` (`status=1` = thành công)
- **Dữ liệu đầu vào:** Khay, giá (hiện dùng `"0"`)
- **Dữ liệu đầu ra:** Kết quả vend (`SUCCESS`/`UNKNOWN`/`TIMEOUT`)
- **Trạng thái:** HARDWARE_VERIFIED
- **Rủi ro:** Cao — chạy sai có thể làm hỏng motor/kẹt khay thật
- **Điều kiện nghiệm thu:** Đã đạt — khay 17, `RX kind 10 status=1`, xem Giai đoạn 5
- **Bằng chứng hiện có:** `apps/android-vending/src/main/java/vn/tcn/vending/VendController.java`, log Giai đoạn 5 (commandId `6b99d924-247e-444c-9d3a-d1d6379dd087`)

### C-02 — Motor Test
- **Nguồn stock:** `CommunicationCommon.reqWriteTestMotor` (`|P|96|slot|`)
- **Giao thức hardware:** `|P|96|slot|` → RX `36` trường đầu `96` (ACK test), xem [TCN-MOTOR-PROTOCOL.md](TCN-MOTOR-PROTOCOL.md)
- **Dữ liệu đầu vào:** Khay
- **Dữ liệu đầu ra:** ACK giao thức; chuyển động/rơi hàng **không có trường phản hồi riêng**
- **Trạng thái:** PARTIAL — ACK giao thức `HARDWARE_VERIFIED` (RX 36/96 đã quan sát), chuyển động/cảm biến rơi của chính lệnh `P/96` vẫn là khoảng trống đã ghi nhận ở [PHASE-4-MOTOR-CONTROL.md](PHASE-4-MOTOR-CONTROL.md)
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Người vận hành xác nhận trực tiếp chuyển động motor khi gửi `P/96` cho một khay cụ thể
- **Bằng chứng hiện có:** `reports/phase-4-test-results.txt`, `reports/hardware/motor-test/`

### C-03 — Vend Test
- **Nguồn stock:** Luồng bán thật (`shipWithRemout`), không phải nhánh bảo trì `P/96`
- **Giao thức hardware:** `|A|price|slot|16||` → RX `10`/`16`
- **Dữ liệu đầu vào:** Khay, giá
- **Dữ liệu đầu ra:** Kết quả bán + (chờ xác nhận) rơi hàng vật lý
- **Trạng thái:** HARDWARE_VERIFIED ở mức giao thức (RX10 `status=1`, khay 17); xác nhận **vật lý** hàng rơi vào khay ra vẫn đang chờ người vận hành xác nhận (câu hỏi mở của Giai đoạn 5, xem phần "Việc đang chờ" ở cuối file này)
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Người vận hành xác nhận bằng mắt hàng đã rơi vào khay lấy hàng cho cùng lượt test đã có log RX10
- **Bằng chứng hiện có:** Log Giai đoạn 5 (commandId `6b99d924-247e-444c-9d3a-d1d6379dd087`), `apps/admin-web` lịch sử lệnh `SUCCESS`

### C-04 — Cấu hình bộ điều khiển TCN
- **Nguồn stock:** Toàn bộ ID cấu hình `1–100` của `CommunicationCommon` (lệnh `O`/`P`), đã lập bảng đầy đủ trong [TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md#id-cấu-hình-op)
- **Giao thức hardware:** `O|id|` đọc, `P|id|value|` ghi — chưa gửi thật bất kỳ ID nào ngoài `96` (Motor Test)
- **Dữ liệu đầu vào:** ID cấu hình + giá trị
- **Dữ liệu đầu ra:** Trạng thái cấu hình hiện tại của bo
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Cao — nhiều ID ảnh hưởng an toàn (ngưỡng nhiệt, cảm biến rơi, số lỗi để khóa)
- **Điều kiện nghiệm thu:** Đọc `O|id|` trên bo thật, so khớp giá trị hiển thị với cấu hình đã biết (ví dụ ngưỡng nhiệt đã cài sẵn)
- **Bằng chứng hiện có:** Bảng ID đã lập từ mã nguồn; chưa có lệnh `O`/`P` nào (trừ `96`) chạy thật

### C-05 — Đọc trạng thái motor
- **Nguồn stock:** RX `33` ("Thông tin lỗi khay. Hai trường đầu là slot và mã/trạng thái lỗi")
- **Giao thức hardware:** RX `33` — khung đã biết hình dạng, **ý nghĩa mã lỗi chưa xác định**
- **Dữ liệu đầu vào:** Không áp dụng (RX đến chủ động/sau lệnh)
- **Dữ liệu đầu ra:** Slot + mã trạng thái
- **Trạng thái:** UNKNOWN (với riêng việc "có frame RX 33" thì SOURCE_CONFIRMED)
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Capture RX 33 thật trong lúc chủ động làm một khay bị lỗi (kẹt/trống) và đối chiếu mã
- **Bằng chứng hiện có:** Chưa capture RX 33 thật

### C-06 — Đọc danh sách khay
- **Nguồn stock:** RX `25`
- **Giao thức hardware:** RX `25` — 11 trường, checksum hợp lệ, quan sát lặp lại chu kỳ ~35s ngay cả khi không có truy vấn `C`. Gọi là `HARDWARE_OBSERVED` trong tài liệu gốc vì đến chủ động, chưa chắc là phản hồi trực tiếp của một lệnh `C`
- **Dữ liệu đầu vào:** Không cần gửi lệnh (đến chủ động) hoặc `|C|` (chưa xác nhận có kích hoạt riêng)
- **Dữ liệu đầu ra:** Danh sách khay với giá, sức chứa, tồn, trạng thái vận hành, mã hàng
- **Trạng thái:** HARDWARE_VERIFIED (đã parse và dùng trong `apps/android-diagnostic` qua `MotorInventory.java`/`MotorHistoryRepository.java`)
- **Rủi ro:** Thấp (chỉ đọc)
- **Điều kiện nghiệm thu:** Đã đạt — `reports/hardware/motor-test/inventory.json`, khay 17 `WorkStatus=0`
- **Bằng chứng hiện có:** `reports/hardware/baseline-20261207-090802/rx-frame-evidence.json` và các baseline khác

### C-07 — Đọc nhiệt độ
- **Nguồn stock:** RX `18`; `funcommon/vend/protocol/temperature/TempController.java`; ID cấu hình `5,6` (nhiệt độ 1/2), `9,10` (ngưỡng trên/dưới)
- **Giao thức hardware:** RX `18` — "APK chuyển chuỗi trường, chưa xác minh sơ đồ và đơn vị với bo" ([TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md))
- **Dữ liệu đầu vào:** `|D|` (đọc nhiệt độ)
- **Dữ liệu đầu ra:** Nhiệt độ hiện tại — đơn vị/độ phân giải chưa rõ
- **Trạng thái:** UNKNOWN
- **Rủi ro:** Thấp (đọc), nhưng sai đơn vị ảnh hưởng quyết định bảo trì
- **Điều kiện nghiệm thu:** Gửi `|D|`, đối chiếu giá trị RX 18 với nhiệt kế tham chiếu đặt cạnh khoang hàng
- **Bằng chứng hiện có:** Chưa gửi `|D|` thật trên bo

### C-08 — Cảm biến hàng rơi
- **Nguồn stock:** ID cấu hình `2` (cảm biến rơi toàn máy), `8,17,18` (giá trị cảm biến rơi 1/2/3), `10` (hành vi khi khay tốt nhưng cảm biến rơi lỗi)
- **Giao thức hardware:** Không có trường phản hồi nào xác nhận được là "báo rơi hàng" của RX `10`/`16`/`36` theo phân tích hiện tại — xem [TCN-MOTOR-PROTOCOL.md](TCN-MOTOR-PROTOCOL.md#rx-kết-quả-và-điều-kiện-khóa): "Chưa xác định được một trường phản hồi P/96 báo rơi hàng"
- **Dữ liệu đầu vào:** Không áp dụng
- **Dữ liệu đầu ra:** Không áp dụng — đây chính là khoảng trống lớn nhất của Module C
- **Trạng thái:** UNKNOWN
- **Rủi ro:** Cao — đây là cơ sở để tự động hoàn tiền khi hàng không rơi; thiếu nó buộc phải xác nhận bằng người
- **Điều kiện nghiệm thu:** Xác định được 1 trường RX lặp lại tin cậy, tương quan 1:1 với việc hàng rơi quan sát bằng mắt qua ≥10 lượt test có kiểm soát
- **Bằng chứng hiện có:** Chưa có; mọi xác nhận "hàng đã rơi" đến nay đều do người vận hành xác nhận trực tiếp bằng mắt, không qua cảm biến

### C-09 — Phát hiện kẹt hàng
- **Nguồn stock:** ID cấu hình `25` (ngưỡng dòng kẹt)
- **Giao thức hardware:** `O|25|`/`P|25|value|` — ngưỡng dòng điện để phát hiện kẹt; **không có RX riêng xác nhận đã kích hoạt kẹt**, có thể chung nhánh RX 33
- **Dữ liệu đầu vào:** Ngưỡng dòng điện cấu hình
- **Dữ liệu đầu ra:** Cờ kẹt hàng (giả định qua RX 33, chưa xác nhận)
- **Trạng thái:** UNKNOWN (tín hiệu phát hiện); SOURCE_CONFIRMED (có ID ngưỡng cấu hình)
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Tạo được 1 lượt kẹt có kiểm soát, capture RX 33 tương ứng, đối chiếu mã lỗi
- **Bằng chứng hiện có:** Chưa có

### C-10 — Xử lý lỗi bo mạch
- **Nguồn stock:** `background/ErrSlotActivity.java`, RX `33`, RX `34` ("Cấm thao tác")
- **Giao thức hardware:** RX `33`/`34` — hình dạng khung đã biết, nội dung mã lỗi UNKNOWN
- **Dữ liệu đầu vào:** Không áp dụng
- **Dữ liệu đầu ra:** Thông báo lỗi cho người vận hành
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Hiển thị đúng khay + có cảnh báo khi RX 33/34 xuất hiện trong log Diagnostic thật
- **Bằng chứng hiện có:** `BoardEventDispatcher` trong `packages/tcn-protocol` đã có khung dispatch chung cho các mã RX, nhưng chưa có UI lỗi chuyên biệt

### C-11 — Giám sát UART
- **Nguồn stock:** `background/SerialPortSetting.java`, `android_serialport_api/SerialPort.java`
- **Giao thức hardware:** Không áp dụng trực tiếp — đây là tầng vận chuyển (`termios`, lease, FD ownership), không phải payload Common
- **Dữ liệu đầu vào:** Trạng thái FD, PID giữ cổng, counters TX/RX
- **Dữ liệu đầu ra:** Cảnh báo tranh chấp cổng, số liệu TX/RX theo thời gian
- **Trạng thái:** HARDWARE_VERIFIED
- **Rủi ro:** Cao — tranh chấp UART có thể làm crash cả stock và app mới nếu không khóa đúng
- **Điều kiện nghiệm thu:** Đã đạt — nhiều baseline 60–120s, termios đọc trực tiếp khớp phân tích tĩnh ARM
- **Bằng chứng hiện có:** `docs/SERIAL-OWNERSHIP.md`, `docs/UART-CONFIGURATION.md`, toàn bộ `reports/hardware/baseline-*`, và bản vá backlog UART của Giai đoạn này (`nativeFlushInput`/`tcflush`)

### C-12 — Vend Engine
- **Nguồn stock:** `funcommon/vend/controller/HandlerThreadVend.java`, `TcnVendIF.java`, `VendControl.java`
- **Giao thức hardware:** Toàn bộ chuỗi `H` (chọn khay) → RX `27` → `A` (xuất) → RX `10`/`16`
- **Dữ liệu đầu vào:** Khay, giá
- **Dữ liệu đầu ra:** Kết quả vend theo state machine `IDLE → SELECTING → SELECTED → VENDING → SUCCESS/FAILED`
- **Trạng thái:** HARDWARE_VERIFIED
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Đã đạt cho tap cục bộ và lệnh từ xa qua VPS, cả hai dùng chung engine
- **Bằng chứng hiện có:** `packages/tcn-protocol/src/main/java/tcn/protocol/{Frame,Commands,Response,StreamingParser,VendSession}.java`, `apps/android-vending/.../VendController.java`

### C-13 — Chống xuất hàng trùng lặp
- **Nguồn stock:** Không có cơ chế tương đương rõ ràng trong Common (không có trường ID tương quan giữa TX/RX, xem [TCN-COMMON-PROTOCOL.md](TCN-COMMON-PROTOCOL.md#timer-và-state-machine-của-sdk)) — đây là một trong các lý do chính hệ thống mới phải tự xây cơ chế chống trùng ở tầng app
- **Giao thức hardware:** Không áp dụng — đây là logic phần mềm bù cho hạn chế giao thức
- **Dữ liệu đầu vào:** Lịch sử ID yêu cầu + khay đã phát `A` trong session
- **Dữ liệu đầu ra:** Chặn phát `A` thứ hai cho cùng khay trong cùng session; khóa session khi `UNKNOWN`/`TIMEOUT`
- **Trạng thái:** HARDWARE_VERIFIED
- **Rủi ro:** Cao — lỗi ở đây có thể xuất hàng thật hai lần cho một yêu cầu
- **Điều kiện nghiệm thu:** Đã đạt ở tầng SDK (unit test); ở tầng app, cờ `vending` (`volatile boolean`) trong `VendingActivity`/`RemoteVendPoller` chặn dequeue lệnh VPS mới khi đang có một lượt chạy — đã chạy thật nhiều lượt liên tiếp không trùng
- **Bằng chứng hiện có:** `packages/tcn-protocol` test suite ("chống tái dùng ID và khay đã phát trong cùng session"), `apps/android-vending/.../VendingActivity.java` (`isBusy()`)

---

## Module D — Kết nối và thanh toán

### D-01 — Cài đặt Wi-Fi và Ethernet
- **Nguồn stock:** `background/Setting.java`, `funcommon/NetWorkUtil.java`
- **Giao thức hardware:** Không áp dụng (Android network stack chuẩn, không qua UART Common)
- **Dữ liệu đầu vào:** SSID/mật khẩu hoặc cấu hình Ethernet
- **Dữ liệu đầu ra:** Trạng thái kết nối mạng
- **Trạng thái:** SOURCE_CONFIRMED — lưu ý: INBOX310 giữ nguyên Android gốc nên màn hình Wi-Fi hệ thống có thể dùng trực tiếp, không bắt buộc phải viết lại UI riêng
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** App mới có lối tắt mở đúng màn hình Wi-Fi hệ thống hoặc UI riêng tương đương
- **Bằng chứng hiện có:** Chưa xây; `RemoteVendPoller` phụ thuộc mạng đã có sẵn do hệ điều hành quản lý

### D-02 — Cấu hình máy chủ
- **Nguồn stock:** `funcommon/db/ServerData.java`, `research/backup/config/info_config.xml`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** URL/host máy chủ, port, thiết bị ID
- **Dữ liệu đầu ra:** Cấu hình kết nối đang dùng
- **Trạng thái:** NOT_IMPLEMENTED — hệ thống mới dùng `RemoteConfig.java` với `BASE_URL`/`DEVICE_ID`/`TOKEN` **hardcode lúc build**, chưa có màn hình cấu hình runtime
- **Rủi ro:** Trung bình — không đổi được cấu hình mà không build lại APK
- **Điều kiện nghiệm thu:** Đổi URL/token qua UI, khởi động lại poller, xác nhận gọi đúng endpoint mới mà không build lại APK
- **Bằng chứng hiện có:** `apps/android-vending/src/main/java/vn/tcn/vending/RemoteConfig.java` (chỉ hardcode)

### D-03 — Ngày giờ
- **Nguồn stock:** ID cấu hình `97` ("O đọc thời gian. P ghi thời gian")
- **Giao thức hardware:** `O|97|`/`P|97|time|` — chưa gửi thật
- **Dữ liệu đầu vào:** Thời gian hệ thống
- **Dữ liệu đầu ra:** Thời gian trên bo
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Đọc `O|97|`, xác nhận lệch giờ với Android dưới 1 giây sau khi ghi `P|97|`
- **Bằng chứng hiện có:** Chưa có

### D-04 — Đồng bộ thời gian
- **Nguồn stock:** Cùng ID `97`
- **Giao thức hardware:** Giống D-03, cộng thêm việc đồng bộ định kỳ với VPS/NTP
- **Dữ liệu đầu vào:** Thời gian máy chủ tham chiếu
- **Dữ liệu đầu ra:** Đồng bộ định kỳ, không chỉ một lần
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Lệch giờ giữ dưới ngưỡng cho phép qua ≥24h theo dõi
- **Bằng chứng hiện có:** Chưa có

### D-05 — MQTT
- **Nguồn stock:** **Không có** — stock dùng giao thức socket tự viết (`funcommon/socket/{IO,NIO}/*`, TCP thuần, không phải MQTT)
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** NOT_IMPLEMENTED — hệ thống mới hiện dùng **HTTP polling** (`RemoteVendPoller`, mỗi 4000ms) thay cho MQTT như một giải pháp tạm, không phải MQTT thật theo kiến trúc mục 4 của MASTER TASK
- **Rủi ro:** Trung bình — polling tốn tài nguyên hơn pub/sub và có độ trễ tối đa ~4s; cần quyết định có thật sự cần MQTT hay HTTP polling đã đủ cho quy mô hiện tại
- **Điều kiện nghiệm thu:** Nếu triển khai MQTT: broker nhận lệnh vend trong <500ms, có QoS đảm bảo không mất lệnh khi mất kết nối tạm thời
- **Bằng chứng hiện có:** `apps/android-vending/.../RemoteVendPoller.java` (HTTP, không phải MQTT), đã `HARDWARE_VERIFIED` cho mục đích hiện tại

### D-06 — Heartbeat
- **Nguồn stock:** `funcommon/socket/IO/SocketHeartThread.java`, `funcommon/socket/NIO/SocketHeartThread.java`
- **Giao thức hardware:** Không áp dụng (tầng kết nối máy chủ, không qua UART)
- **Dữ liệu đầu vào:** Không áp dụng
- **Dữ liệu đầu ra:** Tín hiệu "còn sống" định kỳ tới máy chủ
- **Trạng thái:** PARTIAL — vòng poll 4000ms của `RemoteVendPoller` tới VPS đóng vai trò heartbeat ngầm, nhưng VPS (`apps/admin-web/server.js`) **chưa lưu "lần cuối thấy thiết bị"** như một trường trạng thái online/offline riêng
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** VPS hiển thị đúng trạng thái online/offline dựa trên lần poll gần nhất, cảnh báo khi quá X giây không thấy thiết bị
- **Bằng chứng hiện có:** Log poll liên tục trong quá trình test Giai đoạn 5; chưa có trường `lastSeen` trong `data.json`

### D-07 — VietQR động
- **Nguồn stock:** `funcommon/media/QrCode.java` (QR chung), ID cấu hình `83` (domain QR gộp) — **không phải chuẩn VietQR**, và không có bằng chứng tích hợp ngân hàng Việt Nam nào trong APK gốc (phần mềm nhắm thị trường Trung Quốc, có Alipay/WeChat/UnionPay)
- **Giao thức hardware:** Không áp dụng — cần tích hợp mới với cổng thanh toán/ngân hàng hỗ trợ VietQR, hoàn toàn ngoài phạm vi Common
- **Dữ liệu đầu vào:** Giá, thông tin đơn hàng
- **Dữ liệu đầu ra:** Mã QR động, trạng thái thanh toán
- **Trạng thái:** NOT_IMPLEMENTED
- **Rủi ro:** Cao (liên quan tiền thật) — theo nguyên tắc mục 6 của MASTER TASK: "Chỉ triển khai giao tiếp phần cứng thanh toán khi xác định được thiết bị, SDK và giao thức phù hợp"; VietQR không cần phần cứng nhưng cần xác định cổng thanh toán/ngân hàng trước khi code
- **Điều kiện nghiệm thu:** Quét QR thật bằng app ngân hàng, xác nhận webhook/polling báo thanh toán thành công khớp đúng đơn hàng
- **Bằng chứng hiện có:** Chưa có; **cần người dùng chọn cổng thanh toán VietQR (ngân hàng/trung gian) trước khi triển khai**

### D-08 — Xác nhận thanh toán từ server
- **Nguồn stock:** `funcommon/vend/protocol/communication/Server/CommunicationServer.java`, `AES_Helper.java`, `funcommon/vend/server/ServerController.java`
- **Giao thức hardware:** Không áp dụng (giao tiếp app↔server, không qua UART)
- **Dữ liệu đầu vào:** Giao dịch đang chờ xác nhận
- **Dữ liệu đầu ra:** Tín hiệu xác nhận/từ chối → trigger vend
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Server xác nhận → vend chạy trong <2s, server từ chối → không vend và không trừ tiền khách
- **Bằng chứng hiện có:** Chưa có. Mô hình hiện tại (VPS enqueue lệnh, Android dequeue) không có khái niệm "xác nhận thanh toán" vì chưa có thanh toán

### D-09 — Payment Adapter cho tiền mặt
- **Nguồn stock:** `funcommon/vend/protocol/mdb/{MdbControl,MdbProtocol}.java`, `funcommon/vend/controller/PayControl.java`
- **Giao thức hardware:** Stock có RX Common cho tiền giấy và nhánh MDB riêng. Cần xác định đường dây và chế độ trên CBA9 lắp thực tế.
- **Dữ liệu đầu vào:** Tín hiệu tiền xu/tiền giấy từ bộ nhận tiền MDB
- **Dữ liệu đầu ra:** Số tiền nhận, số dư
- **Trạng thái:** PARTIAL — đã decode Common, có vòng đời tờ tiền mô phỏng và SDK TCN MDB Bridge. Android Admin có chức năng discovery giới hạn một lệnh Query Paper. Android Customer giải mã quan sát `4B` với nhận tiền thật ở `DISABLED`. Chưa có phản hồi discovery từ phần cứng. [Giao thức](TCN-MDB-PROTOCOL.md) · [Discovery](TCN-MDB-DISCOVERY.md)
- **Rủi ro:** Cao (nếu sau này có lắp và kích hoạt thiết bị cash thật)
- **Điều kiện nghiệm thu:** Xác nhận đường dữ liệu trước, rồi đối chiếu mệnh giá, escrow, stack và số dư của một lượt được người vận hành duyệt. Thu Common RX `2` nếu dây đi qua bo hoặc event theo giao thức trực tiếp đã xác định.
- **Bằng chứng hiện có:** CBA9 serial CBA18032691. Bản sao stock ghi `isopencash=false`, cấu hình `SERVERDEVICE=/dev/ttymxc2`, còn MDB dùng khóa `DEVICEMDB`. Log INBOX310 ở Giai đoạn 9 chưa có RX 2/5/6. **Đính chính (2026-12-10):** `ttymxc2` thuộc nhóm `gps`, không phải cổng ứng viên cho cash — TX/RX=0 trên cổng này không còn được dùng làm bằng chứng "không có cash". Phát hiện mới: chip cầu `sc16is7x2` (`/dev/ttyES0`/`/dev/ttyES1`) chưa từng ghi nhận trước đây; đọc thụ động 10s cho số liệu driver tăng mạnh (xem bảng trong CBA9-HARDWARE.md) nhưng `cat` không ghi được byte nào — nhiều khả năng là nhiễu điện/dây hở, không phải khung giao thức cash, cần lần dây vật lý để xác nhận đường đi của hai cổng này. [Phần cứng](CBA9-HARDWARE.md) · [Capture](../reports/hardware/cash-payment/README.md)

### D-10 — Payment Adapter cho Visa
- **Nguồn stock:** `funcommon/pos/{langfang,shengtu,unionpay,union_scan_code_C_to_B}/*` — toàn bộ nhằm vào POS tương thích **UnionPay** (thị trường Trung Quốc), **không có adapter Visa nào trong APK gốc**
- **Giao thức hardware:** Không áp dụng — chưa xác định thiết bị POS hỗ trợ Visa nào được lắp hoặc dự kiến lắp trên máy
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** NOT_IMPLEMENTED
- **Rủi ro:** Cao (thanh toán thật)
- **Điều kiện nghiệm thu:** Xác định được model máy POS + SDK trước, sau đó test giao dịch thật với thẻ test của ngân hàng phát hành
- **Bằng chứng hiện có:** Chưa có; đây là một trong các mục "chưa xác định giao thức phần cứng" mà mục 6 của MASTER TASK yêu cầu đánh dấu chưa hỗ trợ và không chặn các module khác

### D-11 — Hàng chờ đồng bộ offline
- **Nguồn stock:** `funcommon/vend/controller/{VendSaveControl,VendDBControl}.java` — lưu kết quả bán cục bộ để gửi máy chủ khi có mạng lại (chiều **thiết bị → máy chủ**)
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Giao dịch chưa đồng bộ
- **Dữ liệu đầu ra:** Trạng thái đã đồng bộ/còn chờ
- **Trạng thái:** PARTIAL — hệ thống mới đã có hàng chờ bền theo chiều ngược lại (**máy chủ → thiết bị**, file `data.json` ghi an toàn bằng rename nguyên tử trong `apps/admin-web/server.js`); chưa có hàng chờ offline cho chiều thiết bị báo kết quả bán lên máy chủ khi mất mạng
- **Rủi ro:** Trung bình — mất giao dịch khi mất mạng ảnh hưởng đối soát (A-07)
- **Điều kiện nghiệm thu:** Ngắt mạng Android khi đang có giao dịch, phục hồi mạng, xác nhận giao dịch vẫn lên VPS đúng thứ tự
- **Bằng chứng hiện có:** `apps/admin-web/server.js` (`saveData`/`loadData`, ghi tạm + rename) cho chiều máy chủ → thiết bị

---

## Module E — Bảo mật và quản trị

### E-01 — Đăng nhập quản trị
- **Nguồn stock:** `background/LoginMenu.java`, `background/PasswordManage.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Tài khoản/mật khẩu quản trị
- **Dữ liệu đầu ra:** Phiên đăng nhập quản trị
- **Trạng thái:** PARTIAL — `apps/admin-web/public/index.html` có màn hình đăng nhập theo cặp Device ID + Token, lưu `sessionStorage`, xác thực qua `GET /api/devices/:id`; đây là xác thực **thiết bị/API**, không phải tài khoản quản trị người dùng với vai trò
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Đăng nhập sai bị từ chối, đăng nhập đúng vào được toàn bộ Module A/B/C/D admin
- **Bằng chứng hiện có:** `apps/admin-web/public/index.html` (login card hiện tại), `apps/admin-web/server.js` (`authorized(req)`)

### E-02 — Đăng nhập nhân viên nhập hàng
- **Nguồn stock:** Khả năng có gate riêng trước `ReplenishActivity.java`/`StockReplenishActivity.java` qua `LoginMenu.java`, nhưng **chưa đọc sâu để xác nhận có phân vai trò riêng hay dùng chung một mật khẩu quản trị**
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** UNKNOWN (mức phân vai trò trong stock chưa xác minh); NOT_IMPLEMENTED (hệ thống mới)
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Tài khoản nhập hàng chỉ vào được Module B (sản phẩm/tồn kho), không vào được A (doanh thu) hay E (bảo mật)
- **Bằng chứng hiện có:** Chưa có

### E-03 — Đăng nhập kỹ thuật viên
- **Nguồn stock:** Có thể liên quan `background/DebugMode.java`, nhưng **chưa đọc sâu để xác nhận cơ chế đăng nhập riêng**
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** UNKNOWN
- **Rủi ro:** Trung bình — kỹ thuật viên cần quyền cao hơn (Module C) nên sai phân quyền ở đây rủi ro vận hành
- **Điều kiện nghiệm thu:** Tài khoản kỹ thuật viên vào được Module C/G, không vào được A
- **Bằng chứng hiện có:** `apps/android-diagnostic` hiện không có màn hình đăng nhập — bất kỳ ai cài được APK đều dùng được Diagnostic

### E-04 — Thay đổi mật khẩu
- **Nguồn stock:** `background/PasswordManage.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Mật khẩu cũ, mật khẩu mới
- **Dữ liệu đầu ra:** Mật khẩu đã đổi
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Đổi mật khẩu thành công, đăng nhập lại bằng mật khẩu mới, mật khẩu cũ không còn dùng được
- **Bằng chứng hiện có:** Chưa có. Token VPS hiện tại là bí mật cố định trong file, không có luồng "đổi token" qua UI

### E-05 — Phân quyền RBAC
- **Nguồn stock:** Không tìm thấy lớp RBAC rõ ràng trong `file-index.txt` — các app TCN cùng thời thường dùng gate mật khẩu đơn giản theo màn hình, không phải ma trận vai trò/quyền
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** NOT_IMPLEMENTED
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Định nghĩa được ≥3 vai trò (quản trị, nhập hàng, kỹ thuật viên) với ma trận quyền truy cập rõ module nào được vào
- **Bằng chứng hiện có:** Chưa có; đây là yêu cầu mới, không có tiền lệ trực tiếp trong stock

### E-06 — Cảnh báo mật khẩu mặc định
- **Nguồn stock:** Không tìm thấy lớp tương ứng
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** NOT_IMPLEMENTED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Cảnh báo hiển thị khi mật khẩu/token còn là giá trị khởi tạo mặc định
- **Bằng chứng hiện có:** Chưa có

### E-07 — Xóa dữ liệu có xác nhận và sao lưu
- **Nguồn stock:** `funcommon/db/UtilsDB.java`, `TcnSQLiteOpenHelper.java`, `funcommon/fileoperation/FileOperation.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Phạm vi xóa, xác nhận của quản trị
- **Dữ liệu đầu ra:** Bản sao lưu trước khi xóa, log hành động
- **Trạng thái:** SOURCE_CONFIRMED (stock); tiền lệ thủ công đã có ở hệ thống mới
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Xóa có backup khôi phục được 100% dữ liệu đã xóa khi cần
- **Bằng chứng hiện có:** `research/backup/MANIFEST.md` — quy trình sao lưu tay (APK, DB `TcnVending.db` + `.db-journal`, config, app-info) đã thực hiện trước mỗi phiên bảo trì UART, nhưng là thao tác dev ngoài app, chưa có nút "xóa có xác nhận" trong UI

### E-08 — Nhật ký quản trị
- **Nguồn stock:** `funcommon/TcnLog.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Mọi hành động quản trị (đăng nhập, đổi giá, reset, xóa dữ liệu…)
- **Dữ liệu đầu ra:** Nhật ký có thời gian, người thực hiện, hành động
- **Trạng thái:** NOT_IMPLEMENTED — khác với F-06 (nhật ký hệ thống/kỹ thuật đã có), đây là nhật ký **hành động quản trị nghiệp vụ**, chưa có lớp tương đương trong hệ thống mới
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Mọi hành động ở Module A/B/E tạo đúng 1 dòng log có thể export
- **Bằng chứng hiện có:** `apps/admin-web/server.js` lưu lịch sử **lệnh vend** (ai, lúc nào, khay nào) trong `data.json`, có thể coi là khởi điểm nhưng chưa bao phủ các hành động quản trị khác

### E-09 — Khóa máy từ xa
- **Nguồn stock:** ID cấu hình `36` ("ngoài phục vụ") — gần nhất với khái niệm khóa máy ở tầng bo
- **Giao thức hardware:** `P|36|1|` (giả định, chưa xác nhận giá trị thật) — chưa gửi thật
- **Dữ liệu đầu vào:** Lệnh khóa/mở khóa từ quản trị
- **Dữ liệu đầu ra:** Máy từ chối mọi lệnh vend khi bị khóa
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Cao — nếu dùng lẫn với cấu hình khác có thể khóa nhầm vĩnh viễn
- **Điều kiện nghiệm thu:** Gửi lệnh khóa qua VPS, xác nhận máy từ chối vend; mở khóa, xác nhận vend lại hoạt động
- **Bằng chứng hiện có:** Chưa có; cơ chế gần nhất hiện tại là tắt `RemoteVendPoller`/rút APK, không phải lệnh khóa ở tầng bo hoặc tầng VPS

### E-10 — Xác thực máy chủ
- **Nguồn stock:** `funcommon/sign/{Encrypt3DESUtils,DigestUtils}.java`, `funcommon/sign/rsa/*`, `funcommon/db/ServerData.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Token/khóa xác thực giữa thiết bị và máy chủ
- **Dữ liệu đầu ra:** Phiên tin cậy thiết bị↔máy chủ
- **Trạng thái:** HARDWARE_VERIFIED — VPS hiện dùng bearer token so sánh bằng `crypto.timingSafeEqual`, đã kiểm chứng end-to-end (chấp nhận token đúng, từ chối token sai/thiếu) cả từ VPS loopback và Internet công khai
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Đã đạt cho mô hình token tĩnh; **chưa đạt** mức mã hóa 3DES/RSA như stock nếu đó là yêu cầu bắt buộc
- **Bằng chứng hiện có:** `apps/admin-web/server.js` (`authorized(req)`), test từ xa đã thực hiện trong các phiên trước

---

## Module F — Hệ thống

### F-01 — Cập nhật phần mềm có xác minh chữ ký
- **Nguồn stock:** `background/Updatepro.java`, `funcommon/update/{UpdateManager,UpdateInfo,DialogHelper}.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Gói cập nhật, chữ ký
- **Dữ liệu đầu ra:** Phiên bản mới đã cài, kết quả xác minh chữ ký
- **Trạng thái:** SOURCE_CONFIRMED — đã thấy cơ chế cập nhật trong stock, **chưa đọc đủ sâu để xác nhận có xác minh chữ ký thật hay chỉ kiểm tra phiên bản**
- **Rủi ro:** Cao — cập nhật lỗi có thể làm mất khả năng vend
- **Điều kiện nghiệm thu:** Cài gói có chữ ký sai bị từ chối; gói hợp lệ cài thành công và app cũ được giữ lại để rollback (liên kết F-12)
- **Bằng chứng hiện có:** Quy trình dev hiện tại dùng xác minh SHA-256 thủ công giữa bản build và bản cài trên thiết bị (`reports/apk-verification/`), không phải cơ chế OTA có chữ ký trong chính app

### F-02 — Quảng cáo hình ảnh và video
- **Nguồn stock:** `background/{AisleDisplay,AislePics,AisleSlotAd}.java`, `funcommon/media/ImageVideoController.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** File ảnh/video
- **Dữ liệu đầu ra:** Trình chiếu lặp theo lịch (liên kết F-03)
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Phát đúng danh sách ảnh/video đã nạp, không crash khi hết file
- **Bằng chứng hiện có:** Chưa có

### F-03 — Quản lý lịch phát quảng cáo
- **Nguồn stock:** `funcommon/advert/RemoutAdvertControl.java`, `funcommon/db/AdvertInfo.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Khung giờ, danh sách nội dung
- **Dữ liệu đầu ra:** Lịch phát đang áp dụng
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Lịch đổi qua admin áp dụng đúng trên máy trong vòng 1 phút
- **Bằng chứng hiện có:** Chưa có

### F-04 — Hỗ trợ từ xa
- **Nguồn stock:** **Chưa tìm thấy** lớp stock rõ ràng cho hỗ trợ từ xa kiểu xem màn hình/điều khiển trực tiếp từ xa trong `file-index.txt`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** NOT_IMPLEMENTED — **lưu ý quan trọng:** đây khác với năng lực "lệnh vend từ xa qua VPS" đã xây (xem mục cuối file "Năng lực mới ngoài danh sách gốc"). Hỗ trợ từ xa đúng nghĩa (xem log/màn hình/can thiệp kỹ thuật từ xa) chưa có
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Kỹ thuật viên xem được log/trạng thái UART của máy thật từ xa không cần ADB tại chỗ
- **Bằng chứng hiện có:** `apps/admin-web` hiện chỉ gửi lệnh vend và xem lịch sử lệnh, chưa xem được log UART/Diagnostic từ xa

### F-05 — Tự kiểm tra máy
- **Nguồn stock:** `background/DebugMode.java` (chưa đọc sâu)
- **Giao thức hardware:** Dùng chung các lệnh đọc (`B,C,D,E,F,G`) đã có trong Common
- **Dữ liệu đầu vào:** Kích hoạt tự kiểm tra
- **Dữ liệu đầu ra:** Báo cáo tình trạng UART/cổng/lease
- **Trạng thái:** IMPLEMENTED — cho phạm vi UART/giao thức (`HardwareBench.java`, `HardwareRuntimeTests.java` trong `apps/android-diagnostic`); **chưa mở rộng** sang tự kiểm tra toàn máy (nguồn điện, bộ nhớ, cảm biến khác)
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Đã đạt cho UART; cần thêm CPU/RAM (F-11), nhiệt độ (C-07) để coi là tự kiểm tra toàn máy
- **Bằng chứng hiện có:** `reports/phase-2-test-results.txt` đến `reports/phase-4-test-results.txt`

### F-06 — Nhật ký hệ thống
- **Nguồn stock:** `funcommon/TcnLog.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Mọi sự kiện kỹ thuật (mở/đóng UART, lỗi I/O, frame RX/TX)
- **Dữ liệu đầu ra:** Log có thể export, lọc theo PID
- **Trạng thái:** HARDWARE_VERIFIED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Đã đạt — export log, lọc theo PID đã kiểm tra trên thiết bị thật
- **Bằng chứng hiện có:** `apps/android-diagnostic/src/main/java/vn/tcn/diagnostic/{LogStore,LogProvider}.java`, `reports/diagnostic-logcat.txt`

### F-07 — Thoát ứng dụng
- **Nguồn stock:** `background/exit.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** NOT_IMPLEMENTED — `apps/android-vending`/`apps/android-diagnostic` hiện không có nút thoát riêng (chỉ có Android back/home chuẩn)
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Nút thoát có xác nhận, đóng đúng UART trước khi thoát (gọi `VendController.shutdown()`/`transport.closeSerial()`)
- **Bằng chứng hiện có:** `VendingActivity.onDestroy()` đã gọi `controller.shutdown()` khi Activity bị hủy, nhưng chưa có hành động "thoát" chủ động do người dùng kích hoạt

### F-08 — Khởi động cùng Android
- **Nguồn stock:** Manifest gốc khai báo `receiver android:name="controller.BootBroadcastReceiver"` lắng nghe `BOOT_COMPLETED` (`research/decompiled/tcn/resources/AndroidManifest.xml:48-52`) — **file `.java` của `BootBroadcastReceiver` không có trong `research/protocol-analysis/`**, nên hành vi chi tiết chưa đọc được, chỉ xác nhận được qua manifest
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** UNKNOWN (hành vi); SOURCE_CONFIRMED (chỉ việc tồn tại receiver, qua manifest)
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** App mới tự khởi động sau khi INBOX310 reboot, không cần người chạm màn hình
- **Bằng chứng hiện có:** `apps/android-vending/src/main/AndroidManifest.xml` hiện **không có** `RECEIVE_BOOT_COMPLETED` hay receiver nào (chỉ có `INTERNET`)

### F-09 — Khôi phục sau mất điện
- **Nguồn stock:** Có khả năng liên quan `funcommon/vend/controller/{VendSaveControl,VendDBControl}.java` + `BootBroadcastReceiver` (F-08), nhưng cơ chế khôi phục giao dịch đang chạy khi mất điện giữa chừng **chưa đọc đủ sâu để xác nhận**
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Trạng thái giao dịch trước khi mất điện
- **Dữ liệu đầu ra:** Giao dịch được đối soát lại (hoàn tất/huỷ/hoàn tiền) sau khi có điện lại
- **Trạng thái:** UNKNOWN
- **Rủi ro:** Cao — đây là nguồn phổ biến của lỗi "mất tiền không nhận hàng" ở máy bán hàng thật
- **Điều kiện nghiệm thu:** Rút điện khi đang vend thật (môi trường test có kiểm soát), cấp điện lại, xác nhận giao dịch không bị treo ở trạng thái mơ hồ
- **Bằng chứng hiện có:** Chưa có; `VendController`/`RemoteVendPoller` hiện không lưu trạng thái lượt vend đang chạy ra đĩa, nếu mất điện giữa chừng thì lệnh VPS ở trạng thái `dispatched` sẽ treo mãi vì không ai báo `result`

### F-10 — Sao lưu và khôi phục dữ liệu
- **Nguồn stock:** `funcommon/db/UtilsDB.java`, `funcommon/fileoperation/FileOperation.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Toàn bộ CSDL/cấu hình
- **Dữ liệu đầu ra:** Bản sao lưu khôi phục được
- **Trạng thái:** PARTIAL — đã có quy trình **thủ công** (`research/backup/`, xem E-07); chưa có nút sao lưu/khôi phục tự động trong bất kỳ app mới nào
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Khôi phục từ bản backup trả hệ thống về đúng trạng thái trước đó, kiểm bằng checksum
- **Bằng chứng hiện có:** `research/backup/MANIFEST.md`

### F-11 — Giám sát CPU, RAM, bộ nhớ
- **Nguồn stock:** `funcommon/systeminfo/SystemInfo.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Không áp dụng
- **Dữ liệu đầu ra:** % CPU, RAM dùng, dung lượng còn trống
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Số liệu hiển thị khớp `adb shell dumpsys meminfo`/`top` tại cùng thời điểm
- **Bằng chứng hiện có:** Chưa có

### F-12 — Rollback ứng dụng
- **Nguồn stock:** Không có cơ chế rollback tương đương rõ ràng trong APK gốc (đây là app thay thế firmware ứng dụng, không tự rollback chính nó)
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Phiên bản APK trước đó
- **Dữ liệu đầu ra:** App trở lại phiên bản đã chọn
- **Trạng thái:** PARTIAL — đã có `tools/adb/restore-original-app.ps1` để đưa **thiết bị** về app TCN gốc sau một phiên Diagnostic; chưa có cơ chế rollback **giữa các phiên bản của chính app mới** (ví dụ lùi `tcn-vending-debug.apk` về bản build trước)
- **Rủi ro:** Cao — nếu không rollback được, một bản build lỗi có thể dừng toàn bộ khả năng bán hàng tới khi có người can thiệp tại chỗ
- **Điều kiện nghiệm thu:** Lùi về APK trước đó bằng một lệnh, không mất dữ liệu cấu hình/lịch sử
- **Bằng chứng hiện có:** `tools/adb/restore-original-app.ps1` (chỉ rollback về stock, không phải giữa các bản của app mới); `reports/apk-verification/` giữ lại các APK cũ theo SHA-256 nên về lý thuyết có thể cài lại tay

---

## Module G — Tình trạng máy

### G-01 — Hiển thị loại bo mạch
- **Nguồn stock:** `funcommon/protocolbjs/MachineInfo.java` thuộc họ giao thức **BJS khác, không áp dụng cho Common/TCN161114** (xem Phương pháp ở đầu file). Trong Common, chưa xác nhận có trường "loại bo" tách riêng khỏi phiên bản firmware (RX `31`)
- **Giao thức hardware:** Không có lệnh Common riêng cho "loại bo"; có thể phải suy từ phiên bản firmware
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** UNKNOWN
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Xác định được 1 trường RX hoặc quy ước đặt tên firmware cho biết loại bo (ví dụ TCN161114 vs bo khác)
- **Bằng chứng hiện có:** Đã biết loại bo (`TCN161114`) qua xác nhận vận hành/nhãn thiết bị, không qua UART

### G-02 — Phiên bản firmware
- **Nguồn stock:** RX `31` ("Thời gian, phiên bản bo, ID máy")
- **Giao thức hardware:** RX `31`, trường `strarr[3]` = phiên bản — **giá trị thật của RX 31 chưa được capture**, dù firmware `17111.8` đã biết qua xác nhận vận hành/nhãn thiết bị
- **Dữ liệu đầu vào:** `|F|` (đọc thông tin khác, cặp dùng trong MOCK)
- **Dữ liệu đầu ra:** Chuỗi phiên bản
- **Trạng thái:** PARTIAL
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Gửi `|F|` thật, capture RX 31, xác nhận chuỗi phiên bản = `17111.8`
- **Bằng chứng hiện có:** `docs/IMPLEMENTATION-STATUS.md` (Giai đoạn 4): "Firmware `17111.8` qua nhánh P/96 của stock"

### G-03 — Trạng thái nhận tiền
- **Nguồn stock:** RX `1`-`4` (tiền xu/giấy vào, thối tiền), `funcommon/vend/controller/PayControl.java`
- **Giao thức hardware:** RX `1`-`4` — chưa capture thật (máy hiện không có giao dịch tiền mặt, xem D-09)
- **Dữ liệu đầu vào/ra:** N/A
- **Trạng thái:** SOURCE_CONFIRMED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Hiển thị đúng số tiền khi đưa tiền xu/giấy thật vào máy có lắp bộ nhận tiền
- **Bằng chứng hiện có:** Chưa có

### G-04 — Trạng thái cảm biến
- **Nguồn stock:** RX `19` (trạng thái cửa), RX `38` (trạng thái máy, subtype `1`/`4`/`15` liên quan cửa đóng/mở/hủy chọn)
- **Giao thức hardware:** RX `19`/`38` — đã decode ở tầng SDK (`BoardEventDispatcher`), đã quan sát thật trên bo (ví dụ `MACHINE_STATE(38)` trong log Giai đoạn 5)
- **Dữ liệu đầu vào:** Không áp dụng (đến chủ động)
- **Dữ liệu đầu ra:** Trạng thái cửa, trạng thái máy
- **Trạng thái:** PARTIAL — đã decode và dùng nội bộ trong logic chống trùng (C-13), **chưa có màn hình "trạng thái cảm biến" riêng cho G**
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Mở/đóng cửa thật, xác nhận màn hình G hiển thị đúng trạng thái trong <1s
- **Bằng chứng hiện có:** Log Giai đoạn 5 có `MACHINE_STATE(38)`; `packages/tcn-protocol/src/main/java/tcn/protocol/BoardEventDispatcher.java`

### G-05 — Trạng thái kết nối server
- **Nguồn stock:** `funcommon/socket/NetManager.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Không áp dụng
- **Dữ liệu đầu ra:** Online/offline, độ trễ
- **Trạng thái:** PARTIAL — `apps/admin-web/public/index.html` poll `GET /api/devices/:id` mỗi 3000ms nên có tín hiệu kết nối ngầm, nhưng **không có badge online/offline rõ ràng** (liên kết D-06)
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Mất mạng ở thiết bị → VPS hiển thị "mất kết nối" trong vòng X giây xác định trước
- **Bằng chứng hiện có:** `apps/admin-web/public/index.html` (vòng poll lịch sử lệnh)

### G-06 — Trạng thái UART
- **Nguồn stock:** `background/SerialPortSetting.java`
- **Giao thức hardware:** Không áp dụng trực tiếp (tầng vận chuyển)
- **Dữ liệu đầu vào:** Không áp dụng
- **Dữ liệu đầu ra:** FD mở/đóng, PID giữ cổng, lease, counters TX/RX
- **Trạng thái:** HARDWARE_VERIFIED
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Đã đạt
- **Bằng chứng hiện có:** `apps/android-diagnostic/src/main/java/vn/tcn/diagnostic/transport/{ConnectionState,SerialOwnershipGuard}.java`, toàn bộ `reports/hardware/baseline-*`

### G-07 — Hàng chờ
- **Nguồn stock:** `funcommon/vend/controller/VendServerControl.java`
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Lệnh đang chờ xử lý
- **Dữ liệu đầu ra:** Danh sách lệnh pending/dispatched/done
- **Trạng thái:** HARDWARE_VERIFIED — đúng là hàng chờ lệnh vend từ xa đã chạy thật nhiều lượt
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Đã đạt
- **Bằng chứng hiện có:** `apps/admin-web/public/index.html` (bảng lịch sử lệnh, 15 lệnh gần nhất), `apps/admin-web/server.js` (`data.json`)

### G-08 — Lịch sử lỗi
- **Nguồn stock:** `background/ErrSlotActivity.java`, `funcommon/TcnLog.java`
- **Giao thức hardware:** RX `33`/`34` (xem C-10)
- **Dữ liệu đầu vào:** Sự kiện lỗi đã ghi
- **Dữ liệu đầu ra:** Danh sách lỗi theo thời gian, đã lọc khỏi log kỹ thuật thô
- **Trạng thái:** PARTIAL — `LogStore`/`LogProvider` (F-06) ghi mọi sự kiện kỹ thuật bao gồm lỗi, nhưng chưa có màn hình "lịch sử lỗi" đã lọc riêng cho G
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Lỗi RX 33/34 thật xuất hiện đúng trong danh sách đã lọc
- **Bằng chứng hiện có:** `reports/diagnostic-logcat.txt`

### G-09 — Lắp đặt máy mới theo 7 bước
- **Nguồn stock:** **Không tìm thấy** wizard 7 bước trong stock (đã grep từ khóa "step/wizard/installation" trong `research/protocol-analysis/`, chỉ trúng các lớp liên quan "step" của motor nâng (`DriveControlLifter.java`), không liên quan lắp đặt máy)
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào/ra:** N/A — đây có thể là một yêu cầu UX mới, không có tiền lệ trực tiếp trong app gốc
- **Trạng thái:** NOT_IMPLEMENTED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Cần làm rõ 7 bước cụ thể là gì (có thể lấy cảm hứng từ trình tự: kết nối UART → đọc khay → cấu hình giá → gán ảnh → test motor từng khay → cấu hình mạng/server → xác nhận hoàn tất) trước khi coi là nghiệm thu được
- **Bằng chứng hiện có:** Chưa có; cần người vận hành/khách hàng xác nhận đúng 7 bước mong muốn trước khi thiết kế màn hình này

### G-10 — Tìm kiếm chức năng theo số hoặc tên
- **Nguồn stock:** Không tìm thấy; `background/MenuActivity.java`/`MenuSettingsActivity.java` dùng cây menu cố định theo thế hệ app này, không có ô tìm kiếm
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Từ khóa hoặc số chức năng
- **Dữ liệu đầu ra:** Danh sách màn hình/chức năng khớp
- **Trạng thái:** IMPLEMENTED — ô tìm kiếm ở màn hình chính của `apps/android-admin` (`AdminActivity.renderSearch`) lọc theo mã hoặc tên trên toàn bộ 81 chức năng, không phân biệt hoa/thường; build thành công, **chưa cài/chạy trên INBOX310 thật** (ADB-over-WiFi mất kết nối đúng lúc chuẩn bị cài, xem Giai đoạn 6)
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Gõ một phần tên hoặc mã chức năng (ví dụ "A-05") mở đúng chi tiết tương ứng — đã đạt khi build, còn chờ xác nhận trên thiết bị thật
- **Bằng chứng hiện có:** `apps/android-admin/src/main/java/vn/tcn/admin/AdminActivity.java`, `build/tcn-admin-debug.apk`

---

## Module H — Giao diện khách hàng

### H-01 — Danh sách sản phẩm
- **Nguồn stock:** `background/{GoodsBank,GoodsSelect}.java`
- **Giao thức hardware:** Dữ liệu nền từ RX `25` (xem B-05)
- **Dữ liệu đầu vào:** Danh sách khay đang hoạt động (`WorkStatus=0`)
- **Dữ liệu đầu ra:** Lưới khay hiển thị cho khách
- **Trạng thái:** PARTIAL — `VendingActivity` hiện hiển thị lưới số khay 17–45, **chưa hiển thị tên sản phẩm/mã hàng**, chỉ số khay thuần
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Lưới chỉ hiện khay có `WorkStatus=0`, ẩn khay hết hàng/lỗi
- **Bằng chứng hiện có:** `apps/android-vending/src/main/res/layout/vending.xml`, `VendingActivity.java`

### H-02 — Hình ảnh và giá
- **Nguồn stock:** RX `25` (trường giá), B-03 (ảnh)
- **Giao thức hardware:** RX `25` — trường giá đã có trong khung nhưng chưa được đọc sống vào UI vend (xem B-02)
- **Dữ liệu đầu vào:** Giá + ảnh theo khay
- **Dữ liệu đầu ra:** Hiển thị trên lưới H-01
- **Trạng thái:** NOT_IMPLEMENTED (ở UI); dữ liệu nền RX 25 đã `HARDWARE_OBSERVED`
- **Rủi ro:** Trung bình — hiện tại mọi lượt vend dùng giá `"0"` cố định, không phản ánh giá thật
- **Điều kiện nghiệm thu:** Giá hiển thị trên UI khớp giá cấu hình thật của khay đó
- **Bằng chứng hiện có:** `VendController.FREE_PRICE = "0"`

### H-03 — Chọn sản phẩm
- **Nguồn stock:** `background/GoodsSelect.java`; Common `H|slot|`/`H|S|slot|` → RX `27`
- **Giao thức hardware:** `H|slot|` → RX `27` (xác nhận khay + giá)
- **Dữ liệu đầu vào:** Khay khách chọn (chạm trên lưới)
- **Dữ liệu đầu ra:** Xác nhận chọn, chuyển sang trạng thái đang xuất
- **Trạng thái:** HARDWARE_VERIFIED
- **Rủi ro:** Trung bình
- **Điều kiện nghiệm thu:** Đã đạt — chạm khay 17 → `SELECTED(27)` với giá, nhiều lượt thành công qua cả tap cục bộ và lệnh VPS
- **Bằng chứng hiện có:** Log Giai đoạn 5, `VendController.runVend()`

### H-04 — Giỏ hàng
- **Nguồn stock:** **Không có** — Common là giao thức **một khay mỗi giao dịch** (`VendSession` chỉ cho phát một `A` mỗi session, xem C-13); không có khái niệm nhiều mặt hàng trong một lượt thanh toán ở cả stock và hệ thống mới
- **Giao thức hardware:** Không áp dụng trực tiếp — cần thiết kế lại luồng: nhiều `H`/`A` tuần tự dưới một "đơn hàng" ở tầng app, Common không hỗ trợ gộp giao dịch ở tầng bo
- **Dữ liệu đầu vào:** Nhiều khay được chọn trước khi thanh toán
- **Dữ liệu đầu ra:** Tổng tiền, danh sách mặt hàng đã chọn
- **Trạng thái:** NOT_IMPLEMENTED
- **Rủi ro:** Cao — cần quyết định kiến trúc trước khi code: giỏ hàng nhiều món nghĩa là backend phải theo dõi N lượt vend tuần tự dưới một đơn hàng, và phải xử lý rõ trường hợp món thứ 2 thất bại khi món thứ 1 đã thành công (hoàn tiền phần nào, báo lỗi thế nào)
- **Điều kiện nghiệm thu:** Khách chọn ≥2 khay, thanh toán một lần, cả hai khay nhận được đúng 1 lệnh `A` mỗi khay, tổng tiền khớp
- **Bằng chứng hiện có:** Chưa có; cần quyết định thiết kế trước khi bắt đầu (liên kết trực tiếp tới nguyên tắc C-13 "không tự retry/không phát trùng A")

### H-05 — Thanh toán
- **Nguồn stock:** `funcommon/vend/protocol/Trade/{Alipay,WeixinPay,TradeManager}.java`, `funcommon/vend/controller/PayControl.java`
- **Giao thức hardware:** Phương thức `2,4,5,11,13,15,17` trong trường `method` của lệnh `A` (xem bảng TX)
- **Dữ liệu đầu vào:** Phương thức thanh toán, số tiền
- **Dữ liệu đầu ra:** Kết quả thanh toán → trigger `A`
- **Trạng thái:** PARTIAL — Android Customer triển khai tiền mặt mô phỏng và hiển thị số dư Common do bo báo trong cửa sổ vend.
- **Rủi ro:** Cao (liên quan tiền thật khi triển khai)
- **Điều kiện nghiệm thu:** Thanh toán thật (VietQR/MDB/thẻ, tùy phương thức chọn) xác nhận trước khi gửi `A`, không gửi `A` khi thanh toán thất bại
- **Bằng chứng hiện có:** [Giai đoạn 9](PHASE-9-REAL-CASH-PAYMENT.md) có màn hình số dư phần cứng chỉ đọc. Xuất hàng trả tiền thật còn chờ xác minh phần cứng và người vận hành duyệt.

### H-06 — Trạng thái đang xuất hàng
- **Nguồn stock:** RX `38` (trạng thái máy), UI stock dùng các mã `3,5,9,10,13,17,18,19,20`
- **Giao thức hardware:** RX `38` — đã decode, đã quan sát thật
- **Dữ liệu đầu vào:** Không áp dụng
- **Dữ liệu đầu ra:** Badge "đang quay khay N…"
- **Trạng thái:** PARTIAL — `VendingActivity`/`RemoteVendPoller` đã hiển thị badge trạng thái khi vend đang chạy (cả tap cục bộ và lệnh từ xa); chưa phân nhánh hiển thị chi tiết theo từng subtype RX 38 cụ thể
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Badge đổi đúng trạng thái theo thời gian thực trong một lượt vend thật
- **Bằng chứng hiện có:** `VendingActivity.vendRemote()` (cập nhật `statusBadge`), log Giai đoạn 5

### H-07 — Xác nhận nhận hàng
- **Nguồn stock:** RX `19` (trạng thái cửa: `C`=đóng, khác=mở)
- **Giao thức hardware:** RX `19` — hình dạng khung biết, **chưa gắn vào bất kỳ luồng xác nhận nhận hàng nào**
- **Dữ liệu đầu vào:** Mở/đóng cửa khoang lấy hàng của khách
- **Dữ liệu đầu ra:** Xác nhận khách đã lấy hàng, chốt giao dịch hoàn toàn
- **Trạng thái:** NOT_IMPLEMENTED — **đây chính là khoảng trống mà câu hỏi "xác nhận hàng rơi" của Giai đoạn 5 đang chạm vào**: hệ thống hiện tại coi RX `10` `status=1` là "thành công" ở mức giao thức, nhưng không có bước nào xác nhận khách/người vận hành đã thực sự thấy và lấy được hàng, ngoài xác nhận bằng mắt do con người thực hiện thủ công
- **Rủi ro:** Cao — đây là khoảng trống trực tiếp dẫn tới rủi ro "nhận tiền nhưng không giao hàng" nếu sau này có thu tiền thật (H-05)
- **Điều kiện nghiệm thu:** Xác định được tín hiệu đáng tin cậy (cảm biến rơi C-08, hoặc tối thiểu RX 19 mở/đóng cửa khoang) để tự động hoặc bán-tự động xác nhận, giảm phụ thuộc hoàn toàn vào xác nhận bằng mắt
- **Bằng chứng hiện có:** Chưa có; vẫn đang chờ người vận hành xác nhận trực tiếp bằng mắt cho lượt test Giai đoạn 5 (commandId `6b99d924-247e-444c-9d3a-d1d6379dd087`)

### H-08 — Xử lý lỗi và hoàn tiền
- **Nguồn stock:** RX `29` ("Hoàn tiền. Đọc slot, chuyển các trường còn lại")
- **Giao thức hardware:** RX `29` — hình dạng khung biết, chưa capture thật
- **Dữ liệu đầu vào:** Lượt vend thất bại sau khi đã thu tiền
- **Dữ liệu đầu ra:** Hoàn tiền, thông báo lỗi cho khách
- **Trạng thái:** NOT_IMPLEMENTED — phụ thuộc trực tiếp vào H-05 (chưa thu tiền thì chưa có gì để hoàn)
- **Rủi ro:** Cao
- **Điều kiện nghiệm thu:** Vend thất bại sau khi đã thanh toán → hoàn tiền đúng số tiền, khách nhận được thông báo rõ ràng
- **Bằng chứng hiện có:** Chưa có

### H-09 — Quảng cáo khi không có khách
- **Nguồn stock:** `background/AisleDisplay.java` + F-02/F-03
- **Giao thức hardware:** Không áp dụng
- **Dữ liệu đầu vào:** Nội dung quảng cáo (F-02), thời gian không tương tác
- **Dữ liệu đầu ra:** Màn hình chờ chuyển sang slideshow sau X giây không chạm
- **Trạng thái:** NOT_IMPLEMENTED
- **Rủi ro:** Thấp
- **Điều kiện nghiệm thu:** Sau X giây không tương tác, chuyển đúng sang quảng cáo; chạm vào quay lại H-01
- **Bằng chứng hiện có:** Chưa có

---

## Năng lực mới ngoài danh sách gốc

Hai năng lực sau **không nằm trong danh sách chức năng TCN gốc** (không có class stock tương ứng
trực tiếp) nhưng đã được xây và xác minh trên phần cứng thật trong dự án mới, nên được ghi lại ở
đây để không bị lạc khỏi bức tranh tổng thể và để tránh trùng lặp công việc với Module D/F ở trên:

- **Hàng chờ lệnh vend từ xa qua VPS** (`apps/admin-web/server.js` + `apps/android-vending/.../RemoteVendPoller.java`):
  một thiết bị di động/trình duyệt gửi lệnh "xuất khay N" tới VPS (`POST /api/devices/:id/vend`),
  Android poll lấy lệnh (`GET /api/devices/:id/next`) và chạy đúng Vend Engine thật (C-12) không qua
  thanh toán. Tương đương một phần vai trò của D-05 (MQTT, hiện thay bằng HTTP polling) và D-08
  (xác nhận từ server, ở đây là "lệnh" chứ không phải "xác nhận thanh toán"). `HARDWARE_VERIFIED`.
- **Trang web điều khiển từ xa** (`apps/admin-web/public/index.html`): giao diện Việt hóa, đăng
  nhập theo Device ID + Token, lưới khay 17–45, lịch sử lệnh theo thời gian thực. Đây là bản phác
  thảo đầu tiên của "Frontend React/Admin Dashboard" ở mục 4 kiến trúc MASTER TASK, nhưng hiện là
  HTML/JS tĩnh phục vụ qua Node `http` thuần, **chưa phải** React/TypeScript như kiến trúc đích.

## Việc đang chờ liên quan trực tiếp tới ma trận này

- **C-03/H-07 (xác nhận hàng rơi vật lý):** vẫn đang chờ người vận hành xác nhận bằng mắt cho lượt
  test Giai đoạn 5 trên khay 17 (commandId `6b99d924-247e-444c-9d3a-d1d6379dd087`, RX10 `status=1`).
  Khi có xác nhận, cập nhật trạng thái C-03/H-07 trong file này và viết `docs/PHASE-5-...md`.
- **B-06/C-08 (ánh xạ motor vật lý, cảm biến rơi):** hai khoảng trống `UNKNOWN` quan trọng nhất của
  toàn bộ ma trận — không có chúng, mọi xác nhận "đã bán hàng thành công" vẫn phải dựa vào con
  người nhìn trực tiếp, không thể tự động hoá hoàn toàn Module A (doanh thu) hay H (hoàn tiền tự
  động) một cách an toàn.
