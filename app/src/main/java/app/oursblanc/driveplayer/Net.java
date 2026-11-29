package app.oursblanc.driveplayer;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * HTTPS for Android 2.3. Tries the platform defaults first; if the certificate chain
 * isn't trusted (the 2011 trust store lacks Google Trust Services roots), retries with a
 * trust manager that also accepts the roots bundled in res/raw/extra_roots.pem.
 */
public final class Net {
    private static final String TAG = "ObNet";
    private static SSLSocketFactory extendedFactory;
    private static volatile boolean preferExtended;

    private Net() {}

    private static Context app;

    public static void init(Context c) {
        app = c.getApplicationContext();
        System.setProperty("http.keepAlive", "false");
        try {
            extendedFactory = buildFactory(c);
        } catch (Exception e) {
            Log.w(TAG, "extended trust unavailable", e);
        }
    }

    public static boolean online() {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected();
    }

    public static boolean onWifi() {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected() && ni.getType() == android.net.ConnectivityManager.TYPE_WIFI;
    }

    /** Open a connection; on a trust failure, the caller retries via {@link #open(String, boolean)}. */
    public static HttpURLConnection open(String url, boolean extended) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (extended && c instanceof HttpsURLConnection && extendedFactory != null) {
            ((HttpsURLConnection) c).setSSLSocketFactory(extendedFactory);
        }
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        return c;
    }

    public interface Request {
        /** Configure and connect; return the connection. */
        HttpURLConnection run(boolean extended) throws IOException;
    }

    /** Run a request with the trust fallback. */
    public static HttpURLConnection execute(Request r) throws IOException {
        if (!preferExtended) {
            try {
                HttpURLConnection c = r.run(false);
                c.getResponseCode();
                return c;
            } catch (SSLHandshakeException e) {
                Log.i(TAG, "platform trust failed, using bundled roots: " + e.getMessage());
                preferExtended = true;
            } catch (IOException e) {
                if (!(e.getCause() instanceof CertificateException) && !String.valueOf(e.getMessage()).contains("Trust")) throw e;
                preferExtended = true;
            }
        }
        HttpURLConnection c = r.run(true);
        c.getResponseCode();
        return c;
    }

    public static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        try {
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            in.close();
        }
        return out.toString("UTF-8");
    }

    public static String body(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        return in == null ? "" : readAll(in);
    }

    public static void writeForm(HttpURLConnection c, String form) throws IOException {
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        byte[] b = form.getBytes("UTF-8");
        c.setFixedLengthStreamingMode(b.length);
        OutputStream o = c.getOutputStream();
        o.write(b);
        o.close();
    }

    // ------------------------------------------------------------------ trust

    private static SSLSocketFactory buildFactory(Context c) throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        InputStream in = c.getResources().openRawResource(R.raw.extra_roots);
        Collection<? extends java.security.cert.Certificate> certs;
        try { certs = cf.generateCertificates(in); } finally { in.close(); }
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        int i = 0;
        for (java.security.cert.Certificate cert : certs) ks.setCertificateEntry("extra" + (i++), cert);

        TrustManagerFactory extra = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        extra.init(ks);
        TrustManagerFactory system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        system.init((KeyStore) null);
        final X509TrustManager a = first(system.getTrustManagers());
        final X509TrustManager b = first(extra.getTrustManagers());

        X509TrustManager combined = new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                a.checkClientTrusted(chain, authType);
            }

            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                try {
                    a.checkServerTrusted(chain, authType);
                } catch (CertificateException e) {
                    b.checkServerTrusted(chain, authType);
                }
            }

            public X509Certificate[] getAcceptedIssuers() {
                X509Certificate[] x = a.getAcceptedIssuers(), y = b.getAcceptedIssuers();
                X509Certificate[] r = new X509Certificate[x.length + y.length];
                System.arraycopy(x, 0, r, 0, x.length);
                System.arraycopy(y, 0, r, x.length, y.length);
                return r;
            }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{combined}, null);
        return ctx.getSocketFactory();
    }

    private static X509TrustManager first(TrustManager[] tms) {
        for (TrustManager t : tms) if (t instanceof X509TrustManager) return (X509TrustManager) t;
        throw new IllegalStateException("no X509TrustManager");
    }
}
