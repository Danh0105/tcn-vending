package vn.tcn.vending;

import android.widget.LinearLayout;
import java.io.IOException;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import tcn.mock.MockSerialTransport;
import tcn.mock.MockVend;
import vn.tcn.cash.CashClient;
import vn.tcn.cash.CashScreen;

public final class CashCustomerActivity extends CashScreen {
    @Override protected String title() { return "Thanh toán tiền giấy"; }

    @Override protected void renderState(LinearLayout target, JSONObject state) {
        JSONObject current = state.optJSONObject("current");
        if (current == null) {
            JSONArray history = state.optJSONArray("history");
            JSONObject previous = history == null ? null : history.optJSONObject(0);
            if (previous != null && "COMPLETED".equals(previous.optString("state"))) {
                label(target, "Lượt trước đã xuất hàng mô phỏng: " + vnd(previous.optInt("price")), 18);
            }
            label(target, "Sản phẩm mẫu · Khay 17 · 10.000 ₫", 20);
            button(target, "Bắt đầu giao dịch mẫu", new Runnable() {
                @Override public void run() { submit(action("begin", null, "slot", 17, "price", 10000)); }
            });
            return;
        }
        final String transaction = current.optString("id");
        final int price = current.optInt("price");
        final int slot = current.optInt("slot");
        int stacked = current.optInt("stacked");
        JSONObject escrow = current.optJSONObject("escrow");
        label(target, "Khay " + slot + " · " + vnd(price), 22);
        label(target, "Đã nạp vào hộp " + vnd(stacked), 20);
        label(target, "Đang giữ " + vnd(escrow == null ? 0 : escrow.optInt("amount")), 18);
        label(target, "Còn thiếu " + vnd(price - stacked), 18);
        if (!"ACCEPTING".equals(current.optString("state"))) {
            label(target, "Đang xuất hoặc cần đối soát. Kiểm tra trong ứng dụng quản trị.", 17);
            return;
        }
        if (escrow != null) {
            final String note = escrow.optString("id");
            button(target, "Ghi nhận vào hộp (mô phỏng)", new Runnable() {
                @Override public void run() { submit(action("stack", transaction, "noteId", note)); }
            });
            button(target, "Từ chối tờ đang giữ (mô phỏng)", new Runnable() {
                @Override public void run() { submit(action("reject", transaction, "noteId", note)); }
            });
            return;
        }
        if (stacked < price) {
            if (price - stacked >= 5000) deposit(target, transaction, 5000);
            if (price - stacked >= 10000) deposit(target, transaction, 10000);
        } else {
            button(target, "Xuất hàng mô phỏng", new Runnable() {
                @Override public void run() { vend(transaction, slot, price); }
            });
        }
        if (stacked == 0) {
            button(target, "Hủy giao dịch trống", new Runnable() {
                @Override public void run() { submit(action("cancel", transaction)); }
            });
        }
    }

    private void deposit(LinearLayout target, final String transaction, final int amount) {
        button(target, "Đưa tờ " + vnd(amount) + " (mô phỏng)", new Runnable() {
            @Override public void run() {
                submit(action("escrow", transaction, "noteId", UUID.randomUUID().toString(), "amount", amount));
            }
        });
    }

    private void vend(final String id, final int slot, final int price) {
        final JSONObject reserve = action("reserve", id);
        mutate(new Request() {
            private JSONObject result;

            @Override public JSONObject run(CashClient client) throws IOException, JSONException {
                JSONObject state = client.submit(reserve);
                JSONObject current = state.optJSONObject("current");
                if (current == null || !id.equals(current.optString("id")) || !"VENDING".equals(current.optString("state"))) {
                    return state;
                }
                if (result == null) {
                    String outcome = MockVend.run(id, slot, price, MockSerialTransport.Scenario.SUCCESS_10).name();
                    result = action("result", id, "result", outcome);
                }
                return client.submit(result);
            }
        });
    }
}
