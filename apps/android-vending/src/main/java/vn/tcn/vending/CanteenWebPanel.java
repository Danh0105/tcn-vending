package vn.tcn.vending;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Displays the existing canteen site without a native payment or hardware bridge. */
final class CanteenWebPanel {
    private static final String HOME = "https://fe.kidocanteen.kidoedu.vn/";
    private final WebView web;
    private final TextView status;
    private boolean failed;

    @SuppressLint("SetJavaScriptEnabled")
    CanteenWebPanel(Activity activity, LinearLayout container) {
        LinearLayout toolbar = new LinearLayout(activity);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        status = new TextView(activity);
        status.setTextSize(16);
        status.setTextColor(0xFF17243B);
        toolbar.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        Button reload = new Button(activity);
        reload.setText("Tải lại");
        reload.setAllCaps(false);
        toolbar.addView(reload, new LinearLayout.LayoutParams(-2, -2));
        container.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        web = new WebView(activity);
        container.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setGeolocationEnabled(false);
        settings.setSavePassword(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if ("https".equalsIgnoreCase(Uri.parse(url).getScheme())) return false;
                showError("Liên kết này không mở được trong tab Căn tin.");
                return true;
            }
            @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
                if (!failed) status.setText("Đang tải web căn tin…");
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (failed) return;
                // This existing site is module-only. The API 17 WebKit engine cannot execute it.
                if (Build.VERSION.SDK_INT < 21) {
                    showError("Thiết bị Android này chưa hỗ trợ web căn tin. Cần nâng cấp trình duyệt/Android để sử dụng.");
                } else {
                    status.setText("Căn tin · Nhận món tại quầy");
                }
            }
            @Override public void onReceivedError(WebView view, int code, String description, String url) {
                android.util.Log.w("TcnCanteenWeb", "Page load failed, code=" + code);
                showError("Không tải được web căn tin. Kiểm tra mạng rồi bấm Tải lại.");
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
                android.util.Log.w("TcnCanteenWeb", "HTTPS certificate rejected, code=" + error.getPrimaryError());
                showError("Không thiết lập được kết nối HTTPS tin cậy. Kiểm tra ngày giờ và trình duyệt trên máy.");
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage message) {
                if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    showError("Web căn tin gặp lỗi trên trình duyệt của máy. Thử tải lại; nếu vẫn lỗi cần nâng cấp trình duyệt.");
                }
                return true;
            }
        });
        reload.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                failed = false;
                web.setVisibility(View.VISIBLE);
                web.loadUrl(HOME);
            }
        });
        web.loadUrl(HOME);
    }

    private void showError(String message) {
        failed = true;
        status.setText(message);
        web.setVisibility(View.GONE);
    }

    boolean goBack() {
        if (!web.canGoBack()) return false;
        web.goBack();
        return true;
    }

    void pause() { web.onPause(); }
    void resume() { web.onResume(); }
    void destroy() {
        web.stopLoading();
        ((LinearLayout) web.getParent()).removeView(web);
        web.destroy();
    }
}
