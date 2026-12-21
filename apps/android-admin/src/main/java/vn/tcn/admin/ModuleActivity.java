package vn.tcn.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Danh sách chức năng của một module, với trạng thái và chi tiết khi chạm. */
public final class ModuleActivity extends AdminBaseActivity {
    private static final int INK = 0xFF102838;
    private static final int MUTED = 0xFF405867;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int CARD_BORDER = 0xFFD7E4EA;

    private LinearLayout page;
    private float density;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        density = metrics.density;
        setContentView(R.layout.module);
        page = (LinearLayout) findViewById(R.id.page);

        String code = getIntent().getStringExtra("module_code");
        ModuleEntry module = findModule(code);
        if (module == null) {
            finish();
            return;
        }

        TextView title = (TextView) findViewById(R.id.module_title);
        TextView badge = (TextView) findViewById(R.id.status_badge);
        title.setText(module.code + " — " + module.name);
        badge.setText(module.functions.size() + " chức năng");

        for (FunctionEntry item : module.functions) {
            page.addView(functionRow(item), tileParams());
        }
    }

    private ModuleEntry findModule(String code) {
        if (code == null) return null;
        for (ModuleEntry module : FunctionCatalog.ALL) {
            if (module.code.equals(code)) return module;
        }
        return null;
    }

    private View functionRow(final FunctionEntry item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setBackground(shape(WHITE, CARD_BORDER));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(item.code, 13, MUTED, true));
        TextView pill = text(item.status.label, 11, WHITE, true);
        pill.setPadding(dp(8), dp(3), dp(8), dp(3));
        pill.setBackground(shape(item.status.color, item.status.color));
        LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(-2, -2);
        pillParams.leftMargin = dp(8);
        top.addView(pill, pillParams);
        row.addView(top);

        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, -2);
        nameParams.topMargin = dp(4);
        row.addView(text(item.name, 15, INK, true), nameParams);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showDetail(item); }
        });
        return row;
    }

    private void showDetail(FunctionEntry item) {
        new AlertDialog.Builder(this)
                .setTitle(item.code + " — " + item.name)
                .setMessage("Trạng thái: " + item.status.label
                        + "\nRủi ro: " + item.risk
                        + "\n\n" + item.note)
                .setPositiveButton("Đóng", null)
                .show();
    }

    private LinearLayout.LayoutParams tileParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(10);
        return params;
    }

    private GradientDrawable shape(int color, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setStroke(dp(1), stroke);
        shape.setCornerRadius(dp(10));
        return shape;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
