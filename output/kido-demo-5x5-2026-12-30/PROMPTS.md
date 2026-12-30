# KIDO — demo giao diện máy hiện tại, lưới 5 × 5

Hai ảnh dựng dựa trực tiếp trên `F:/tcn-vending/build/ui-preview/tcn19-grid.png`, theo yêu cầu giữ màn hình dọc, đầu trang xanh đậm, nền xanh nhạt, thẻ trắng và số khay lớn. Mỗi ảnh có đúng 25 khay, đánh số 01–25 theo 5 cột và 5 hàng.

- `kido-may-ban-hang-5x5.png`: chọn khay và lựa chọn QR hoặc tiền mặt.
- `kido-can-tin-5x5.png`: tài khoản học sinh, số dư ví và giỏ hàng ở cuối màn hình.

Đây là ảnh demo, không phải ảnh chụp bản APK đã sửa. Sản phẩm, giá, tồn kho, tài khoản và số dư đều minh họa. Hai ảnh này thay thế phương án demo ngang ban đầu khi trình bày cho khách.

Công cụ: built-in image_gen, theo skill imagegen. Logo tham chiếu: `C:/Users/Danh/Downloads/Logo.72becb65a5eeb6ce6097.png`.

## Prompt máy bán hàng

Use case: ui-mockup / reference-based precise UI edit.
Create a client demo image DIRECTLY BASED ON INPUT IMAGE 1, the user's CURRENT Android vending APK screen "tcn19-grid.png". Input image 2 is their KIDO brand logo to insert at small size. The reference screenshot is the mandatory design source. The client's correction is: preserve their actual portrait vending UI and use a 5 by 5 tray layout.
OUTPUT: ONE portrait Android kiosk screenshot, 1080 by 1920 or the exact same 9:16 aspect ratio, full bleed, front-facing, no phone or monitor frame, no surrounding presentation slide.
VISUAL INVARIANTS FROM IMAGE 1: retain its solid dark petrol/navy header #102F3F, pale icy mint body background #EAF4F5, dark petrol text, mint/teal accents, simple Android sans-serif typography, flat white softly rounded rectangular tray cards with fine light blue-gray outlines. Preserve the austere utilitarian kiosk appearance, density, alignment and large legible numbered trays. Do not substitute a new modern web dashboard. Do not use cobalt blue interface colors, a wide-screen layout, large hero banners, photographic product cards, decorative illustrations, or a right sidebar. The logo is the only decorative image.
GEOMETRY: full width header around y0–180. Two equal-width tab buttons below around y195–275. One compact status/identity line around y290–335. Tray grid roughly x30–1050, y355–1645. EXACTLY FIVE COLUMNS and EXACTLY FIVE ROWS of cards, all 25 cards fully visible, equal size and equal gaps. Never show a sixth row, never show tray 26 or higher. Five cards across each row:
row 1: 01 02 03 04 05
row 2: 06 07 08 09 10
row 3: 11 12 13 14 15
row 4: 16 17 18 19 20
row 5: 21 22 23 24 25.
CARD STRUCTURE matches the source: a small muted product name at top replaces "Mẫu"; very large bold two-digit tray number in center; a short thin mint horizontal line; bold dark teal VND price below; tiny muted stock text "Còn 8" at bottom replaces the dash. No product photos. No plus buttons inside cards.
For each of the FIVE rows, the same products and prices by column: column 1 "Nước suối" / "8.000đ"; column 2 "Sữa tươi" / "10.000đ"; column 3 "Trà đào" / "12.000đ"; column 4 "Bánh quy" / "10.000đ"; column 5 "Snack" / "12.000đ". Distinct tray numbers remain exactly as listed.
FOOTER: compact full-width customer action area below all 25 cards, not overlapping grid. Tiny centered note just above Android navigation bar: "BẢN DEMO • Dữ liệu minh họa". At the very bottom preserve the source's thin black Android system navigation bar with back, home and recent apps icons.
TYPOGRAPHY: render all Vietnamese text crisply with correct diacritics. Replace source placeholder prices in "đơn vị" with specified VND prices. Do not show "Chưa đặt hệ số tiền". Do not show technical integration details. No additional cards, no hidden rows, no missing tray numbers, no app redesign.
LOGO: place supplied input image 2 small and intact at the top left within the dark header, around 85–100px tall; preserve its KIDO letters, cream gold badge, robots and flowers, do not redraw the brand. Set header text to its right, balance to far right. The logo must not displace the five-column grid.
SCREEN VARIANT: VENDING MACHINE.
Dark header: small mint eyebrow "KIDO • MÁY BÁN HÀNG"; large white heading "Chọn sản phẩm". Far right mint balance label "Số dư" and white amount "0đ".
Two equal tabs: "Máy bán hàng" is active with mint fill and navy text; "Căn tin số" is inactive white/pale with thin border.
Compact status line above the grid: "Chọn khay để thanh toán QR hoặc tiền mặt".
Grid: tray 01 alone selected with a slightly thicker teal outline and very pale mint fill, all other cards white. Keep large 01 visible.
Full-width bottom customer action panel, pale mint/white: first row text left "Đã chọn: Khay 01" and right bold amount "8.000đ". Below, two equal large rectangular touch buttons side by side: left dark petrol button with simple QR outline icon and white label "QR ngân hàng"; right mint button with simple banknote outline icon and navy label "Tiền mặt". No actual QR code and no fake successful payment.
Result should look like the supplied current APK screenshot populated with product names and KIDO branding, with exactly 25 tray tiles, not like a generic app redesign.

## Prompt căn tin

Use case: ui-mockup / reference-based precise UI edit.
Create a client demo image DIRECTLY BASED ON INPUT IMAGE 1, the user's CURRENT Android vending APK screen "tcn19-grid.png". Input image 2 is their KIDO brand logo to insert at small size. The reference screenshot is the mandatory design source. The client's correction is: preserve their actual portrait vending UI and use a 5 by 5 tray layout.
OUTPUT: ONE portrait Android kiosk screenshot, 1080 by 1920 or the exact same 9:16 aspect ratio, full bleed, front-facing, no phone or monitor frame, no surrounding presentation slide.
VISUAL INVARIANTS FROM IMAGE 1: retain its solid dark petrol/navy header #102F3F, pale icy mint body background #EAF4F5, dark petrol text, mint/teal accents, simple Android sans-serif typography, flat white softly rounded rectangular tray cards with fine light blue-gray outlines. Preserve the austere utilitarian kiosk appearance, density, alignment and large legible numbered trays. Do not substitute a new modern web dashboard. Do not use cobalt blue interface colors, a wide-screen layout, large hero banners, photographic product cards, decorative illustrations, or a right sidebar. The logo is the only decorative image.
GEOMETRY: full width header around y0–180. Two equal-width tab buttons below around y195–275. One compact status/identity line around y290–335. Tray grid roughly x30–1050, y355–1645. EXACTLY FIVE COLUMNS and EXACTLY FIVE ROWS of cards, all 25 cards fully visible, equal size and equal gaps. Never show a sixth row, never show tray 26 or higher. Five cards across each row:
row 1: 01 02 03 04 05
row 2: 06 07 08 09 10
row 3: 11 12 13 14 15
row 4: 16 17 18 19 20
row 5: 21 22 23 24 25.
CARD STRUCTURE matches the source: a small muted product name at top replaces "Mẫu"; very large bold two-digit tray number in center; a short thin mint horizontal line; bold dark teal VND price below; tiny muted stock text "Còn 8" at bottom replaces the dash. No product photos. No plus buttons inside cards.
For each of the FIVE rows, the same products and prices by column: column 1 "Nước suối" / "8.000đ"; column 2 "Sữa tươi" / "10.000đ"; column 3 "Trà đào" / "12.000đ"; column 4 "Bánh quy" / "10.000đ"; column 5 "Snack" / "12.000đ". Distinct tray numbers remain exactly as listed.
FOOTER: compact full-width customer action area below all 25 cards, not overlapping grid. Tiny centered note just above Android navigation bar: "BẢN DEMO • Dữ liệu minh họa". At the very bottom preserve the source's thin black Android system navigation bar with back, home and recent apps icons.
TYPOGRAPHY: render all Vietnamese text crisply with correct diacritics. Replace source placeholder prices in "đơn vị" with specified VND prices. Do not show "Chưa đặt hệ số tiền". Do not show technical integration details. No additional cards, no hidden rows, no missing tray numbers, no app redesign.
LOGO: place supplied input image 2 small and intact at the top left within the dark header, around 85–100px tall; preserve its KIDO letters, cream gold badge, robots and flowers, do not redraw the brand. Set header text to its right, balance to far right. The logo must not displace the five-column grid.
SCREEN VARIANT: STUDENT CANTEEN on the SAME vending-machine Android APK, using the exact SAME 5-column by 5-row tray layout.
Dark header: small mint eyebrow "KIDO • CĂN TIN SỐ"; large white heading "Chọn sản phẩm". Far right mint balance label "Số dư ví" and white amount "150.000đ".
Two equal tabs: "Máy bán hàng" is inactive white/pale with thin border; "Căn tin số" is active with mint fill and navy text.
Compact single-line identity strip above grid: small outline person icon, "Minh Anh • Lớp 5A" on left; "Đăng xuất" on right.
Grid: trays 01 and 02 selected with slightly thicker teal outlines and very pale mint fill, all other cards white. Keep very large tray numbers and same product names/prices intact. No plus/minus controls inside cards and no sidebar cart.
Full-width bottom cart strip below grid, small first line "Giỏ hàng: Khay 01 + Khay 02". Next line at left "2 sản phẩm" and bold total "18.000đ"; at right a large dark petrol rectangular touch CTA with white label "Thanh toán bằng ví". Keep layout compact and spacious enough for all 25 cards to be visible.
No face recognition, no QR login, no new unshown features. Result should look like the supplied current APK screenshot with the canteen tab active, KIDO branding, student wallet and a compact bottom cart, with exactly 25 tray tiles.

