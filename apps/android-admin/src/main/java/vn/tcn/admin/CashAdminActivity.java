package vn.tcn.admin;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import vn.tcn.cash.CashScreen;

public final class CashAdminActivity extends CashScreen {
    @Override protected String title() { return "Hộp tiền và chốt ca"; }

    @Override protected void renderState(LinearLayout target, JSONObject state) {
        JSONObject shift = state.optJSONObject("shift");
        if (shift == null) return;
        label(target, "Tiền vào hộp trong ca " + vnd(shift.optLong("stacked")), 21);
        label(target, "Doanh thu đã hoàn tất " + vnd(shift.optLong("sold")), 18);
        JSONObject current = state.optJSONObject("current");
        if (current == null) {
            closeShift(target);
        } else {
            label(target, "Đang có giao dịch khay " + current.optInt("slot") + " · " + current.optString("state"), 16);
            JSONObject held = current.optJSONObject("escrow");
            label(target, "Đang giữ " + vnd(held == null ? 0 : held.optLong("amount"))
                    + " · Đã vào hộp " + vnd(current.optLong("stacked")), 16);
            String status = current.optString("state");
            if ("VENDING".equals(status) || "REVIEW".equals(status)
                    || ("ACCEPTING".equals(status) && held == null && current.optLong("stacked") > 0)) {
                reconcile(target, current.optString("id"));
            }
        }
        history(target, state.optJSONArray("history"), false);
        history(target, state.optJSONArray("shifts"), true);
    }

    private void closeShift(LinearLayout target) {
        final EditText counted = field(target, "Tiền kiểm đếm (₫)", InputType.TYPE_CLASS_NUMBER);
        button(target, "Chốt ca", new Runnable() {
            @Override public void run() {
                final long amount;
                try {
                    amount = Long.parseLong(counted.getText().toString().trim());
                } catch (NumberFormatException invalid) {
                    counted.setError("Nhập số tiền kiểm đếm.");
                    return;
                }
                new AlertDialog.Builder(CashAdminActivity.this).setTitle("Chốt ca mô phỏng?")
                        .setMessage("Số tiền kiểm đếm " + vnd(amount))
                        .setNegativeButton("Hủy", null)
                        .setPositiveButton("Chốt ca", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                submit(action("close", null, "counted", amount));
                            }
                        }).show();
            }
        });
    }

    private void reconcile(LinearLayout target, final String id) {
        final EditText note = field(target, "Ghi chú đối soát", InputType.TYPE_CLASS_TEXT);
        button(target, "Lưu đối soát", new Runnable() {
            @Override public void run() { submit(action("reconcile", id, "note", note.getText().toString())); }
        });
    }

    private void history(LinearLayout target, JSONArray entries, boolean shifts) {
        label(target, shifts ? "Lịch sử chốt ca" : "Lịch sử nhận tiền", 20);
        if (entries == null || entries.length() == 0) {
            label(target, "Chưa có bản ghi", 15);
            return;
        }
        for (int i = 0; i < entries.length(); i++) {
            JSONObject row = entries.optJSONObject(i);
            if (row == null) continue;
            if (shifts) {
                label(target, row.optString("closedAt") + " · Sổ " + vnd(row.optLong("stacked")) + " · Kiểm đếm "
                        + vnd(row.optLong("counted")) + " · Chênh lệch " + vnd(row.optLong("difference")), 15);
            } else {
                label(target, row.optString("finishedAt") + " · Khay " + row.optInt("slot") + " · "
                        + vnd(row.optLong("stacked")) + " · " + row.optString("state")
                        + (row.has("reconciliation") ? " · " + row.optString("reconciliation") : ""), 15);
            }
        }
    }
}
