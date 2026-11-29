package app.oursblanc.driveplayer;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.List;
import java.util.Locale;

/**
 * Background pass that reads ID3 tags (and cover art) to replace the folder-based guesses.
 * Downloaded/cached files are read locally; others fetch only the tag bytes with a Range
 * request (Wi-Fi only, so mobile data isn't spent on it).
 */
public final class TagScanner {
    private static final String TAG = "ObTags";
    private static final int MAX_TAG = 1024 * 1024;

    private static volatile boolean running;
    private static volatile String progress = "";

    private TagScanner() {}

    public static boolean isRunning() { return running; }
    public static String progress() { return progress; }

    public static synchronized void start() {
        if (running || LibraryDb.get() == null) return;
        running = true;
        new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                try { scan(); } catch (Throwable e) { Log.w(TAG, "scan stopped", e); }
                progress = "";
                running = false;
            }
        }, "ob-tags").start();
    }

    private static void scan() {
        LibraryDb db = LibraryDb.get();
        int done = 0;
        while (true) {
            List<LibraryDb.Song> batch = db.untagged(20);
            if (batch.isEmpty()) break;
            int left = db.untaggedCount();
            for (LibraryDb.Song s : batch) {
                File local = Downloads.localFile(s);
                if (local == null && !Net.onWifi()) { progress = "Reading tags paused (Wi-Fi only)"; return; }
                progress = "Reading tags… " + left + " left";
                try {
                    if (isMp4(s.name)) {
                        Mp4Tags m = local != null ? readMp4(local) : Mp4Tags.read(remoteSource(s.id, s.size));
                        if (m != null) {
                            db.applyTags(s.id, m.title, m.artist, m.albumArtist, m.album, m.genre, m.track, m.disc);
                            LibraryDb.Song u = db.song(s.id);
                            if (m.picture != null && u != null) Art.save(u.albumKey, m.picture);
                        } else {
                            db.markTagged(s.id);
                        }
                    } else {
                        byte[] tag = local != null ? readLocal(local) : readRemote(s.id, s.name);
                        Id3 t = tag == null ? null : Id3.parse(tag, tag.length);
                        if (t != null) {
                            db.applyTags(s.id, t.title, t.artist, t.albumArtist, t.album, t.genre, t.track, t.disc);
                            LibraryDb.Song u = db.song(s.id);
                            if (t.picture != null && u != null) Art.save(u.albumKey, t.picture);
                        } else {
                            db.markTagged(s.id);
                        }
                    }
                } catch (Exception | OutOfMemoryError e) {
                    Log.d(TAG, "tag read failed for " + s.name + ": " + e);
                    db.markTagged(s.id); // don't retry forever
                }
                left--;
                done++;
                try { Thread.sleep(30); } catch (InterruptedException ignored) { }
            }
        }
        Log.i(TAG, "tagged " + done + " songs");
        ArtScanner.start();
    }

    /** Pull cover art out of a local file if the album has none yet. */
    public static void artFromFile(String albumKey, File f) {
        byte[] pic = embeddedPicture(f);
        if (pic != null) Art.save(albumKey, pic);
    }

    /** The picture embedded in a local MP3 / M4A, or null. */
    static byte[] embeddedPicture(File f) {
        try {
            if (isMp4(f.getName())) {
                Mp4Tags m = readMp4(f);
                return m == null ? null : m.picture;
            }
            byte[] tag = readLocal(f);
            Id3 t = tag == null ? null : Id3.parse(tag, tag.length);
            return t == null ? null : t.picture;
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    static boolean isMp4(String name) {
        String n = name.toLowerCase(Locale.US);
        return n.endsWith(".m4a") || n.endsWith(".mp4") || n.endsWith(".m4b") || n.endsWith(".3gp");
    }

    /** Read MP4 tags from a local file, closing it afterwards. */
    static Mp4Tags readMp4(File f) throws IOException {
        final java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r");
        try {
            return Mp4Tags.read(new Mp4Tags.Source() {
                public long length() throws IOException { return r.length(); }
                public byte[] read(long off, int len) throws IOException {
                    int n = (int) Math.max(0, Math.min(len, r.length() - off));
                    byte[] b = new byte[n];
                    r.seek(off);
                    r.readFully(b);
                    return b;
                }
            });
        } finally {
            r.close();
        }
    }

    static Mp4Tags.Source remoteSource(final String id, final long size) {
        return new Mp4Tags.Source() {
            public long length() { return size > 0 ? size : Long.MAX_VALUE / 4; }
            public byte[] read(long off, int len) throws IOException {
                byte[] b = range(id, off, off + len - 1);
                if (b == null) throw new IOException("range failed");
                return b;
            }
        };
    }

    private static boolean mayHaveId3(String name) {
        String n = name.toLowerCase(Locale.US);
        return n.endsWith(".mp3") || n.endsWith(".mp2") || n.endsWith(".aac");
    }

    private static byte[] readLocal(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            byte[] head = new byte[10];
            if (in.read(head) < 10) return null;
            int len = Id3.tagLength(head);
            if (len < 0) return null;
            len = Math.min(len, MAX_TAG);
            byte[] all = new byte[len];
            System.arraycopy(head, 0, all, 0, 10);
            int off = 10;
            while (off < len) {
                int n = in.read(all, off, len - off);
                if (n < 0) break;
                off += n;
            }
            return all;
        } finally {
            in.close();
        }
    }

    private static byte[] readRemote(String id, String name) throws IOException {
        if (!mayHaveId3(name)) return null;
        byte[] head = range(id, 0, 9);
        if (head == null || Id3.tagLength(head) < 0) return null;
        int len = Math.min(Id3.tagLength(head), MAX_TAG);
        return range(id, 0, len - 1);
    }

    private static byte[] range(final String id, final long from, final long to) throws IOException {
        final String token = Auth.token();
        HttpURLConnection c = Net.execute(new Net.Request() {
            public HttpURLConnection run(boolean extended) throws IOException {
                HttpURLConnection h = Net.open(Drive.mediaUrl(id), extended);
                h.setRequestProperty("Authorization", "Bearer " + token);
                h.setRequestProperty("Range", "bytes=" + from + "-" + to);
                return h;
            }
        });
        try {
            int code = c.getResponseCode();
            if (code == 401) { Auth.invalidate(); throw new IOException("unauthorized"); }
            if (code != 206 && code != 200) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            long want = to - from + 1;
            while (out.size() < want && (n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }
}
