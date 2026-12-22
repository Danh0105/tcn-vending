# Vending Machine Admin

## Bản tích hợp INBOX310

Source gốc: `Lenguyen420/vending_machine_admin`, commit
`97796811de4ca8d115ae8da1106c598c5c73d6e5`.

Entry `src/App.tsx` hiện mở `src/pages/LiveAdmin.tsx`, dùng `/api/sync` cùng origin.
Dashboard, sản phẩm, giao dịch và lịch sử đồng bộ lấy từ dịch vụ
`services/vending-sync`; không tải seed/localStorage của bản mô phỏng.

Đăng nhập dùng cookie HttpOnly/Secure; mật khẩu được provision trên VPS, không nằm
trong bundle. Cấu hình Nginx phải proxy `/api/sync/` tới dịch vụ nội bộ. Frontend
đọc lại mỗi 10 giây; Android gửi snapshot mỗi 15 giây sau lượt đồng bộ trước.
Thay đổi tên, giá, tồn kho và bật bán chỉ thành công khi thiết bị xác nhận. Giao dịch
MOCK được gắn nhãn riêng, không tính vào doanh thu thật.

Các trang và test demo gốc được giữ để tham khảo nhưng không được mount trong
bản production này. Phần hướng dẫn demo bên dưới mô tả source gốc, không phải
chức năng đang nối máy thật. Backend đồng bộ có kiểm thử riêng bằng
`node --test services/vending-sync/sync.test.js` từ root repository.

## Tài liệu source mô phỏng gốc

## Chạy cục bộ

Dùng Node.js 22.12 trở lên hoặc Node.js 20.19 thuộc nhánh 20.x.

```sh
npm install
npm run dev
npm run test
npm run lint
npm run type-check
npm run build
```

Vite in địa chỉ xem trước trong terminal. Bản production nằm trong `dist/`. Dùng `npm run preview` để kiểm tra bản build.

## Thử một giao dịch

1. Mở **Thẻ & ví**, tìm thẻ mẫu **CARD000028** của Nguyễn Văn A. Ví ban đầu có **150.000 ₫**.
2. Trong **Máy bán hàng**, mở **VM001**. Tab **Kệ sản phẩm** cho thấy ô **A01** chứa Coca Cola 330ml, giá **12.000 ₫** và tồn **8/10**.
3. Chọn **Mô phỏng mua hàng**, ô A01, phương thức thẻ nội bộ và CARD000028. Kịch bản thành công giảm tồn xuống 7/10 và số dư xuống 138.000 ₫.
4. Mở chi tiết đơn và hoàn tiền. Ví trở về 150.000 ₫. Kho ghi nhận một sản phẩm đã xuất.
5. Dùng **Kho hàng → Thao tác tồn kho** để lập phiếu tiếp hàng. Báo cáo doanh thu thuần ghi nhận tiền hoàn theo ngày bán và tab **Hoàn tiền** tra cứu theo ngày hoàn.

## Cấu trúc và lưu trữ

- `src/pages` chứa màn hình theo route. `src/components` chứa layout, thành phần dùng chung và thành phần theo nghiệp vụ.
- `src/datas` tạo dữ liệu demo qua các nghiệp vụ trong `src/services`. Các loại dữ liệu, route, bộ lọc và tiện ích nằm trong `types`, `static`, `hooks`, `utils`.
- `src/stores` chứa store Zustand và selector. Dữ liệu demo được lưu theo phiên bản tại khóa LocalStorage `vending-admin-demo-v1`. Đơn mua và ví là dữ liệu giả lập cục bộ; không có đồng bộ giữa các trình duyệt.
- Để khôi phục bộ mẫu, mở **Cài đặt → Đặt lại dữ liệu** và xác nhận. Thao tác thay toàn bộ dữ liệu demo của trình duyệt hiện tại.

## Triển khai Vercel

Chọn thư mục `vending-machine-admin` làm Root Directory của dự án Vercel, chọn framework preset **Vite**, build command `npm run build` và thư mục output `dist`. `vercel.json` đã khai báo SPA rewrite để tải trực tiếp các đường dẫn như `/machines/...`. Biến `VITE_APP_NAME` là tùy chọn, xem `.env.example`.
