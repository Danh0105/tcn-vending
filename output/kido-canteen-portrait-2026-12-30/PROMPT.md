# Demo căn tin số — bản dọc theo mẫu người dùng

Công cụ: built-in image_gen, skill imagegen.

Ảnh đầu vào: ảnh giao diện căn tin ngang do người dùng đính kèm ở lượt yêu cầu này. Bản dọc giữ màu xanh-vàng, 10 món với giá và đơn vị trong mẫu, thông tin tài khoản, số dư và hạn mức nợ; bố trí 2 cột × 5 hàng và đưa giỏ hàng xuống dưới. Đây là ảnh demo, không phải bản APK đã triển khai.

Đầu ra: `kido-can-tin-doc.png`.

## Prompt

Use case: ui-mockup / reference-based layout redesign.
EDIT THE MOST RECENT ATTACHED IMAGE: a landscape Vietnamese KIDO school canteen interface with blue/yellow header, student account, 10 product cards and an empty cart on the right.
User request: keep this canteen design and content, but redesign it for a PORTRAIT vending-machine touchscreen.
Create ONE high-resolution portrait UI screenshot with a 9:16 canvas, ideally 1080x1920. Straight-on flat screenshot fills the canvas; no phone frame, no monitor, no mockup background, no perspective. This is the student canteen product-selection UI, not a numbered vending-tray screen.

PRESERVE THE SOURCE VISUAL IDENTITY: vivid royal-blue #1450F5 for header and prices, sunny yellow #FFBC00 for add buttons and banner, near-white/very pale blue main background, white cards with thin pale gray borders, softly rounded corners and restrained subtle shadows. Clear friendly modern sans-serif, accurate Vietnamese diacritics. Preserve the visible small friendly robot mascot from the source in the banner. No navy/mint palette, no numbered trays, no 5x5 tray grid, no desktop sidebar.

PORTRAIT LAYOUT, all content fully visible:
1. Top compact warm yellow banner, around 110px tall, robot mascot at left, subtle food doodles and small blue line label "CĂN TIN SỐ", main friendly Vietnamese banner text "Hôm nay em chọn món gì?". Keep banner modest, not a large hero.
2. Full-width royal-blue student account band under banner, around 140px tall. On left the reference's small circular avatar and exact name "Nguyễn Văn An", secondary "Lớp 5A · Kido School". On right two compact darker-blue rounded balance boxes: "Số dư" with bold yellow "85.000đ"; "Hạn mức nợ" with bold yellow "50.000đ". Both labels and values must be completely visible. Adapt spacing for portrait, avoid cramming and truncation.
3. Compact white category bar with four touch-friendly pills in one row, labels EXACTLY "Tất cả", "Đồ ăn", "Đồ uống", "Ăn vặt". "Tất cả" active royal-blue with white text, other tabs pale gray with navy text.
4. Full-width search field immediately below, thin light gray-blue outline, magnifier icon and placeholder "Tìm món...".
5. MAIN PRODUCT AREA: exactly TWO COLUMNS × FIVE ROWS = TEN product cards, in the same row-major item order as the source. No vertical scrollbar needed in the screenshot. Every card fully visible. The 5 rows should fit approximately between y400 and y1600, use compact wide cards roughly 495x225px with 14–18px gaps. Each card has a wide shallow image region at top, then bold product name, then small muted unit at bottom-left above bold blue price. Bottom-right is the source's compact yellow rounded-square "+" add button. Do not substitute horizontal list rows, do not create additional products, do not duplicate names.
Row 1: "Bánh mì thịt" / unit "ổ" / price "20.000đ"; "Xôi gà" / unit "hộp" / price "25.000đ".
Row 2: "Cơm chiên" / unit "đĩa" / price "30.000đ"; "Mì xào bò" / unit "đĩa" / price "35.000đ".
Row 3: "Bánh bao" / unit "cái" / price "15.000đ"; "Sữa tươi" / unit "hộp" / price "10.000đ".
Row 4: "Trà đào" / unit "ly" / price "18.000đ"; "Nước cam" / unit "ly" / price "20.000đ".
Row 5: "Bánh flan" / unit "hũ" / price "12.000đ"; "Sữa chua" / unit "hũ" / price "10.000đ".
Product imagery: preserve/reuse the reference photograph of the Vietnamese meat baguette on the Bánh mì thịt card, the two takeaway tea cups on the Trà đào card, and the colorful small beverage bottles on the Sữa chua card. For the other seven cards, keep the reference's pale blue placeholder image with a centered small pale-blue fork-and-knife symbol. This is deliberate fidelity to the source; do not invent extra food photos. Crop the existing photographs tastefully to the shallow image slots. Keep photos and placeholders aligned with identical image-area height.
6. BOTTOM CART: transform the reference's large right-hand cart into a compact FULL-WIDTH card pinned BELOW the product grid. Around 250px tall, white rounded card with fine border. First line blue basket icon and bold "Giỏ hàng", small neutral label "0 món". One compact empty-state line "Chưa có món" and secondary "Chạm vào món em thích để thêm vào giỏ". Next row "Tổng cộng" left and bold "0đ" right. At the bottom a full-width muted gray DISABLED button labeled "Thanh toán". Do not show an active payment button with empty cart. No selected items, quantities, or fabricated total.
Tiny subtle footer "BẢN DEMO" is acceptable.

CRITICAL: keep student identity, wallet and debt limit, all ten names, units and prices exact. All text must be clean and readable. All 10 cards plus complete cart visible in the portrait composition. Do not retain horizontal desktop geometry or huge empty cart space. Exclude Windows taskbars, Windows activation watermark, browser bars, system chrome and unrelated logos. Produce a polished faithful portrait adaptation, not an entirely new design.

