package app.oursblanc.driveplayer;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Locale;

/**
 * Local HTTP server on 127.0.0.1 that MediaPlayer streams from.
 * Android 2.3's MediaPlayer can't send an Authorization header, so this proxy adds it,
 * honours Range requests (seeking), and saves full downloads into {@link AudioCache}.
 */
public final class StreamProxy implements Runnable {
    private static final String TAG = "ObProxy";
    private static StreamProxy instance;

    private ServerSocket server;
    private Thread thread;

    public static synchronized StreamProxy get() {
        if (instance == null) {
            instance = new StreamProxy();
            instance.start();
        }
        return instance;
    }

    private void start() {
        try {
            server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        } catch (IOException e) {
            Log.e(TAG, "proxy failed to start", e);
            return;
        }
        thread = new Thread(this, "ob-proxy");
        thread.setDaemon(true);
        thread.start();
    }

    /** URL MediaPlayer should open for a Drive file. */
    public String url(String fileId, String name) {
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) ext = name.substring(dot).toLowerCase(Locale.US);
        return "http://127.0.0.1:" + server.getLocalPort() + "/f/" + fileId + ext;
    }

    @Override
    public void run() {
        while (true) {
            try {
                final Socket s = server.accept();
                new Thread(new Runnable() { public void run() { serve(s); } }, "ob-proxy-conn").start();
            } catch (IOException e) {
                Log.w(TAG, "accept: " + e.getMessage());
                return;
            }
        }
    }

    private void serve(Socket s) {
        try {
            s.setSoTimeout(60000);
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), "ISO-8859-1"), 4096);
            String line = r.readLine();
            if (line == null) return;
            String[] parts = line.split(" ");
            String path = parts.length > 1 ? parts[1] : "/";
            String range = null;
            boolean head = line.startsWith("HEAD");
            while ((line = r.readLine()) != null && line.length() > 0) {
                int c = line.indexOf(':');
                if (c > 0 && line.substring(0, c).trim().equalsIgnoreCase("Range")) range = line.substring(c + 1).trim();
            }
            if (!path.startsWith("/f/")) { simple(s.getOutputStream(), 404, "Not Found"); return; }
            String id = path.substring(3);
            int dot = id.indexOf('.');
            String ext = dot > 0 ? id.substring(dot) : "";
            if (dot > 0) id = id.substring(0, dot);

            File cached = AudioCache.complete(id);
            if (cached.isFile()) {
                AudioCache.touch(id);
                serveFile(s.getOutputStream(), cached, range, mimeFor(ext), head);
            } else {
                serveRemote(s.getOutputStream(), id, range, mimeFor(ext), head);
            }
        } catch (IOException e) {
            Log.d(TAG, "connection ended: " + e.getMessage());
        } finally {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    // ------------------------------------------------------------------ cached file

    private static void serveFile(OutputStream out, File f, String range, String mime, boolean head) throws IOException {
        long len = f.length();
        long start = 0, end = len - 1;
        boolean partial = false;
        if (range != null && range.startsWith("bytes=")) {
            String[] se = range.substring(6).split("-", -1);
            try {
                if (se[0].length() > 0) start = Long.parseLong(se[0]);
                if (se.length > 1 && se[1].length() > 0) end = Math.min(len - 1, Long.parseLong(se[1]));
                partial = true;
            } catch (NumberFormatException ignored) { }
        }
        if (start >= len) { simple(out, 416, "Range Not Satisfiable"); return; }
        StringBuilder h = new StringBuilder();
        h.append(partial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
        h.append("Content-Type: ").append(mime).append("\r\n");
        h.append("Accept-Ranges: bytes\r\n");
        h.append("Content-Length: ").append(end - start + 1).append("\r\n");
        if (partial) h.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(len).append("\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes("ISO-8859-1"));
        if (head) { out.flush(); return; }
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            raf.seek(start);
            byte[] buf = new byte[32 * 1024];
            long remaining = end - start + 1;
            while (remaining > 0) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (n < 0) break;
                out.write(buf, 0, n);
                remaining -= n;
            }
            out.flush();
        } finally {
            raf.close();
        }
    }

    // ------------------------------------------------------------------ remote (Drive)

    private static void serveRemote(OutputStream out, final String id, final String range, String mime, boolean head) throws IOException {
        HttpURLConnection c = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            final String token = Auth.token();
            c = Net.execute(new Net.Request() {
                public HttpURLConnection run(boolean extended) throws IOException {
                    HttpURLConnection h = Net.open(Drive.mediaUrl(id), extended);
                    h.setRequestProperty("Authorization", "Bearer " + token);
                    if (range != null) h.setRequestProperty("Range", range);
                    h.setReadTimeout(60000);
                    return h;
                }
            });
            if (c.getResponseCode() == 401 && attempt == 0) { Auth.invalidate(); c.disconnect(); continue; }
            break;
        }
        int code = c.getResponseCode();
        if (code != 200 && code != 206) {
            simple(out, code == 404 ? 404 : 502, "Drive returned " + code);
            return;
        }
        long length = c.getContentLength();
        StringBuilder h = new StringBuilder();
        h.append(code == 206 ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
        h.append("Content-Type: ").append(mime).append("\r\n");
        h.append("Accept-Ranges: bytes\r\n");
        if (length >= 0) h.append("Content-Length: ").append(length).append("\r\n");
        String cr = c.getHeaderField("Content-Range");
        if (cr != null) h.append("Content-Range: ").append(cr).append("\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes("ISO-8859-1"));
        if (head) { out.flush(); c.disconnect(); return; }

        // Tee a full (non-range or from-zero) response into the cache.
        boolean fromStart = code == 200 || (cr != null && cr.startsWith("bytes 0-"));
        long total = length;
        if (cr != null) {
            int slash = cr.lastIndexOf('/');
            try { total = Long.parseLong(cr.substring(slash + 1)); } catch (Exception ignored) { total = -1; }
        }
        boolean wholeFile = fromStart && length >= 0 && length == total;
        File part = AudioCache.partial(id);
        FileOutputStream cache = null;
        if (wholeFile && !part.exists()) {
            try { cache = new FileOutputStream(part); } catch (IOException ignored) { }
        }
        InputStream in = c.getInputStream();
        long written = 0;
        boolean ok = false;
        try {
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cache != null) {
                    try { cache.write(buf, 0, n); } catch (IOException e) { cache.close(); cache = null; part.delete(); }
                }
                written += n;
                out.write(buf, 0, n); // throws when MediaPlayer closes the socket (seek / skip)
            }
            out.flush();
            ok = true;
        } finally {
            in.close();
            c.disconnect();
            if (cache != null) {
                cache.close();
                if (ok && written == total) {
                    part.renameTo(AudioCache.complete(id));
                    AudioCache.trim(Prefs.cacheLimitBytes(), id);
                } else {
                    part.delete();
                }
            }
        }
    }

    /** Download a file straight into the cache (used by "Save for offline"). */
    public static boolean download(final String id) {
        if (AudioCache.has(id)) return true;
        File part = AudioCache.partial(id);
        HttpURLConnection c = null;
        try {
            final String token = Auth.token();
            c = Net.execute(new Net.Request() {
                public HttpURLConnection run(boolean extended) throws IOException {
                    HttpURLConnection h = Net.open(Drive.mediaUrl(id), extended);
                    h.setRequestProperty("Authorization", "Bearer " + token);
                    h.setReadTimeout(60000);
                    return h;
                }
            });
            if (c.getResponseCode() != 200) return false;
            InputStream in = c.getInputStream();
            FileOutputStream o = new FileOutputStream(part);
            try {
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            } finally {
                o.close();
                in.close();
            }
            return part.renameTo(AudioCache.complete(id));
        } catch (IOException e) {
            part.delete();
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void simple(OutputStream out, int code, String msg) throws IOException {
        byte[] body = msg.getBytes("UTF-8");
        out.write(("HTTP/1.1 " + code + " " + msg + "\r\nContent-Type: text/plain\r\nContent-Length: "
                + body.length + "\r\nConnection: close\r\n\r\n").getBytes("ISO-8859-1"));
        out.write(body);
        out.flush();
    }

    private static String mimeFor(String ext) {
        if (ext.equals(".mp3")) return "audio/mpeg";
        if (ext.equals(".m4a") || ext.equals(".mp4") || ext.equals(".aac")) return "audio/mp4";
        if (ext.equals(".ogg")) return "audio/ogg";
        if (ext.equals(".wav")) return "audio/x-wav";
        if (ext.equals(".mid") || ext.equals(".midi")) return "audio/midi";
        if (ext.equals(".amr")) return "audio/amr";
        if (ext.equals(".3gp")) return "audio/3gpp";
        return "application/octet-stream";
    }
}
