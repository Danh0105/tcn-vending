package vn.tcn.vending;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.Map;

public final class SlotSetupActivity extends Activity {
    private ShelfLayout original;
    private ShelfLayout draft;
    private EditText rows;
    private EditText columns;
    private ShelfGrid grid;

    static ShelfLayout load(Context context) {
        return ShelfLayout.decode(context.getSharedPreferences(ShelfLayout.PREFERENCES, MODE_PRIVATE)
                .getString(ShelfLayout.KEY, null));
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        original = load(this);
        draft = state == null ? null : ShelfLayout.decode(state.getString("draft"));
        if (draft == null) draft = original == null ? ShelfLayout.kioskDefault()
                : original.resize(original.rows, original.columns);
        render();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("draft", draft.encode());
        super.onSaveInstanceState(state);
    }

    private void render() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xFFF2F5F7);
        page.setFocusableInTouchMode(true);
        setContentView(page);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(0xFF142735);
        header.setPadding(dp(20), dp(12), dp(20), dp(18));
        page.addView(header, new LinearLayout.LayoutParams(-1, -2));
        Button back = button("‹ Quay lại", new View.OnClickListener() {
            @Override public void onClick(View view) { onBackPressed(); }
        });
        header.addView(back, new LinearLayout.LayoutParams(-2, -2));
        TextView title = text("Cài sơ đồ khay", 26, Color.WHITE);
        header.addView(title);

        ScrollView scroll = new ScrollView(this);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(14), dp(20), dp(18));
        scroll.addView(content);
        content.addView(text("Nhìn từ mặt trước. Tầng 1 ở trên cùng, cột 1 ở bên trái.", 17, 0xFF162936));

        LinearLayout dimensions = new LinearLayout(this);
        content.addView(dimensions, new LinearLayout.LayoutParams(-1, -2));
        rows = addDimension(dimensions, "Số tầng", draft.rows);
        columns = addDimension(dimensions, "Số cột", draft.columns);
        content.addView(button("Cập nhật lưới", new View.OnClickListener() {
            @Override public void onClick(View view) { applyDimensions(); }
        }));
        content.addView(text("Chạm vào ô để nhập mã khay từ bo mạch.", 17, 0xFF162936));
        grid = new ShelfGrid(this, new ShelfGrid.Listener() {
            @Override public void onCell(int row, int column, int slot) { editCell(row, column, slot); }
        });
        content.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        grid.show(draft, 0, true);
        showObservedCodes(content);

        Button save = button("Lưu sơ đồ", new View.OnClickListener() {
            @Override public void onClick(View view) { save(); }
        });
        save.setTextColor(Color.WHITE);
        save.setBackgroundColor(0xFF087E72);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(-1, dp(52));
        saveParams.setMargins(dp(20), dp(8), dp(20), dp(12));
        page.addView(save, saveParams);
    }

    private void showObservedCodes(LinearLayout content) {
        try {
            StringBuilder codes = new StringBuilder();
            for (Map.Entry<Integer, Integer> entry : SlotInventory.read().slots.entrySet()) {
                if (entry.getValue() == 0) {
                    if (codes.length() > 0) codes.append(", ");
                    codes.append(entry.getKey());
                }
            }
            if (codes.length() == 0) return;
            TextView hint = text("Mã khay đã đọc từ máy: " + codes, 15, 0xFF526977);
            hint.setPadding(0, dp(12), 0, 0);
            content.addView(hint);
        } catch (IOException unavailable) {
            content.addView(text("Chưa đọc được danh sách mã khay từ máy.", 15, 0xFF526977));
        }
    }

    private EditText addDimension(LinearLayout dimensions, String label, int value) {
        LinearLayout field = new LinearLayout(this);
        field.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.rightMargin = dp(12);
        params.topMargin = dp(12);
        dimensions.addView(field, params);
        field.addView(text(label, 15, 0xFF162936));
        EditText input = numberInput(label, value);
        field.addView(input, new LinearLayout.LayoutParams(-1, -2));
        return input;
    }

    private void applyDimensions() {
        final int newRows = readDimension(rows);
        final int newColumns = readDimension(columns);
        if (newRows == 0 || newColumns == 0) return;
        if (draft.wouldRemoveAssignments(newRows, newColumns)) {
            new AlertDialog.Builder(this).setTitle("Thu nhỏ sơ đồ?")
                    .setMessage("Các ô nằm ngoài kích thước mới sẽ bị bỏ khỏi bản đang chỉnh.")
                    .setNegativeButton("Hủy", null)
                    .setPositiveButton("Cập nhật", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            resize(newRows, newColumns);
                        }
                    }).show();
        } else {
            resize(newRows, newColumns);
        }
    }

    private void resize(int newRows, int newColumns) {
        draft = draft.resize(newRows, newColumns);
        grid.show(draft, 0, true);
        InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        keyboard.hideSoftInputFromWindow(rows.getWindowToken(), 0);
        rows.clearFocus();
        columns.clearFocus();
    }

    private void editCell(final int row, final int column, int slot) {
        final EditText code = numberInput("Mã khay", slot);
        code.setHint("Nhập mã khay");
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(18), 0, dp(18), 0);
        box.addView(code, new LinearLayout.LayoutParams(-1, -2));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Tầng " + (row + 1) + " · Cột " + (column + 1))
                .setView(box)
                .setNegativeButton("Hủy", null)
                .setNeutralButton("Bỏ gán", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        draft.assign(row, column, 0);
                        grid.show(draft, 0, true);
                    }
                })
                .setPositiveButton("Gán mã", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                int value = readNumber(code);
                if (value < 1 || value > ShelfLayout.MAX_SLOT_CODE) {
                    code.setError("Nhập mã từ 1 đến " + ShelfLayout.MAX_SLOT_CODE + ".");
                    return;
                }
                if (!draft.assign(row, column, value)) {
                    code.setError("Mã này đã được gán cho ô khác.");
                    return;
                }
                grid.show(draft, 0, true);
                dialog.dismiss();
            }
        });
    }

    private void save() {
        if (readDimension(rows) != draft.rows || readDimension(columns) != draft.columns) {
            new AlertDialog.Builder(this).setMessage("Bấm Cập nhật lưới để áp dụng số tầng và số cột trước khi lưu.")
                    .setPositiveButton("Đóng", null).show();
            return;
        }
        boolean saved = getSharedPreferences(ShelfLayout.PREFERENCES, MODE_PRIVATE).edit()
                .putString(ShelfLayout.KEY, draft.encode()).commit();
        if (!saved) {
            new AlertDialog.Builder(this).setMessage("Chưa lưu được sơ đồ. Vui lòng thử lại.")
                    .setPositiveButton("Đóng", null).show();
            return;
        }
        setResult(RESULT_OK);
        finish();
    }

    @Override public void onBackPressed() {
        if (original != null && original.encode().equals(draft.encode())) {
            super.onBackPressed();
            return;
        }
        if (original == null && ShelfLayout.kioskDefault().encode().equals(draft.encode())) {
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Thoát cài đặt?")
                .setMessage("Các thay đổi chưa lưu sẽ bị bỏ.")
                .setNegativeButton("Tiếp tục chỉnh", null)
                .setPositiveButton("Thoát", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { finish(); }
                }).show();
    }

    private int readDimension(EditText input) {
        int value = readNumber(input);
        if (value >= 1 && value <= ShelfLayout.MAX_DIMENSION) return value;
        input.setError("Nhập số từ 1 đến " + ShelfLayout.MAX_DIMENSION + ".");
        return 0;
    }

    private static int readNumber(EditText input) {
        try {
            return Integer.parseInt(input.getText().toString().trim());
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private EditText numberInput(String label, int value) {
        EditText input = new EditText(this);
        input.setContentDescription(label);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine();
        if (value != 0) input.setText(Integer.toString(value));
        return input;
    }

    private Button button(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setOnClickListener(listener);
        return button;
    }

    private TextView text(String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
