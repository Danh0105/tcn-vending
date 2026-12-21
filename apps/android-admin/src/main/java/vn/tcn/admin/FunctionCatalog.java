package vn.tcn.admin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Condensed, on-device copy of docs/FUNCTIONAL-PARITY-MATRIX.md. Keep the two in sync by hand:
 * this file is for quick lookup on INBOX310, the doc carries the full source/protocol evidence.
 */
final class FunctionCatalog {
    private FunctionCatalog() {}

    private static FunctionEntry f(String code, String name, FunctionStatus status, String risk, String note) {
        return new FunctionEntry(code, name, status, risk, note);
    }

    private static ModuleEntry m(String code, String name, FunctionEntry... items) {
        return new ModuleEntry(code, name, Arrays.asList(items));
    }

    static final List<ModuleEntry> ALL = buildAll();

    private static List<ModuleEntry> buildAll() {
        List<ModuleEntry> all = new ArrayList<ModuleEntry>();

        all.add(m("A", "Doanh thu và tiền mặt",
            f("A-01", "Thông tin doanh thu", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Nguồn: SalesDataActivity.java, Sell.java. Chưa có màn hình trong app mới."),
            f("A-02", "Tổng hợp giao dịch", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Nguồn: Sell.java, VendDBControl.java. VPS đã lưu lịch sử lệnh, chưa tách lớp doanh thu."),
            f("A-03", "Thống kê theo thời gian", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Nguồn: SalesDataActivity.java. Chưa xây."),
            f("A-04", "Thống kê theo phương thức thanh toán", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Mọi giao dịch thật tới nay đều method=16 (xuất từ xa)."),
            f("A-05", "Chốt ca và thu tiền mặt", FunctionStatus.PARTIAL, "Trung bình",
                "Android Admin và Web Admin chốt ca mô phỏng, lưu số kiểm đếm và chênh lệch."),
            f("A-06", "Reset bộ đếm hộp tiền, giữ lịch sử", FunctionStatus.SOURCE_CONFIRMED, "Cao",
                "Lệnh P|92|/P|93| đã biết ID, chưa gửi thật. Gửi nhầm 93 có thể xóa bản ghi bán hàng."),
            f("A-07", "Đối soát thanh toán", FunctionStatus.SOURCE_CONFIRMED, "Trung bình",
                "Nguồn: ServerData.java, PaySettingActivity.java. Chưa có đối soát tự động với VPS.")
        ));

        all.add(m("B", "Sản phẩm",
            f("B-01", "Thông tin sản phẩm", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Nguồn: Goods_info.java, GoodsEdit.java. Chưa có CRUD trong app mới."),
            f("B-02", "Cài đặt giá", FunctionStatus.SOURCE_CONFIRMED, "Cao",
                "Lệnh P|74|slot,value| chưa gửi thật. VendController hiện vend giá cố định \"0\"."),
            f("B-03", "Hình ảnh sản phẩm", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Nguồn: ImageController.java, ImageVideoController.java. Chưa xây."),
            f("B-04", "Quản lý SKU", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Lệnh O|94|/P|94| (mã hàng) chưa gửi thật."),
            f("B-05", "Quản lý khay", FunctionStatus.HARDWARE_VERIFIED, "Trung bình",
                "Đọc work-status qua RX 25 đã xác minh (khay 17). Sửa cấu hình khay chưa làm."),
            f("B-06", "Ánh xạ sản phẩm với motor", FunctionStatus.UNKNOWN, "Cao",
                "TCN-MOTOR-PROTOCOL.md: ánh xạ motor vật lý từ mã khay Common vẫn UNKNOWN."),
            f("B-07", "Quản lý tồn kho", FunctionStatus.PARTIAL, "Thấp",
                "SlotInventory.java đọc work-status; chưa đọc số lượng tồn thật từ RX 25 sống."),
            f("B-08", "Nhập hàng", FunctionStatus.SOURCE_CONFIRMED, "Trung bình",
                "Nguồn: ReplenishActivity.java, RestockWithOnekey.java. Lệnh P|72| chưa gửi thật."),
            f("B-09", "Đồng bộ dữ liệu máy chủ", FunctionStatus.SOURCE_CONFIRMED, "Trung bình",
                "VPS hiện chỉ đồng bộ lệnh vend, chưa đồng bộ catalogue/giá/tồn kho.")
        ));

        all.add(m("C", "Phần cứng",
            f("C-01", "Mở khóa động cơ theo giao thức đã xác minh", FunctionStatus.HARDWARE_VERIFIED, "Cao",
                "A|price|slot|16|| -> RX27 -> RX10 status=1. Khay 17 đã xác nhận thật."),
            f("C-02", "Motor Test", FunctionStatus.PARTIAL, "Cao",
                "P|96|slot| -> RX36/96 (ACK) đã xác nhận. Chuyển động/rơi hàng của lệnh này còn mở."),
            f("C-03", "Vend Test", FunctionStatus.HARDWARE_VERIFIED, "Cao",
                "Luồng bán thật RX10 status=1 đã xác nhận giao thức. Xác nhận hàng rơi vật lý đang chờ."),
            f("C-04", "Cấu hình bộ điều khiển TCN", FunctionStatus.SOURCE_CONFIRMED, "Cao",
                "Toàn bộ ID O/P 1-100 đã lập bảng. Chưa gửi O/P nào ngoài 96."),
            f("C-05", "Đọc trạng thái motor", FunctionStatus.UNKNOWN, "Trung bình",
                "RX33 có hình dạng khung, ý nghĩa mã lỗi chưa xác định."),
            f("C-06", "Đọc danh sách khay", FunctionStatus.HARDWARE_VERIFIED, "Thấp",
                "RX25 quan sát nhiều lần, checksum hợp lệ. Dùng trong Diagnostic MotorInventory."),
            f("C-07", "Đọc nhiệt độ", FunctionStatus.UNKNOWN, "Thấp",
                "RX18 tồn tại nhưng chưa xác minh sơ đồ/đơn vị."),
            f("C-08", "Cảm biến hàng rơi", FunctionStatus.UNKNOWN, "Cao",
                "Chưa xác định trường RX nào báo rơi hàng. Khoảng trống lớn nhất của Module C."),
            f("C-09", "Phát hiện kẹt hàng", FunctionStatus.UNKNOWN, "Cao",
                "ID cấu hình 25 (ngưỡng dòng kẹt) tồn tại, chưa rõ RX báo kẹt."),
            f("C-10", "Xử lý lỗi bo mạch", FunctionStatus.SOURCE_CONFIRMED, "Trung bình",
                "RX33/34 đã biết hình dạng, chưa có UI lỗi chuyên biệt."),
            f("C-11", "Giám sát UART", FunctionStatus.HARDWARE_VERIFIED, "Cao",
                "Lease, termios, counters đã xác minh nhiều baseline."),
            f("C-12", "Vend Engine", FunctionStatus.HARDWARE_VERIFIED, "Cao",
                "packages/tcn-protocol + VendController, state machine đầy đủ, đã chạy thật."),
            f("C-13", "Chống xuất hàng trùng lặp", FunctionStatus.HARDWARE_VERIFIED, "Cao",
                "VendSession chặn phát 2 lệnh A cho 1 khay/session; cờ vending chặn dequeue khi đang bận.")
        ));

        all.add(m("D", "Kết nối và thanh toán",
            f("D-01", "Cài đặt Wi-Fi và Ethernet", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Có thể dùng trực tiếp màn hình Wi-Fi hệ thống Android, không bắt buộc viết lại."),
            f("D-02", "Cấu hình máy chủ", FunctionStatus.NOT_IMPLEMENTED, "Trung bình",
                "RemoteConfig.java hardcode URL/token lúc build, chưa có màn hình cấu hình runtime."),
            f("D-03", "Ngày giờ", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "ID cấu hình 97 (O đọc/P ghi thời gian), chưa gửi thật."),
            f("D-04", "Đồng bộ thời gian", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Cùng ID 97, chưa có đồng bộ định kỳ."),
            f("D-05", "MQTT", FunctionStatus.NOT_IMPLEMENTED, "Trung bình",
                "Stock không có MQTT (dùng socket riêng). Hệ thống mới dùng HTTP polling 4000ms thay thế."),
            f("D-06", "Heartbeat", FunctionStatus.PARTIAL, "Thấp",
                "Vòng poll VPS đóng vai trò heartbeat ngầm; chưa có trường lastSeen/online rõ ràng."),
            f("D-07", "VietQR động", FunctionStatus.NOT_IMPLEMENTED, "Cao",
                "Stock không có VietQR. Cần chọn cổng thanh toán/ngân hàng trước khi code."),
            f("D-08", "Xác nhận thanh toán từ server", FunctionStatus.SOURCE_CONFIRMED, "Cao",
                "Nguồn: CommunicationServer.java, AES_Helper.java. Chưa có vì chưa thu tiền (xem H-05)."),
            f("D-09", "Payment Adapter cho tiền mặt", FunctionStatus.PARTIAL, "Cao",
                "Đã xác nhận model CBA9. SDK decode Common ở chế độ quan sát; đường dây và giao thức lắp thực tế còn chờ kiểm tra. " +
                "ttymxc2 là cổng GPS, không phải cash. Chip sc16is7x2 (ttyES0/ttyES1) mới phát hiện có số liệu driver tăng mạnh khi đọc " +
                "thụ động nhưng không ghi được byte nào — nhiều khả năng nhiễu điện, chưa xác nhận là cash. Xem CBA9-HARDWARE.md."),
            f("D-10", "Payment Adapter cho Visa", FunctionStatus.NOT_IMPLEMENTED, "Cao",
                "Stock chỉ có POS UnionPay (langfang/shengtu/unionpay), không có Visa. Cần xác định thiết bị trước."),
            f("D-11", "Hàng chờ đồng bộ offline", FunctionStatus.PARTIAL, "Trung bình",
                "VPS đã có hàng chờ bền chiều server->thiết bị. Chiều thiết bị->server khi mất mạng chưa có.")
        ));

        all.add(m("E", "Bảo mật và quản trị",
            f("E-01", "Đăng nhập quản trị", FunctionStatus.PARTIAL, "Trung bình",
                "admin-web có đăng nhập Device ID + Token, chưa phải tài khoản quản trị có vai trò."),
            f("E-02", "Đăng nhập nhân viên nhập hàng", FunctionStatus.UNKNOWN, "Trung bình",
                "Chưa đọc sâu LoginMenu.java để xác nhận có phân vai trò riêng hay không."),
            f("E-03", "Đăng nhập kỹ thuật viên", FunctionStatus.UNKNOWN, "Trung bình",
                "Diagnostic hiện không có đăng nhập; ai cài APK cũng dùng được."),
            f("E-04", "Thay đổi mật khẩu", FunctionStatus.SOURCE_CONFIRMED, "Trung bình",
                "Nguồn: PasswordManage.java. Token VPS hiện là bí mật cố định, chưa có luồng đổi qua UI."),
            f("E-05", "Phân quyền RBAC", FunctionStatus.NOT_IMPLEMENTED, "Trung bình",
                "Không tìm thấy RBAC trong stock. Yêu cầu mới, cần định nghĩa vai trò/quyền."),
            f("E-06", "Cảnh báo mật khẩu mặc định", FunctionStatus.NOT_IMPLEMENTED, "Thấp",
                "Không tìm thấy lớp tương ứng trong stock."),
            f("E-07", "Xóa dữ liệu có xác nhận và sao lưu", FunctionStatus.SOURCE_CONFIRMED, "Cao",
                "Có tiền lệ backup thủ công (research/backup/), chưa có nút xóa có xác nhận trong UI."),
            f("E-08", "Nhật ký quản trị", FunctionStatus.NOT_IMPLEMENTED, "Trung bình",
                "Khác F-06 (log kỹ thuật). VPS có lịch sử lệnh vend, chưa bao phủ các hành động quản trị khác."),
            f("E-09", "Khóa máy từ xa", FunctionStatus.SOURCE_CONFIRMED, "Cao",
                "ID cấu hình 36 (ngoài phục vụ) là gần nhất, chưa gửi thật."),
            f("E-10", "Xác thực máy chủ", FunctionStatus.HARDWARE_VERIFIED, "Cao",
                "Bearer token + timingSafeEqual trên VPS đã kiểm chứng end-to-end.")
        ));

        all.add(m("F", "Hệ thống",
            f("F-01", "Cập nhật phần mềm có xác minh chữ ký", FunctionStatus.SOURCE_CONFIRMED, "Cao",
                "Nguồn: Updatepro.java, UpdateManager.java. Chưa rõ có ký số thật hay chỉ check phiên bản."),
            f("F-02", "Quảng cáo hình ảnh và video", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Nguồn: AisleDisplay/AislePics/AisleSlotAd.java. Chưa xây."),
            f("F-03", "Quản lý lịch phát quảng cáo", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Nguồn: RemoutAdvertControl.java, AdvertInfo.java. Chưa xây."),
            f("F-04", "Hỗ trợ từ xa", FunctionStatus.NOT_IMPLEMENTED, "Trung bình",
                "Khác với hàng chờ lệnh vend từ xa đã có. Chưa xem log/màn hình từ xa."),
            f("F-05", "Tự kiểm tra máy", FunctionStatus.IMPLEMENTED, "Trung bình",
                "HardwareBench/HardwareRuntimeTests đã có cho phạm vi UART. Chưa mở rộng toàn máy."),
            f("F-06", "Nhật ký hệ thống", FunctionStatus.HARDWARE_VERIFIED, "Thấp",
                "LogStore/LogProvider đã export log, lọc theo PID, kiểm trên thiết bị thật."),
            f("F-07", "Thoát ứng dụng", FunctionStatus.NOT_IMPLEMENTED, "Thấp",
                "Chưa có nút thoát riêng, chỉ dùng back/home chuẩn Android."),
            f("F-08", "Khởi động cùng Android", FunctionStatus.UNKNOWN, "Trung bình",
                "Stock có BootBroadcastReceiver (biết qua manifest, chưa đọc source). App mới chưa có receiver."),
            f("F-09", "Khôi phục sau mất điện", FunctionStatus.UNKNOWN, "Cao",
                "Nguồn gốc cho \"mất tiền không nhận hàng\" nếu không xử lý đúng. Chưa có cơ chế."),
            f("F-10", "Sao lưu và khôi phục dữ liệu", FunctionStatus.PARTIAL, "Cao",
                "Có quy trình thủ công research/backup/. Chưa có nút tự động trong app."),
            f("F-11", "Giám sát CPU, RAM, bộ nhớ", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "Nguồn: SystemInfo.java. Chưa xây."),
            f("F-12", "Rollback ứng dụng", FunctionStatus.PARTIAL, "Cao",
                "restore-original-app.ps1 đưa máy về app gốc. Chưa có rollback giữa các bản app mới.")
        ));

        all.add(m("G", "Tình trạng máy",
            f("G-01", "Hiển thị loại bo mạch", FunctionStatus.UNKNOWN, "Thấp",
                "protocolbjs/MachineInfo.java là họ giao thức khác (BJS), không áp dụng cho Common."),
            f("G-02", "Phiên bản firmware", FunctionStatus.PARTIAL, "Thấp",
                "Firmware 17111.8 đã biết qua xác nhận vận hành. RX31 (qua UART) chưa capture."),
            f("G-03", "Trạng thái nhận tiền", FunctionStatus.SOURCE_CONFIRMED, "Thấp",
                "RX1-4 chưa capture thật, máy hiện không có giao dịch tiền mặt."),
            f("G-04", "Trạng thái cảm biến", FunctionStatus.PARTIAL, "Trung bình",
                "RX19/38 đã decode ở SDK, chưa có màn hình trạng thái cảm biến riêng."),
            f("G-05", "Trạng thái kết nối server", FunctionStatus.PARTIAL, "Thấp",
                "admin-web poll 3s có tín hiệu ngầm, chưa có badge online/offline rõ ràng."),
            f("G-06", "Trạng thái UART", FunctionStatus.HARDWARE_VERIFIED, "Trung bình",
                "ConnectionState/SerialOwnershipGuard đã xác minh nhiều baseline."),
            f("G-07", "Hàng chờ", FunctionStatus.HARDWARE_VERIFIED, "Thấp",
                "admin-web hiển thị lịch sử lệnh pending/dispatched/done, đã chạy thật."),
            f("G-08", "Lịch sử lỗi", FunctionStatus.PARTIAL, "Thấp",
                "LogStore ghi mọi lỗi kỹ thuật, chưa có màn hình lỗi đã lọc riêng."),
            f("G-09", "Lắp đặt máy mới theo 7 bước", FunctionStatus.NOT_IMPLEMENTED, "Thấp",
                "Không tìm thấy wizard tương ứng trong stock. Cần làm rõ 7 bước cụ thể trước khi xây."),
            f("G-10", "Tìm kiếm chức năng theo số hoặc tên", FunctionStatus.IMPLEMENTED, "Thấp",
                "Chính là ô tìm kiếm ở màn hình chính của app Quản trị này.")
        ));

        all.add(m("H", "Giao diện khách hàng (app Chọn Nước)",
            f("H-01", "Danh sách sản phẩm", FunctionStatus.PARTIAL, "Thấp",
                "VendingActivity hiển thị lưới số khay, chưa có tên sản phẩm."),
            f("H-02", "Hình ảnh và giá", FunctionStatus.NOT_IMPLEMENTED, "Trung bình",
                "RX25 đã có trường giá, chưa đọc sống vào UI vend (hiện vend giá cố định \"0\")."),
            f("H-03", "Chọn sản phẩm", FunctionStatus.HARDWARE_VERIFIED, "Trung bình",
                "H|slot| -> RX27 đã xác nhận thật qua nhiều lượt tap cục bộ và lệnh VPS."),
            f("H-04", "Giỏ hàng", FunctionStatus.NOT_IMPLEMENTED, "Cao",
                "Common là giao thức 1 khay/giao dịch. Cần quyết định kiến trúc trước khi xây."),
            f("H-05", "Thanh toán", FunctionStatus.PARTIAL, "Cao",
                "Android Customer có luồng tiền mặt mô phỏng, tách tiền đang giữ, đã vào hộp và giao dịch hoàn tất."),
            f("H-06", "Trạng thái đang xuất hàng", FunctionStatus.PARTIAL, "Thấp",
                "Badge trạng thái đã hiển thị cho cả tap cục bộ và lệnh từ xa."),
            f("H-07", "Xác nhận nhận hàng", FunctionStatus.NOT_IMPLEMENTED, "Cao",
                "Chưa gắn RX19 (cửa) vào luồng xác nhận. Hiện phụ thuộc hoàn toàn vào xác nhận bằng mắt."),
            f("H-08", "Xử lý lỗi và hoàn tiền", FunctionStatus.NOT_IMPLEMENTED, "Cao",
                "RX29 (hoàn tiền) đã biết khung. Phụ thuộc H-05 (chưa thu tiền thì chưa có gì hoàn)."),
            f("H-09", "Quảng cáo khi không có khách", FunctionStatus.NOT_IMPLEMENTED, "Thấp",
                "Chưa có màn hình chờ/quảng cáo khi không tương tác.")
        ));

        return all;
    }
}
