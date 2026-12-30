package vn.tcn.vending.uartread;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.*;
import org.json.*;

final class CheckoutApi {
    static final String STUDENT="https://be.kidocanteen.kidoedu.vn/api";
    static final String QR="https://160.250.132.143:8443";
    static final class Failure extends IOException {
        private static final long serialVersionUID=1L;
        final int code;
        Failure(int code,String message) { super(message); this.code=code; }
    }
    private final Context context;
    private SSLSocketFactory studentTls,qrTls;
    CheckoutApi(Context context) { this.context=context.getApplicationContext(); }
    private synchronized SSLSocketFactory tls(boolean qr) throws Exception {
        if(qr ? qrTls==null : studentTls==null) {
            TrustManager[] managers=null;
            if(qr) {
                KeyStore store=KeyStore.getInstance(KeyStore.getDefaultType()); store.load(null,null);
                InputStream cert=context.getAssets().open("tcn_pay_tls.pem");
                try { store.setCertificateEntry("payment",CertificateFactory.getInstance("X.509").generateCertificate(cert)); }
                finally { cert.close(); }
                TrustManagerFactory factory=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()); factory.init(store); managers=factory.getTrustManagers();
            }
            SSLContext ssl=SSLContext.getInstance("TLSv1.2"); ssl.init(null,managers,null);
            SSLSocketFactory factory=new Tls12(ssl.getSocketFactory());
            if(qr) qrTls=factory; else studentTls=factory;
        }
        return qr ? qrTls : studentTls;
    }
    private HttpsURLConnection open(boolean qr,String path,String token) throws Exception {
        HttpsURLConnection c=(HttpsURLConnection)new URL((qr ? QR : STUDENT)+path).openConnection();
        c.setSSLSocketFactory(tls(qr)); c.setInstanceFollowRedirects(false); c.setConnectTimeout(10000); c.setReadTimeout(15000);
        c.setRequestProperty("Accept","application/json"); c.setRequestProperty("Connection","close"); c.setUseCaches(false);
        if(qr) {
            token=PaymentSettings.prefs(context).getString("qr_token","");
            if(token.isEmpty()) throw new Failure(0,"Thanh toán QR chưa được cấu hình. Vui lòng chọn tiền mặt.");
            c.setRequestProperty("X-Device-Id",PaymentSettings.device(context));
        }
        if(token!=null && !token.isEmpty()) c.setRequestProperty("Authorization","Bearer "+token);
        return c;
    }
    JSONObject request(boolean qr,String method,String path,JSONObject body,String token,String requestId) throws Exception {
        HttpsURLConnection c=open(qr,path,token);
        return exchange(c,qr,method,body,requestId);
    }
    JSONObject syncBoard(JSONObject body) throws Exception {
        return sync("board",body);
    }
    JSONObject card(JSONObject body) throws Exception { return sync("card",body); }
    private JSONObject sync(String route,JSONObject body) throws Exception {
        HttpsURLConnection c=(HttpsURLConnection)new URL("https://160.250.132.143:8444/api/sync/"+route).openConnection();
        c.setSSLSocketFactory(tls(true)); c.setInstanceFollowRedirects(false); c.setConnectTimeout(10000); c.setReadTimeout(15000);
        c.setUseCaches(false); c.setRequestProperty("Connection","close");
        c.setRequestProperty("X-Device-Id",PaymentSettings.device(context));
        c.setRequestProperty("Authorization","Bearer "+PaymentSettings.boardToken(context));
        return exchange(c,true,"POST",body,null);
    }
    static URL adUrl(String value) throws Exception {
        URL url=new URL(value);
        if(value.length()>2048 || !"https".equals(url.getProtocol()) || url.getUserInfo()!=null || url.getRef()!=null || !url.getPath().toLowerCase(java.util.Locale.US).endsWith(".mp4")) throw new IOException("Invalid video URL");
        return url;
    }
    void downloadAd(String address,File target) throws Exception {
        final long limit=80L*1024*1024;
        if(target.getParentFile().getUsableSpace()<limit+16L*1024*1024) throw new IOException("Insufficient media storage");
        HttpsURLConnection c=(HttpsURLConnection)adUrl(address).openConnection();
        c.setSSLSocketFactory(tls(false)); c.setInstanceFollowRedirects(false); c.setConnectTimeout(10000); c.setReadTimeout(15000);
        c.setRequestProperty("Accept","video/mp4,application/octet-stream");
        File part=new File(target.getPath()+".part");
        try {
            if(c.getResponseCode()!=200 || c.getContentLength()>limit) throw new IOException("Video unavailable or too large");
            long start=android.os.SystemClock.elapsedRealtime(),size=0;
            InputStream in=c.getInputStream();
            try {
                FileOutputStream out=new FileOutputStream(part);
                try {
                    byte[] buffer=new byte[16384]; int n;
                    while((n=in.read(buffer))!=-1) {
                        size+=n; if(size>limit || android.os.SystemClock.elapsedRealtime()-start>180000) throw new IOException("Video limit exceeded");
                        out.write(buffer,0,n);
                    }
                    out.getFD().sync();
                } finally { out.close(); }
            } finally { in.close(); }
            RandomAccessFile check=new RandomAccessFile(part,"r");
            try { if(size<12) throw new IOException("Empty video"); check.seek(4); if(check.readInt()!=0x66747970) throw new IOException("Expected MP4 video"); }
            finally { check.close(); }
            if(!part.renameTo(target)) throw new IOException("Cannot save video");
        } finally { c.disconnect(); if(part.exists()) part.delete(); }
    }
    private JSONObject exchange(HttpsURLConnection c,boolean qr,String method,JSONObject body,String requestId) throws Exception {
        try {
            c.setRequestMethod(method);
            if(requestId!=null) c.setRequestProperty("Idempotency-Key",requestId);
            if(body!=null) {
                c.setDoOutput(true); c.setRequestProperty("Content-Type","application/json; charset=UTF-8");
                byte[] data=body.toString().getBytes("UTF-8"); c.setFixedLengthStreamingMode(data.length);
                OutputStream out=c.getOutputStream(); try { out.write(data); } finally { out.close(); }
            }
            int status=c.getResponseCode();
            String raw=new String(read(status>=200 && status<300 ? c.getInputStream() : c.getErrorStream(),2*1024*1024),"UTF-8");
            JSONObject json;
            try { json=raw.trim().isEmpty() ? new JSONObject() : new JSONObject(raw); }
            catch(JSONException e) { throw new Failure(status,"Phản hồi máy chủ không hợp lệ."); }
            if(status<200 || status>=300 || json.has("success") && !json.optBoolean("success")) {
                Object message=json.opt("message"); if(message==null) message=json.opt("error");
                if(message instanceof JSONArray) message=((JSONArray)message).join("\n").replace("\"","");
                throw new Failure(status,message==null ? "Không kết nối được dịch vụ. Vui lòng thử lại sau." : message.toString());
            }
            if(!qr && json.has("data") && json.opt("data") instanceof JSONObject) return json.getJSONObject("data");
            return json;
        } finally { c.disconnect(); }
    }
    android.graphics.Bitmap qrImage(long order) throws Exception {
        HttpsURLConnection c=open(true,"/api/orders/"+order+"/qr.png?size=560",null);
        try {
            if(c.getResponseCode()!=200) throw new IOException("Không tải được mã QR.");
            byte[] bytes=read(c.getInputStream(),2*1024*1024);
            android.graphics.Bitmap result=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length);
            if(result==null) throw new IOException("Mã QR không hợp lệ."); return result;
        } finally { c.disconnect(); }
    }
    private static byte[] read(InputStream in,int limit) throws IOException {
        if(in==null) return new byte[0];
        ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] buf=new byte[4096]; int n;
        try { while((n=in.read(buf))!=-1) { if(out.size()+n>limit) throw new IOException("Phản hồi quá lớn."); out.write(buf,0,n); } }
        finally { in.close(); } return out.toByteArray();
    }
    private static final class Tls12 extends SSLSocketFactory {
        final SSLSocketFactory delegate;
        Tls12(SSLSocketFactory delegate) { this.delegate=delegate; }
        Socket enable(Socket s) { ((SSLSocket)s).setEnabledProtocols(new String[]{"TLSv1.2"}); return s; }
        public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
        public Socket createSocket() throws IOException { return enable(delegate.createSocket()); }
        public Socket createSocket(Socket s,String h,int p,boolean a) throws IOException { return enable(delegate.createSocket(s,h,p,a)); }
        public Socket createSocket(String h,int p) throws IOException { return enable(delegate.createSocket(h,p)); }
        public Socket createSocket(String h,int p,InetAddress a,int l) throws IOException { return enable(delegate.createSocket(h,p,a,l)); }
        public Socket createSocket(InetAddress h,int p) throws IOException { return enable(delegate.createSocket(h,p)); }
        public Socket createSocket(InetAddress h,int p,InetAddress a,int l) throws IOException { return enable(delegate.createSocket(h,p,a,l)); }
    }
}
