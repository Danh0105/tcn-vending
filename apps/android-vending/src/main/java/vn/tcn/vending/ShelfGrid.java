package vn.tcn.vending;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Displays shelf positions in order from top to bottom and left to right. */
final class ShelfGrid extends HorizontalScrollView {
    interface Listener {
        void onCell(int row, int column, int slot);
    }

    private final LinearLayout tiers;
    private final Listener listener;

    ShelfGrid(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setFillViewport(true);
        tiers = new LinearLayout(context);
        tiers.setOrientation(LinearLayout.VERTICAL);
        addView(tiers, new LayoutParams(-2, -2));
    }

    void show(ShelfLayout layout, int selection, boolean editing) {
        tiers.removeAllViews();
        for (int row = 0; row < layout.rows; row++) {
            TextView label = new TextView(getContext());
            label.setText("Tầng " + (row + 1));
            label.setTextColor(0xFF526977);
            label.setTextSize(15);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
            labelParams.topMargin = dp(10);
            tiers.addView(label, labelParams);
            LinearLayout positions = new LinearLayout(getContext());
            tiers.addView(positions, new LinearLayout.LayoutParams(-1, -2));
            for (int column = 0; column < layout.columns; column++) {
                int slot = layout.slotAt(row, column);
                addCell(positions, row, column, slot, selection == slot && slot != 0, editing);
            }
        }
    }

    private void addCell(LinearLayout positions, final int row, final int column, final int slot,
                         boolean selected, boolean editing) {
        Button cell = new Button(getContext());
        String code = slot == 0 ? (editing ? "Chưa gán" : "Trống") : "Khay " + slot;
        cell.setAllCaps(false);
        cell.setText("Cột " + (column + 1) + "\n" + code);
        cell.setTextSize(15);
        cell.setTextColor(selected ? 0xFF087E72 : 0xFF162936);
        cell.setContentDescription("Tầng " + (row + 1) + ", cột " + (column + 1) + ", " + code);
        cell.setPadding(dp(4), 0, dp(4), 0);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, shape(0xFFD9F2EC, 0xFF087E72));
        states.addState(new int[0], shape(selected ? 0xFFD9F2EC : 0xFFFFFFFF, selected ? 0xFF087E72 : 0xFFD8E3E8));
        cell.setBackground(states);
        cell.setEnabled(editing || slot != 0);
        cell.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { listener.onCell(row, column, slot); }
        });
        LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(dp(104), dp(60), 1);
        cellParams.rightMargin = dp(6);
        cellParams.topMargin = dp(5);
        positions.addView(cell, cellParams);
    }

    private GradientDrawable shape(int fill, int border) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setStroke(dp(1), border);
        drawable.setCornerRadius(dp(8));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
