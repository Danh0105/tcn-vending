package vn.tcn.vending;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import tcn.protocol.VendSession;

/** Runs the local vend flow for the selected physical shelf position. */
public final class MotorTestActivity extends Activity {
    private static final int VERIFIED_SLOT = 17;
    private static final int SETUP_REQUEST = 1;
    private static final int NAVY = 0xFF142735;
    private static final int INK = 0xFF162936;
    private static final int MUTED = 0xFF526977;
    private static final int MINT = 0xFF9EE7D6;
    private static final int TEAL = 0xFF087E72;
    private static final int SURFACE = 0xFFF2F5F7;
    private static final int BORDER = 0xFFD8E3E8;

    private VendController controller;
    private SlotInventory inventory;
    private ShelfLayout layout;
    private ShelfGrid grid;
    private Button configure;
    private Button start;
    private TextView slotTitle;
    private TextView status;
    private ProgressBar progress;
    private int selectedSlot;
    private boolean busy;
    private boolean destroyed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        layout = SlotSetupActivity.load(this);
        selectedSlot = layout == null ? VERIFIED_SLOT : 0;
        if (state != null && layout != null && layout.contains(state.getInt("selectedSlot"))) {
            selectedSlot = state.getInt("selectedSlot");
        }
        render();
        try {
            inventory = SlotInventory.read();
            controller = new VendController(inventory.firmware);
        } catch (IOException error) {
            inventory = null;
        }
        refreshSelection();
        if (state != null && state.getInt("selectedSlot") == selectedSlot && isReady()) {
            status.setText(state.getCharSequence("status"));
        }
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putCharSequence("status", busy
                ? "Lượt trước bị gián đoạn. Kiểm tra khay nhận trước khi thử lại."
                : status.getText());
        outState.putInt("selectedSlot", selectedSlot);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SETUP_REQUEST && result == RESULT_OK) {
            layout = SlotSetupActivity.load(this);
            selectedSlot = layout == null ? VERIFIED_SLOT : 0;
            refreshSelection();
        }
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (controller != null) controller.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (!busy) super.onBackPressed();
    }

    private void render() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(SURFACE);
        setContentView(page);

        View stripe = new View(this);
        stripe.setBackgroundColor(0xFF5BD2BB);
        page.addView(stripe, new LinearLayout.LayoutParams(-1, dp(4)));
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(NAVY);
        header.setPadding(dp(20), dp(14), dp(20), dp(20));
        page.addView(header);
        Button back = new Button(this);
        back.setText("‹ Quay lại");
        back.setContentDescription("Quay lại");
        back.setTextColor(MINT);
        back.setBackground(card(0xFF1C3443, 0xFF395361));
        back.setPadding(dp(12), 0, dp(12), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { onBackPressed(); }
        });
        header.addView(back, new LinearLayout.LayoutParams(-2, dp(42)));
        header.addView(text("Thử motor", 30, Color.WHITE, true), spacing(12));
        header.addView(text("Phần cứng thật", 15, MINT, true), spacing(4));

        ScrollView scroll = new ScrollView(this);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(20), dp(20), dp(20));
        scroll.addView(content);
        configure = new Button(this);
        configure.setAllCaps(false);
        configure.setText("Cài sơ đồ khay");
        configure.setTextColor(TEAL);
        configure.setBackground(card(Color.WHITE, BORDER));
        configure.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (!busy) startActivityForResult(new Intent(MotorTestActivity.this, SlotSetupActivity.class), SETUP_REQUEST);
            }
        });
        content.addView(configure, new LinearLayout.LayoutParams(-1, dp(50)));

        LinearLayout slot = new LinearLayout(this);
        slot.setOrientation(LinearLayout.VERTICAL);
        slot.setPadding(dp(16), dp(15), dp(16), dp(15));
        slot.setBackground(card(Color.WHITE, BORDER));
        content.addView(slot, spacing(14));
        slotTitle = text("", 24, INK, true);
        slot.addView(slotTitle);
        status = text("", 17, MUTED, false);
        slot.addView(status, spacing(8));
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        progressParams.gravity = Gravity.CENTER_HORIZONTAL;
        progressParams.topMargin = dp(20);
        slot.addView(progress, progressParams);

        start = new Button(this);
        start.setText("Thử motor khay 17");
        start.setTextSize(19);
        start.setTextColor(Color.WHITE);
        start.setTypeface(Typeface.DEFAULT_BOLD);
        start.setEnabled(false);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {-android.R.attr.state_enabled}, card(MUTED, MUTED));
        states.addState(new int[] {android.R.attr.state_pressed}, card(0xFF00665D, 0xFF00665D));
        states.addState(new int[0], card(TEAL, TEAL));
        start.setBackground(states);
        start.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { confirmVend(); }
        });
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(-1, dp(56));
        action.topMargin = dp(18);
        slot.addView(start, action);
        grid = new ShelfGrid(this, new ShelfGrid.Listener() {
            @Override public void onCell(int row, int column, int slotCode) {
                if (busy || slotCode == 0) return;
                selectedSlot = slotCode;
                refreshSelection();
            }
        });
        content.addView(grid, spacing(8));
    }

    private boolean isReady() {
        return selectedSlot > 0 && inventory != null && Integer.valueOf(0).equals(inventory.slots.get(selectedSlot));
    }

    private void refreshSelection() {
        grid.setVisibility(layout == null ? View.GONE : View.VISIBLE);
        if (layout != null) grid.show(layout, selectedSlot, false);
        start.setEnabled(!busy && isReady());
        slotTitle.setText(selectedSlot == 0 ? "Chọn ô trên sơ đồ" : "Khay " + selectedSlot);
        start.setText(selectedSlot == 0 ? "Chọn ô để thử motor" : "Thử motor khay " + selectedSlot);
        if (selectedSlot == 0) {
            status.setText("Các ô được xếp từ trên xuống dưới, từ trái sang phải.");
        } else if (inventory == null) {
            status.setText("Không đọc được dữ liệu khay từ máy.");
        } else if (isReady()) {
            status.setText("Sẵn sàng thử khay " + selectedSlot + ".");
        } else {
            status.setText("Dữ liệu của máy chưa xác nhận khay " + selectedSlot + " sẵn sàng.");
        }
    }

    private void confirmVend() {
        if (busy || controller == null || !isReady()) return;
        final int slot = selectedSlot;
        new AlertDialog.Builder(this)
                .setTitle("Quay motor thật ở khay " + slot + "?")
                .setMessage("Lệnh xuất hàng thật có thể làm sản phẩm rơi xuống khay nhận.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Quay 1 lần", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { runVend(slot); }
                })
                .show();
    }

    private void runVend(int slot) {
        if (busy || controller == null || slot != selectedSlot || !isReady()) return;
        busy = true;
        start.setEnabled(false);
        configure.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        status.setText("Đang chờ phản hồi từ bo mạch…");
        controller.vendOnce(slot, new VendController.Callback() {
            @Override public void onResult(VendSession.State state) {
                switch (state) {
                    case SUCCESS:
                        showResult("Bo mạch báo xuất hàng thành công. Hãy quan sát motor và khay nhận.");
                        break;
                    case FAILED:
                        showResult("Bo mạch báo xuất hàng thất bại.");
                        break;
                    case TIMEOUT:
                        showResult("Hết thời gian chờ phản hồi. Hãy kiểm tra khay nhận trước khi thử lại.");
                        break;
                    default:
                        showResult("Kết quả chưa xác định. Hãy kiểm tra khay nhận trước khi thử lại.");
                        break;
                }
            }

            @Override public void onError(String message) { showResult(message); }
        });
    }

    private void showResult(String result) {
        if (destroyed) return;
        busy = false;
        progress.setVisibility(View.GONE);
        status.setText(result);
        start.setEnabled(isReady());
        configure.setEnabled(true);
    }

    private LinearLayout.LayoutParams spacing(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private GradientDrawable card(int background, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(background);
        shape.setStroke(dp(1), stroke);
        shape.setCornerRadius(dp(12));
        return shape;
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }
}
