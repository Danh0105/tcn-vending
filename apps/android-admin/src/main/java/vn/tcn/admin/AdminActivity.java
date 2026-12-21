package vn.tcn.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Trang chủ Quản trị: lưới module A-H và ô tìm chức năng theo mã hoặc tên (G-10). */
public final class AdminActivity extends AdminBaseActivity {
    private static final int INK = 0xFF102838;
    private static final int MUTED = 0xFF405867;
    private static final int TEAL = 0xFF006C62;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int CARD_BORDER = 0xFFD7E4EA;

    private LinearLayout page;
    private TextView statusBadge;
    private float density;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        density = metrics.density;
        setContentView(R.layout.admin);
        page = (LinearLayout) findViewById(R.id.page);
        statusBadge = (TextView) findViewById(R.id.status_badge);
        EditText search = (EditText) findViewById(R.id.search_box);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                String query = s.toString().trim();
                if (query.length() == 0) renderModules();
                else renderSearch(query);
            }
        });
        renderModules();
    }

    private void renderModules() {
        int total = 0;
        int ready = 0;
        for (ModuleEntry module : FunctionCatalog.ALL) {
            total += module.functions.size();
            ready += countReady(module.functions);
        }
        statusBadge.setText(total + " chức năng trong " + FunctionCatalog.ALL.size()
                + " module · " + ready + " đã xây/xác minh trên bo");

        page.removeAllViews();
        TextView products = text("Sản phẩm, giá & tồn kho", 17, TEAL, true);
        products.setPadding(dp(14), dp(14), dp(14), dp(14));
        products.setBackground(shape(WHITE, CARD_BORDER));
        products.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(AdminActivity.this, ProductCatalogActivity.class));
            }
        });
        page.addView(products, tileParams());
        TextView cashConfig = text("Cấu hình thanh toán tiền mặt", 17, TEAL, true);
        cashConfig.setPadding(dp(14), dp(14), dp(14), dp(14));
        cashConfig.setBackground(shape(WHITE, CARD_BORDER));
        cashConfig.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(AdminActivity.this, CashPaymentConfigActivity.class));
            }
        });
        page.addView(cashConfig, tileParams());
        TextView history = text("Lịch sử giao dịch và doanh thu", 17, TEAL, true);
        history.setPadding(dp(14), dp(14), dp(14), dp(14));
        history.setBackground(shape(WHITE, CARD_BORDER));
        history.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(AdminActivity.this, TransactionHistoryActivity.class));
            }
        });
        page.addView(history, tileParams());
        TextView localCash = text("Quản lý tiền mặt tại máy", 17, TEAL, true);
        localCash.setPadding(dp(14), dp(14), dp(14), dp(14));
        localCash.setBackground(shape(WHITE, CARD_BORDER));
        localCash.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(AdminActivity.this, LocalCashAdminActivity.class));
            }
        });
        page.addView(localCash, tileParams());
        TextView cash = text("Hộp tiền và chốt ca · Mô phỏng", 17, TEAL, true);
        cash.setPadding(dp(14), dp(14), dp(14), dp(14));
        cash.setBackground(shape(WHITE, CARD_BORDER));
        cash.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(AdminActivity.this, CashAdminActivity.class));
            }
        });
        page.addView(cash, tileParams());
        TextView hardwareCash = text("Giám sát hộp tiền thật", 17, TEAL, true);
        hardwareCash.setPadding(dp(14), dp(14), dp(14), dp(14));
        hardwareCash.setBackground(shape(WHITE, CARD_BORDER));
        hardwareCash.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(AdminActivity.this, HardwareCashAdminActivity.class));
            }
        });
        page.addView(hardwareCash, tileParams());
        TextView mdb = text("Tìm bộ nhận tiền giấy", 17, TEAL, true);
        mdb.setPadding(dp(14), dp(14), dp(14), dp(14));
        mdb.setBackground(shape(WHITE, CARD_BORDER));
        mdb.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(AdminActivity.this, MdbDiscoveryActivity.class));
            }
        });
        page.addView(mdb, tileParams());
        TextView inventory = text("Trạng thái khay", 17, TEAL, true);
        inventory.setPadding(dp(14), dp(14), dp(14), dp(14));
        inventory.setBackground(shape(WHITE, CARD_BORDER));
        inventory.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                startActivity(new Intent(AdminActivity.this, InventoryActivity.class));
            }
        });
        page.addView(inventory, tileParams());
        final Intent setup = getPackageManager().getLaunchIntentForPackage("vn.tcn.vending.motortest");
        if (setup != null) {
            TextView shelf = text("Sơ đồ khay và điều khiển motor", 17, TEAL, true);
            shelf.setPadding(dp(14), dp(14), dp(14), dp(14));
            shelf.setBackground(shape(WHITE, CARD_BORDER));
            shelf.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { startActivity(setup); }
            });
            page.addView(shelf, tileParams());
        }
        for (final ModuleEntry module : FunctionCatalog.ALL) {
            page.addView(moduleTile(module), tileParams());
        }
    }

    private int countReady(List<FunctionEntry> items) {
        int ready = 0;
        for (FunctionEntry item : items) {
            if (item.status == FunctionStatus.HARDWARE_VERIFIED || item.status == FunctionStatus.IMPLEMENTED) ready++;
        }
        return ready;
    }

    private View moduleTile(final ModuleEntry module) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(14), dp(14), dp(14));
        row.setBackground(shape(WHITE, CARD_BORDER));

        TextView code = text(module.code, 18, WHITE, true);
        code.setGravity(Gravity.CENTER);
        code.setBackground(shape(TEAL, TEAL));
        LinearLayout.LayoutParams codeParams = new LinearLayout.LayoutParams(dp(40), dp(40));
        code.setLayoutParams(codeParams);
        row.addView(code);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelsParams.leftMargin = dp(14);
        labels.setLayoutParams(labelsParams);
        labels.addView(text(module.name, 16, INK, true));
        int ready = countReady(module.functions);
        labels.addView(text(ready + "/" + module.functions.size() + " đã xây hoặc xác minh trên bo",
                13, MUTED, false));
        row.addView(labels);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                Intent intent = new Intent(AdminActivity.this, ModuleActivity.class);
                intent.putExtra("module_code", module.code);
                startActivity(intent);
            }
        });
        return row;
    }

    private void renderSearch(String rawQuery) {
        String query = rawQuery.toLowerCase(Locale.US);
        page.removeAllViews();
        List<FunctionEntry> matches = new ArrayList<FunctionEntry>();
        List<String> moduleNames = new ArrayList<String>();
        for (ModuleEntry module : FunctionCatalog.ALL) {
            for (FunctionEntry item : module.functions) {
                if (item.code.toLowerCase(Locale.US).contains(query)
                        || item.name.toLowerCase(Locale.US).contains(query)) {
                    matches.add(item);
                    moduleNames.add(module.name);
                }
            }
        }
        if (matches.isEmpty()) {
            page.addView(text("Không tìm thấy chức năng khớp \"" + rawQuery + "\".", 14, MUTED, false));
            return;
        }
        page.addView(text(matches.size() + " kết quả cho \"" + rawQuery + "\"", 13, MUTED, false),
                bottomNoteParams(0));
        for (int i = 0; i < matches.size(); i++) {
            page.addView(functionRow(matches.get(i), moduleNames.get(i)), tileParams());
        }
    }

    private View functionRow(final FunctionEntry item, String moduleName) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setBackground(shape(WHITE, CARD_BORDER));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView code = text(item.code, 13, MUTED, true);
        top.addView(code);
        TextView pill = text(item.status.label, 11, WHITE, true);
        pill.setPadding(dp(8), dp(3), dp(8), dp(3));
        pill.setBackground(shape(item.status.color, item.status.color));
        LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(-2, -2);
        pillParams.leftMargin = dp(8);
        top.addView(pill, pillParams);
        row.addView(top);

        TextView name = text(item.name, 15, INK, true);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, -2);
        nameParams.topMargin = dp(4);
        row.addView(name, nameParams);

        TextView module = text(moduleName, 12, MUTED, false);
        LinearLayout.LayoutParams moduleParams = new LinearLayout.LayoutParams(-1, -2);
        moduleParams.topMargin = dp(2);
        row.addView(module, moduleParams);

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

    private LinearLayout.LayoutParams bottomNoteParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        params.bottomMargin = dp(4);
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
