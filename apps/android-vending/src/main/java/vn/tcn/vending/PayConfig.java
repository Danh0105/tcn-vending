package vn.tcn.vending;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

final class PayConfig {
    static final String BASE_URL = "https://160.250.132.143:8443";
    static final String DEVICE_ID = RemoteConfig.DEVICE_ID;
    private static Context context;
    private static SSLSocketFactory tls;

    private PayConfig() {}

    static synchronized void initialize(Context app) {
        context = app.getApplicationContext();
    }

    static synchronized HttpsURLConnection open(String path) throws Exception {
        return openAt(BASE_URL, path);
    }

    static synchronized HttpsURLConnection openManagement(String path) throws Exception {
        return openAt("https://160.250.132.143:8444", path);
    }

    private static HttpsURLConnection openAt(String origin, String path) throws Exception {
        if (context == null) throw new IOException("Payment device unavailable");
        InputStream input = context.openFileInput("payment-device-token");
        String token;
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(64);
            for (int i = input.read(); i != -1 && buffer.size() < 65; i = input.read()) buffer.write(i);
            token = buffer.toString("US-ASCII").trim();
        } finally {
            input.close();
        }
        if (!token.matches("[A-Za-z0-9_-]{43}")) throw new IOException("Payment device not provisioned");
        if (tls == null) {
            KeyStore keys = KeyStore.getInstance(KeyStore.getDefaultType());
            keys.load(null, null);
            InputStream cert = context.getResources().openRawResource(R.raw.tcn_pay_tls);
            try {
                keys.setCertificateEntry("tcn-pay", CertificateFactory.getInstance("X.509").generateCertificate(cert));
            } finally {
                cert.close();
            }
            TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(keys);
            SSLContext ssl = SSLContext.getInstance("TLSv1.2");
            ssl.init(null, trust.getTrustManagers(), null);
            tls = new Tls12SocketFactory(ssl.getSocketFactory());
        }
        HttpsURLConnection conn = (HttpsURLConnection) new URL(origin + path).openConnection();
        conn.setSSLSocketFactory(tls);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("X-Device-Id", DEVICE_ID);
        conn.setRequestProperty("Authorization", "Bearer " + token);
        return conn;
    }

    private static final class Tls12SocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;
        Tls12SocketFactory(SSLSocketFactory delegate) { this.delegate = delegate; }
        private Socket tls12(Socket socket) {
            ((SSLSocket) socket).setEnabledProtocols(new String[] {"TLSv1.2"});
            return socket;
        }
        @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
        @Override public Socket createSocket() throws IOException { return tls12(delegate.createSocket()); }
        @Override public Socket createSocket(Socket s, String h, int p, boolean close) throws IOException {
            return tls12(delegate.createSocket(s, h, p, close));
        }
        @Override public Socket createSocket(String h, int p) throws IOException {
            return tls12(delegate.createSocket(h, p));
        }
        @Override public Socket createSocket(String h, int p, InetAddress local, int localPort) throws IOException {
            return tls12(delegate.createSocket(h, p, local, localPort));
        }
        @Override public Socket createSocket(InetAddress h, int p) throws IOException {
            return tls12(delegate.createSocket(h, p));
        }
        @Override public Socket createSocket(InetAddress h, int p, InetAddress local, int localPort) throws IOException {
            return tls12(delegate.createSocket(h, p, local, localPort));
        }
    }
}
