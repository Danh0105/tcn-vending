package vn.tcn.cash;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import java.text.DateFormat;
import java.util.Date;
import org.json.JSONArray;
import org.json.JSONObject;

public abstract class HardwareCashScreen extends CashScreen {
    @Override protected final boolean hardware() { return true; }
    @Override protected final String title() { return customerOnly() ? "Tiền mặt trên máy" : "Giám sát hộp tiền thật"; }

    @Override protected final void renderState(LinearLayout target, JSONObject state) {
        if (!customerOnly()) {
            label(target, "CASH TEST · CBA9 chưa xác minh", 19);
            label(target, state.optBoolean("mainboardObservationFresh") ? "Có telemetry bo gần đây"
                    : "Chưa có telemetry bo mới", 16);
        }
        label(target, "Bộ nhận: " + (state.isNull("lastObservedAt") ? "chưa nhận dữ liệu" : "chưa xác minh trạng thái"), 19);
        String balance = state.optBoolean("balanceConflict") ? "có snapshot mâu thuẫn"
                : state.isNull("balance") ? "chưa quan sát" : state.optString("balance") + " đơn vị bo";
        label(target, "Số dư bo báo: " + balance, 20);
        if (!state.isNull("balanceAt")) {
            label(target, "Ghi nhận " + date(state.optLong("balanceAt"))
                    + (state.optBoolean("balanceFresh") ? "" : " · Dữ liệu cũ"), 15);
        }
        JSONObject selection = state.optJSONObject("selected");
        label(target, selection == null ? "Giá: chưa có thông tin chọn khay mới"
                : "Khay " + selection.optInt("slot") + " · Giá bo báo " + selection.optString("price"), 17);
        label(target, "Còn thiếu: chưa xác minh đơn vị và hệ số", 17);
        JSONObject note = state.optJSONObject("lastNote");
        if (note != null) {
            label(target, "Tờ gần nhất: " + note.optString("denomination") + " đơn vị bo · "
                    + physical(note.optString("physicalState")), 17);
        }
        label(target, "Quan sát cần đối soát: " + state.optInt("pending") + " · Chưa xác minh tổng VND", 17);
        if (customerOnly()) return;
        label(target, state.optBoolean("reviewRequired") ? "REVIEW_REQUIRED · Cần đối soát"
                : "Trạng thái chỉ quan sát", 17);
        label(target, "Tổng nạp, số dư phần mềm và chênh lệch · Chưa xác minh", 16);
        JSONObject validator = state.optJSONObject("validatorInfo");
        if (validator != null) {
            label(target, "RX22 · Decimal " + validator.optString("decimalPoint") + " · Scale "
                    + validator.optString("scaleFactor") + " · " + date(validator.optLong("at")), 16);
        }
        JSONObject shift = state.optJSONObject("shift");
        if (shift == null) return;
        label(target, "Đã xác nhận vào hộp " + vnd(shift.optLong("stacked")), 19);
        label(target, "Đã xác nhận giao hàng " + vnd(shift.optLong("delivered")), 19);
        label(target, "Số tờ theo mệnh giá (VND): " + shift.optJSONObject("denominations"), 16);
        final EditText counted = field(target, "Số VND kiểm đếm", InputType.TYPE_CLASS_NUMBER);
        button(target, "Chốt ca", new Runnable() {
            @Override public void run() {
                final long total;
                try { total = Long.parseLong(counted.getText().toString()); }
                catch (NumberFormatException error) { counted.setError("Nhập số kiểm đếm."); return; }
                new AlertDialog.Builder(HardwareCashScreen.this).setTitle("Chốt ca đối soát?")
                        .setMessage("Kiểm đếm " + vnd(total))
                        .setNegativeButton("Hủy", null)
                        .setPositiveButton("Ghi sổ", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                submit(action("close", null, "counted", total));
                            }
                        }).show();
            }
        }).setEnabled(state.optInt("pending") == 0);
        entries(target, "Chờ đối soát / chưa hoàn thành", state.optJSONArray("reviews"), true);
        entries(target, "Lịch sử sự kiện", state.optJSONArray("history"), false);
        entries(target, "Nhật ký xác nhận", state.optJSONArray("journal"), false);
        entries(target, "Lịch sử chốt ca", state.optJSONArray("shifts"), false);
    }

    private void entries(LinearLayout target, String title, JSONArray rows, boolean actionable) {
        label(target, title, 20);
        if (rows == null || rows.length() == 0) label(target, "Chưa có bản ghi", 15);
        if (rows == null) return;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String line = date(row.optLong("at")) + " · " + row.optString("kind", row.optString("state"));
            if (row.has("denomination")) line += " · " + row.optString("denomination") + " đơn vị bo";
            if (row.has("wire")) line += "\n" + row.optString("wire");
            if (row.has("reference")) line += "\n" + row.optString("reference");
            if (row.has("observationId")) line += "\nMã quan sát: " + row.optString("observationId");
            if (!row.isNull("amount")) line += " · " + vnd(row.optLong("amount"));
            if (row.has("counted")) line += " Kiểm đếm " + vnd(row.optLong("counted"))
                    + " · Chênh lệch " + vnd(row.optLong("difference"));
            label(target, line, 15).setTextIsSelectable(true);
            if (actionable) {
                final JSONObject observation = row;
                button(target, "Đối soát quan sát", new Runnable() {
                    @Override public void run() { attest(observation); }
                });
            }
        }
    }

    private void attest(final JSONObject observation) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        final Spinner states = new Spinner(this);
        final String[] options = "BILL_CREDIT_REPORT".equals(observation.optString("kind"))
                ? new String[]{"ESCROW", "STACKED", "REJECTED", "FAULT", "REPLAY", "RECONCILED"}
                : "SUCCESS".equals(observation.optString("boardResult"))
                ? new String[]{"DELIVERED", "FAULT", "REPLAY", "RECONCILED"} : new String[]{"FAULT", "REPLAY", "RECONCILED"};
        states.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, options));
        form.addView(states);
        final EditText reference = field(form, "Mã biên bản và quan sát vật lý", InputType.TYPE_CLASS_TEXT);
        final EditText amount = field(form, "Số tiền VND đã xác minh", InputType.TYPE_CLASS_NUMBER);
        final EditText notes = field(form, "Mã quan sát đã stack, cách nhau bằng dấu phẩy", InputType.TYPE_CLASS_TEXT);
        label(form, observation.optString("id"), 13);
        new AlertDialog.Builder(this).setTitle("Ghi nhận bằng chứng đối soát").setView(form)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Ghi sổ", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        long total = 0;
                        try { total = Long.parseLong(amount.getText().toString().trim()); }
                        catch (NumberFormatException ignored) { /* Server validates states that need an amount. */ }
                        JSONArray items = new JSONArray();
                        for (String id : notes.getText().toString().split(",")) {
                            if (!id.trim().isEmpty()) items.put(id.trim());
                        }
                        JSONObject request = action("attest", null, "observationId", observation.optString("id"),
                                "state", states.getSelectedItem().toString(), "reference", reference.getText().toString(),
                                "amount", total, "notes", items);
                        submit(request);
                    }
                }).show();
    }

    private static String physical(String value) {
        if ("ESCROW".equals(value)) return "Đang giữ đã xác nhận";
        if ("STACKED".equals(value)) return "Đã vào hộp";
        if ("REJECTED".equals(value)) return "Đã bị từ chối";
        if ("FAULT".equals(value)) return "Đã ghi nhận lỗi";
        if ("REPLAY".equals(value)) return "Quan sát lặp đã đối soát";
        if ("RECONCILED".equals(value)) return "Đã ghi biên bản đối soát";
        return "Chưa xác minh trạng thái vật lý";
    }

    private static String date(long value) {
        return DateFormat.getDateTimeInstance().format(new Date(value));
    }
}
