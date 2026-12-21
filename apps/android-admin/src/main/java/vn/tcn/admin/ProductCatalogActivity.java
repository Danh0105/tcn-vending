package vn.tcn.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import vn.tcn.cash.local.Product;
import vn.tcn.cash.local.ProductStore;

/** Local product catalog: name, price, stock and image per slot. SQLite only, no VPS. */
public final class ProductCatalogActivity extends AdminBaseActivity {
    private static final int PICK_IMAGE = 41;

    private LinearLayout page;
    private ProductStore store;
    private File pendingImageTarget;
    private ImageView pendingImagePreview;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new ProductStore(this);
        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int inset = dp(16);
        page.setPadding(inset, inset, inset, inset);
        scroll.addView(page);
        setContentView(scroll);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        page.removeAllViews();
        Button back = new Button(this);
        back.setText("Quay lại");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { finish(); }
        });
        page.addView(back);
        TextView title = new TextView(this);
        title.setText("Sản phẩm, giá & tồn kho");
        title.setTextSize(22);
        page.addView(title);
        Button add = new Button(this);
        add.setText("Thêm sản phẩm theo khay");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showEditor(null); }
        });
        page.addView(add);
        Button bulk = new Button(this);
        bulk.setText("Nhập nhanh nhiều sản phẩm");
        bulk.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showBulkEditor(); }
        });
        page.addView(bulk);

        List<Product> products = store.all();
        if (products.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Chưa có sản phẩm nào. Nhấn \"Thêm sản phẩm theo khay\" để bắt đầu.");
            page.addView(empty);
        }
        for (final Product product : products) {
            page.addView(row(product));
        }
    }

    private View row(final Product product) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, dp(10));

        ImageView thumb = new ImageView(this);
        LinearLayout.LayoutParams thumbParams = new LinearLayout.LayoutParams(dp(56), dp(56));
        thumbParams.rightMargin = dp(10);
        if (product.imagePath != null) {
            Bitmap bitmap = BitmapFactory.decodeFile(product.imagePath);
            if (bitmap != null) thumb.setImageBitmap(bitmap);
        }
        row.addView(thumb, thumbParams);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(0, -2, 1);
        TextView name = new TextView(this);
        name.setText("Khay " + product.slot + " · " + product.name);
        name.setTextSize(16);
        info.addView(name);
        TextView detail = new TextView(this);
        detail.setText(vnd(product.price) + " · Tồn " + product.stock
                + " · " + (product.enabled ? "Đang bán" : "Đã khóa"));
        detail.setTextSize(13);
        info.addView(detail, infoParams);
        row.addView(info, infoParams);

        Button edit = new Button(this);
        edit.setText("Sửa");
        edit.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showEditor(product); }
        });
        row.addView(edit);

        Button delete = new Button(this);
        delete.setText("Xóa");
        delete.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                new AlertDialog.Builder(ProductCatalogActivity.this)
                        .setTitle("Xóa khay " + product.slot + "?")
                        .setNegativeButton("Hủy", null)
                        .setPositiveButton("Xóa", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                store.delete(product.slot);
                                render();
                            }
                        }).show();
            }
        });
        row.addView(delete);
        return row;
    }

    private void showEditor(final Product existing) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int inset = dp(8);
        form.setPadding(inset, inset, inset, inset);

        final EditText slot = field(form, "Số khay", InputType.TYPE_CLASS_NUMBER);
        final EditText name = field(form, "Tên sản phẩm", InputType.TYPE_CLASS_TEXT);
        final EditText price = field(form, "Giá bán (VND)", InputType.TYPE_CLASS_NUMBER);
        final EditText stock = field(form, "Tồn kho", InputType.TYPE_CLASS_NUMBER);
        final CheckBox enabled = new CheckBox(this);
        enabled.setText("Đang bán");
        enabled.setChecked(true);
        form.addView(enabled);

        pendingImagePreview = new ImageView(this);
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(dp(96), dp(96));
        imageParams.topMargin = dp(8);
        form.addView(pendingImagePreview, imageParams);
        Button pickImage = new Button(this);
        pickImage.setText("Chọn hình ảnh");
        form.addView(pickImage);

        if (existing != null) {
            slot.setText(String.valueOf(existing.slot));
            slot.setEnabled(false);
            name.setText(existing.name);
            price.setText(String.valueOf(existing.price));
            stock.setText(String.valueOf(existing.stock));
            enabled.setChecked(existing.enabled);
            if (existing.imagePath != null) {
                Bitmap bitmap = BitmapFactory.decodeFile(existing.imagePath);
                if (bitmap != null) pendingImagePreview.setImageBitmap(bitmap);
            }
            pendingImageTarget = new File(existing.imagePath != null ? existing.imagePath
                    : imageFileFor(existing.slot));
        }
        pickImage.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                int slotNumber = parseSlot(slot);
                if (slotNumber <= 0) {
                    Toast.makeText(ProductCatalogActivity.this, "Nhập số khay hợp lệ trước", Toast.LENGTH_SHORT).show();
                    return;
                }
                pendingImageTarget = new File(imageFileFor(slotNumber));
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.setType("image/*");
                startActivityForResult(pick, PICK_IMAGE);
            }
        });

        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Thêm sản phẩm" : "Sửa khay " + existing.slot)
                .setView(form)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        int slotNumber = parseSlot(slot);
                        String productName = name.getText().toString().trim();
                        long priceValue = parseLong(price);
                        int stockValue = (int) parseLong(stock);
                        if (slotNumber <= 0 || productName.isEmpty() || priceValue < 0 || stockValue < 0) {
                            Toast.makeText(ProductCatalogActivity.this, "Thông tin sản phẩm chưa hợp lệ", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        String imagePath = pendingImageTarget != null && pendingImageTarget.exists()
                                ? pendingImageTarget.getAbsolutePath()
                                : existing != null ? existing.imagePath : null;
                        store.save(new Product(slotNumber, productName, priceValue, stockValue,
                                enabled.isChecked(), imagePath));
                        pendingImageTarget = null;
                        render();
                    }
                }).show();
    }

    /** Fast bulk entry: one product per line, "khay;tên;giá;tồn kho". No image; add it later via "Sửa". */
    private void showBulkEditor() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int inset = dp(8);
        form.setPadding(inset, inset, inset, inset);
        TextView help = new TextView(this);
        help.setText("Mỗi dòng một sản phẩm, theo định dạng:\nkhay;tên;giá;tồn kho\nVí dụ: 1;Coca 330ml;15000;20");
        help.setTextSize(13);
        form.addView(help);
        final EditText lines = new EditText(this);
        lines.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        lines.setMinLines(6);
        lines.setGravity(android.view.Gravity.TOP);
        form.addView(lines);

        new AlertDialog.Builder(this)
                .setTitle("Nhập nhanh nhiều sản phẩm")
                .setView(form)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Lưu tất cả", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        String[] rows = lines.getText().toString().split("\n");
                        int saved = 0;
                        int failed = 0;
                        for (String row : rows) {
                            if (row.trim().isEmpty()) continue;
                            String[] cols = row.split(";");
                            if (cols.length < 4) { failed++; continue; }
                            try {
                                int slotNumber = Integer.parseInt(cols[0].trim());
                                String productName = cols[1].trim();
                                long priceValue = Long.parseLong(cols[2].trim());
                                int stockValue = Integer.parseInt(cols[3].trim());
                                if (slotNumber <= 0 || productName.isEmpty() || priceValue < 0 || stockValue < 0) {
                                    failed++;
                                    continue;
                                }
                                store.save(new Product(slotNumber, productName, priceValue, stockValue, true, null));
                                saved++;
                            } catch (NumberFormatException error) {
                                failed++;
                            }
                        }
                        Toast.makeText(ProductCatalogActivity.this,
                                "Đã lưu " + saved + " sản phẩm" + (failed > 0 ? ", lỗi " + failed + " dòng" : ""),
                                Toast.LENGTH_LONG).show();
                        render();
                    }
                }).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK || data == null || pendingImageTarget == null) return;
        Uri source = data.getData();
        if (source == null) return;
        if (!copyImage(source, pendingImageTarget)) {
            Toast.makeText(this, "Không đọc được hình ảnh đã chọn", Toast.LENGTH_SHORT).show();
            return;
        }
        if (pendingImagePreview != null) {
            Bitmap bitmap = BitmapFactory.decodeFile(pendingImageTarget.getAbsolutePath());
            if (bitmap != null) pendingImagePreview.setImageBitmap(bitmap);
        }
    }

    private boolean copyImage(Uri source, File target) {
        ContentResolver resolver = getContentResolver();
        InputStream input = null;
        OutputStream output = null;
        try {
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            input = resolver.openInputStream(source);
            if (input == null) return false;
            output = new FileOutputStream(target);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            return true;
        } catch (IOException failure) {
            return false;
        } finally {
            closeQuietly(input);
            closeQuietly(output);
        }
    }

    private static void closeQuietly(Object closeable) {
        try {
            if (closeable instanceof InputStream) ((InputStream) closeable).close();
            else if (closeable instanceof OutputStream) ((OutputStream) closeable).close();
        } catch (IOException ignored) {
            // Best-effort cleanup only.
        }
    }

    private String imageFileFor(int slot) {
        return new File(getFilesDir(), "products/slot_" + slot + ".jpg").getAbsolutePath();
    }

    private static int parseSlot(EditText field) {
        try {
            return Integer.parseInt(field.getText().toString().trim());
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static long parseLong(EditText field) {
        try {
            return Long.parseLong(field.getText().toString().trim());
        } catch (NumberFormatException error) {
            return -1;
        }
    }

    private EditText field(LinearLayout form, String hint, int type) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setInputType(type);
        form.addView(input);
        return input;
    }

    private String vnd(long value) {
        return String.format(new java.util.Locale("vi", "VN"), "%,d ₫", value);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
