package vn.tcn.vending.uartread;

import android.annotation.SuppressLint;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import org.json.JSONObject;

/** Loads only packaged HTML; no remotely supplied page ever gets a native bridge. */
final class KioskDisplay extends WebView {
    private final Shop shop;
    private boolean ready,disposed;
    private String lastState="",lastConfig="";
    private boolean attracting;
    private long configCheckedAt;
    @SuppressLint({"SetJavaScriptEnabled","AddJavascriptInterface"})
    KioskDisplay(Shop owner) {
        super(owner); shop=owner;
        setBackgroundColor(0xffedf8f3);
        WebSettings s=getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(false);
        s.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
        s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
        s.setAllowFileAccess(true); s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false); s.setAllowUniversalAccessFromFileURLs(false);
        s.setMediaPlaybackRequiresUserGesture(false); s.setBuiltInZoomControls(false);
        setWebChromeClient(new android.webkit.WebChromeClient());
        setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view,String url) { return true; }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,String url) {
                if(url.equals("file:///android_asset/kiosk/index.html") || url.equals("file:///android_asset/kiosk/logo.png") || Advertising.allowedFile(shop,url)) return null;
                return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageFinished(WebView view,String url) { ready=true; lastState=""; lastConfig=""; }
        });
        addJavascriptInterface(new Bridge(),"Kido");
        loadUrl("file:///android_asset/kiosk/index.html");
    }
    private void script(String value) { if(ready && !disposed) loadUrl("javascript:"+value.replace("\u2028","\\u2028").replace("\u2029","\\u2029")); }
    void update(JSONObject state,boolean showAd) {
        if(!ready || disposed) return;
        try {
            String data=state.toString(); if(!data.equals(lastState)) { script("window.KidoUI.render("+data.replace("%","\\u0025").replace("#","\\u0023")+")"); lastState=data; }
            long now=android.os.SystemClock.elapsedRealtime();
            if(lastConfig.isEmpty() || now-configCheckedAt>=2000) {
                String config=Advertising.displayConfig(shop).toString(); if(!config.equals(lastConfig)) { script("window.KidoUI.advertising("+config+")"); lastConfig=config; }
                configCheckedAt=now;
            }
            if(attracting!=showAd) { attracting=showAd; script("window.KidoUI.attract("+showAd+")"); }
        } catch(Exception e) { android.util.Log.w("KidoDisplay","Display update deferred",e); }
    }
    void wake() { attracting=false; script("window.KidoUI.attract(false)"); }
    void dispose() { if(disposed) return; script("window.KidoUI.pause()"); disposed=true; removeJavascriptInterface("Kido"); stopLoading(); loadUrl("about:blank"); destroy(); }
    private final class Bridge {
        @JavascriptInterface public String slotImage(int slot) { return SlotCatalog.image(slot); }
        @JavascriptInterface public void touch() { shop.runOnUiThread(new Runnable(){ public void run(){shop.kioskTouch();} }); }
        @JavascriptInterface public void wake() { shop.runOnUiThread(new Runnable(){ public void run(){shop.kioskTouch(); KioskDisplay.this.wake();} }); }
        @JavascriptInterface public void pay(final int slot,final String expected,final String method) { shop.runOnUiThread(new Runnable(){ public void run(){if(!disposed)shop.kioskPay(slot,expected,method);} }); }
        @JavascriptInterface public void canteen() { shop.runOnUiThread(new Runnable(){ public void run(){if(!disposed)shop.kioskCanteen();} }); }
        @JavascriptInterface public void refund() { shop.runOnUiThread(new Runnable(){ public void run(){if(!disposed)shop.kioskRefund();} }); }
        @JavascriptInterface public void admin() { shop.runOnUiThread(new Runnable(){ public void run(){if(!disposed)AdminPanel.login(shop);} }); }
    }
}
