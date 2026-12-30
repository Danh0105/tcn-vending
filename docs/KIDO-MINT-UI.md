# Giao diện KIDO xanh mint và màn hình quảng cáo

## Triển khai 30/12/2026

Đã triển khai VPS với release `board-kido-mint-20261230`, service hoạt động và HTTPS trả 200 cho giao diện, 401 cho API chưa đăng nhập. Backup server tại `/var/www/tcn-vending-sync/backups/board-kido-mint-20261230`.

Đã cài 1.12.0 trên INBOX310 `192.168.1.59:5555`, giữ dữ liệu, backup APK/database tại `build/inbox310-install-backup/20261230-before-1.12.0`. Sửa hiển thị `main` thành block cho WebView Android cũ. Khôi phục riêng khóa đồng bộ đã đối chiếu với registry; server nhận appVersion 1.12.0 và biên nhận quảng cáo READY revision 0 (chưa có video). Bo chưa nhận diện nên chưa có danh sách sản phẩm/số dư; chưa xác nhận bán hàng hoặc phát video thật trên thiết bị.

Phiên bản APK: **1.12.1 / code 16**, `vn.tcn.vending.universal`.

## Giao diện và xem trước

Nguồn dùng chung cho APK và trình duyệt:
`apps/android-vending/uart-readonly/assets/kiosk/`.
Vite phục vụ và đóng gói chính các tệp này tại `/kiosk/`.

- `/kiosk/index.html?preview=1`: 25 sản phẩm minh họa, thao tác thanh toán chỉ hiện thông báo demo.
- `/kiosk/index.html?preview=1&screen=ad`: màn hình chào/quảng cáo. Chạm bất kỳ vị trí nào để vào chọn món.
- APK không bật dữ liệu minh họa; sản phẩm, giá, tồn và số dư lấy từ `Shop` hiện có. Tên trống hiển thị `Sản phẩm NN` với hình hộp trung tính. Các hình nước/sữa/trà/bánh/snack là minh họa SVG theo tên, không phải ảnh sản phẩm thực tế.
- Thẻ có chuyển động nhẹ, trạng thái đã chọn/hết hàng, QR/tiền mặt cố định dưới màn hình, có bố cục dọc/ngang và hỗ trợ giảm chuyển động trên trình duyệt.
- Căn tin số mở luồng Android hiện có. Giữ logo khoảng 2 giây để mở đăng nhập quản trị tại máy.

## Quản lý video

Trang admin đang dùng `LiveAdmin`, mục **Màn hình & quảng cáo**:

1. Chọn máy.
2. Tải MP4 từ máy tính hoặc thêm liên kết HTTPS trực tiếp tới `.mp4`.
3. Đổi tên, sắp xếp, gỡ video, đặt lời nhắc và thời gian chờ 15–600 giây.
4. Xem thử và bấm **Lưu và gửi đến máy**.

Tối đa 4 video, 80 MB/video. Nên mã hóa H.264 720p cho INBOX310. Phát không tiếng. Tệp tải lên phải có MP4 `ftyp`; việc định dạng đúng không bảo đảm codec được thiết bị hỗ trợ. Video lỗi sẽ trở về màn hình chào, lời nhắc chạm luôn có sẵn. Không kèm video quảng cáo hay âm nhạc bên ngoài trong bản dựng.

Cấu hình có revision và kiểm tra xung đột khi nhiều admin cùng sửa. Android nhận qua phản hồi đồng bộ bo đã xác thực, tải video trên luồng riêng, giới hạn dung lượng/thời gian, lưu bằng tệp tạm rồi đổi tên. Không gửi khóa thiết bị tới máy chủ video bên ngoài. Giữ kiểm tra TLS/hostname. Máy gửi lại revision, trạng thái tải và số video đã lưu; admin phân biệt chờ nhận, đang tải, đã lưu và lỗi. Đây là xác nhận tải tệp, không phải xác nhận video đã phát thành công.

Mỗi lần thao tác trên màn hình mua hàng bắt đầu lại thời gian chờ quảng cáo (mặc định 60 giây). Từ 1.12.1, máy có thể hiện quảng cáo khi đang chờ nhận diện bo. Máy vẫn chặn quảng cáo nếu lần đọc gần nhất còn tiền, đang thanh toán, hoàn tiền, cần đối soát hoặc đang quản trị. Phiên căn tin đã đăng nhập vẫn có thời hạn riêng. Chạm màn hình dừng video và mở lại màn hình chọn món. Mất mạng vẫn phát tệp đã tải. Khi chưa có video, máy hiển thị màn hình chào KIDO.

## API và triển khai

- `GET /api/sync/devices/:id/advertising`: cấu hình và biên nhận.
- `PUT /api/sync/devices/:id/advertising`: `{ expectedRevision, config }`, cần phiên admin và Origin đúng.
- `POST /api/sync/media`: nội dung `video/mp4`, cần phiên admin/Origin, tối đa 80 MB.
- `GET|HEAD /api/sync/media/:uuid.mp4`: video quảng cáo công khai, hỗ trợ HTTP Range.
- `POST /api/sync/board`: nhận/trả trường `advertising`, dùng xác thực thiết bị hiện có.

Tệp video máy chủ nằm trong `StateDirectory/media`. Gỡ khỏi danh sách sẽ ngừng phân phối video; chưa tự xóa tệp trên máy chủ vì máy khác có thể còn sử dụng URL. Trên Android, cache thuộc ứng dụng được dọn khi tải danh sách mới.

`services/vending-sync/deploy-board.sh` đã bổ sung `advertising.js`, `media.js` và Nginx location riêng cho upload 80 MB / 180 giây. Gói service cần gồm các module này. Chưa chạy triển khai VPS hoặc cài lại máy trong lần thay đổi này.

Build:

```powershell
$env:JAVA_HOME='F:\tcn-vending\build\jdk\jdk-17.0.21.1+2'
$env:PATH="$env:JAVA_HOME\bin;$env:PATH"
powershell -ExecutionPolicy Bypass -File apps/android-vending/passive/build.ps1 -Kiosk -SdkRoot F:\tcn-vending\build\sdk -BuildToolsVersion android-16
```

Build sửa dấu phân cách đường dẫn tài nguyên do aapt2 Windows cũ tạo ra để `AssetManager` đọc đúng `assets/kiosk/index.html`.

## Kiểm tra

- MCP Chrome DevTools: ảnh màn hình mua hàng/quảng cáo dọc 940×1672; kích thước bố cục ngang 1920×1080; chạm thoát quảng cáo, hết hàng, đổi giá và khóa khi bận.
- Admin trên máy chủ thử nghiệm loopback: lưu lời nhắc/thời gian chờ qua UI và đọc lại API. Tạo một MP4 H.264 không tiếng bằng canvas chỉ để thử; upload trả 201, trình duyệt giải mã 320×180, phát lặp hai lần và dừng ngay khi chạm. Không đưa video thử vào APK hay danh sách sản xuất.
- Node: 11 kiểm thử đồng bộ, bao gồm cấu hình từng máy, revision, auth/Origin, biên nhận, upload MP4 và HTTP Range.
- Frontend: build TypeScript/Vite; 16 kiểm thử. Node 26 trên máy này cần `NODE_OPTIONS=--localstorage-file=F:\tcn-vending\build\ui-preview\vitest-storage` cho bộ kiểm thử store cũ.
- `tools/test.ps1`: các nhóm protocol, bo, tiền mặt và checkout đều qua.
- APK: biên dịch và kiểm tra chữ ký API 17/25. Kiểm tra thực tế WebView, giải mã video, HTTPS tải video, cảm ứng và thanh toán trên INBOX310 vẫn cần thực hiện sau khi cài.

Các API WebView dùng trong lớp cầu nối được đối chiếu với [tài liệu Android WebView](https://developer.android.com/reference/android/webkit/WebView) và [WebSettings](https://developer.android.com/reference/android/webkit/WebSettings). Cầu nối chỉ dành cho HTML đóng gói; chặn điều hướng và tài nguyên trang từ mạng.
