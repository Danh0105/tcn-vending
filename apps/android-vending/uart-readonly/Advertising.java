package vn.tcn.vending.uartread;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.io.File;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.json.JSONArray;
import org.json.JSONObject;

/** Video downloads never block the UART owner or the board telemetry worker. */
final class Advertising {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static boolean running;
    private static long retryAt;
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("advertising",0); }
    static JSONObject config(Context c) {
        try { return new JSONObject(prefs(c).getString("config","{\"revision\":0,\"enabled\":true,\"idleSeconds\":60,\"prompt\":\"Chạm để chọn sản phẩm\",\"videos\":[]}")); }
        catch(Exception e) { return new JSONObject(); }
    }
    static JSONObject receipt(Context c) throws Exception {
        SharedPreferences p=prefs(c);
        return new JSONObject().put("revision",config(c).optLong("revision",0))
            .put("status",p.getString("status","READY")).put("readyVideos",p.getInt("ready",0));
    }
    private static File directory(Context c) { return new File(c.getFilesDir(),"advertising"); }
    private static File file(Context c,String url) throws Exception {
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(url.getBytes("UTF-8"));
        StringBuilder key=new StringBuilder(); for(byte b:digest) key.append(String.format(java.util.Locale.US,"%02x",b&255));
        return new File(directory(c),key.toString()+".mp4");
    }
    static JSONObject displayConfig(Context c) throws Exception {
        JSONObject config=config(c); JSONArray local=new JSONArray(), videos=config.optJSONArray("videos");
        if(videos!=null) for(int i=0;i<videos.length();i++) {
            JSONObject item=videos.getJSONObject(i); File f=file(c,item.getString("url"));
            if(f.isFile()) local.put(new JSONObject().put("title",item.optString("title")).put("url",Uri.fromFile(f).toString()));
        }
        return config.put("videos",local);
    }
    static boolean allowedFile(Context c,String url) {
        try { return "file".equals(Uri.parse(url).getScheme()) && new File(Uri.parse(url).getPath()).getCanonicalPath().startsWith(directory(c).getCanonicalPath()+File.separator); }
        catch(Exception e) { return false; }
    }
    static synchronized void receive(Context context,JSONObject value) throws Exception {
        if(value==null) return;
        final Context c=context.getApplicationContext(); final JSONObject incoming=new JSONObject(value.toString());
        final long revision=incoming.getLong("revision"); final JSONArray videos=incoming.getJSONArray("videos");
        int idle=incoming.getInt("idleSeconds"); String prompt=incoming.getString("prompt");
        if(revision<0 || revision<config(c).optLong("revision") || idle<15 || idle>600 || prompt.trim().isEmpty() || prompt.length()>80 || videos.length()>4) return;
        for(int i=0;i<videos.length();i++) CheckoutApi.adUrl(videos.getJSONObject(i).getString("url"));
        boolean changed=revision!=config(c).optLong("revision");
        if(changed && !prefs(c).edit().putString("config",incoming.toString()).putString("status","DOWNLOADING").putInt("ready",0).commit()) return;
        if(!incoming.getBoolean("enabled") || videos.length()==0) {
            prefs(c).edit().putString("status","READY").putInt("ready",0).apply(); return;
        }
        if(running || !changed && android.os.SystemClock.elapsedRealtime()<retryAt) return;
        if(!changed && "READY".equals(prefs(c).getString("status",""))) {
            boolean complete=true; for(int i=0;i<videos.length();i++) if(!file(c,videos.getJSONObject(i).getString("url")).isFile()) complete=false;
            if(complete) return;
        }
        running=true; retryAt=android.os.SystemClock.elapsedRealtime()+60000;
        worker.execute(new Runnable() { public void run() {
            int ready=0; boolean ok=true;
            try {
                File dir=directory(c); if(!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("Media directory unavailable");
                HashSet<String> keep=new HashSet<String>();
                for(int i=0;i<videos.length();i++) keep.add(file(c,videos.getJSONObject(i).getString("url")).getName());
                // Only application-owned media files are removed. Active file descriptors remain valid.
                File[] old=dir.listFiles(); if(old!=null) for(File f:old) if(!keep.contains(f.getName()) && f.isFile()) f.delete();
                CheckoutApi api=new CheckoutApi(c);
                for(int i=0;i<videos.length();i++) {
                    if(config(c).optLong("revision")!=revision || !config(c).optBoolean("enabled")) return;
                    String url=videos.getJSONObject(i).getString("url"); File target=file(c,url);
                    try { if(!target.isFile()) api.downloadAd(url,target); if(target.isFile()) ready++; }
                    catch(Exception e) { ok=false; android.util.Log.w("KidoAds","Video download deferred: "+e.getClass().getSimpleName()); }
                }
            } catch(Exception e) { ok=false; }
            finally {
                if(config(c).optLong("revision")==revision) prefs(c).edit().putInt("ready",ready).putString("status",ok && ready==videos.length()?"READY":"ERROR").apply();
                synchronized(Advertising.class) { running=false; }
            }
        } });
    }
}
