package vn.tcn.vending;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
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

/** "Quảng cáo": sets the banner image shown on the Customer home screen. */
public final class BannerConfigActivity extends vn.tcn.admin.AdminBaseActivity {
    private static final int PICK_IMAGE = 71;

    private ImageView preview;
    private CheckBox enabledBox;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroller = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        page.setPadding(pad, pad, pad, pad);
        scroller.addView(page);
        setContentView(scroller);

        Button back = new Button(this);
        back.setText("Về màn hình bán hàng");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { AdminSession.lock(); finish(); }
        });
        page.addView(back);

        TextView title = new TextView(this);
        title.setText("Quảng cáo");
        title.setTextSize(22);
        page.addView(title);

        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(-1, dp(180));
        previewParams.topMargin = dp(12);
        page.addView(preview, previewParams);
        refreshPreview();

        Button pick = new Button(this);
        pick.setText("Chọn ảnh banner");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.setType("image/*");
                startActivityForResult(intent, PICK_IMAGE);
            }
        });
        page.addView(pick);

        Button remove = new Button(this);
        remove.setText("Xóa banner");
        remove.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                BannerConfig.bannerFile(BannerConfigActivity.this).delete();
                refreshPreview();
                Toast.makeText(BannerConfigActivity.this, "Đã xóa banner", Toast.LENGTH_SHORT).show();
            }
        });
        page.addView(remove);

        enabledBox = new CheckBox(this);
        enabledBox.setText("Hiển thị banner trên màn hình bán hàng");
        enabledBox.setChecked(BannerConfig.enabled(this));
        enabledBox.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                BannerConfig.setEnabled(BannerConfigActivity.this, checked);
            }
        });
        page.addView(enabledBox);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (copyImage(data.getData(), BannerConfig.bannerFile(this))) {
            refreshPreview();
        } else {
            Toast.makeText(this, "Không đọc được hình ảnh đã chọn", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshPreview() {
        File file = BannerConfig.bannerFile(this);
        if (file.exists()) {
            Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
            preview.setImageBitmap(bitmap);
        } else {
            preview.setImageBitmap(null);
        }
    }

    private boolean copyImage(Uri source, File target) {
        InputStream input = null;
        OutputStream output = null;
        try {
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            input = getContentResolver().openInputStream(source);
            if (input == null) return false;
            output = new FileOutputStream(target);
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return true;
        } catch (IOException trouble) {
            return false;
        } finally {
            if (input != null) try { input.close(); } catch (IOException ignored) { /* best-effort */ }
            if (output != null) try { output.close(); } catch (IOException ignored) { /* best-effort */ }
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
