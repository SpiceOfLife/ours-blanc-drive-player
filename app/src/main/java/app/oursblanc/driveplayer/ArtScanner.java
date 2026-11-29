package app.oursblanc.driveplayer;

import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.List;

/**
 * Finds artwork for albums that still have none, once per album:
 *  1. picture embedded in a song already on the phone (download / cache),
 *  2. a cover.jpg / folder.jpg / front.jpg… image in the album's Drive folder,
 *  3. Drive's own thumbnail of the song (Drive extracts embedded art).
 * Network steps run on Wi-Fi only. Runs after {@link TagScanner}, which already saves
 * pictures embedded in tags it reads.
 */
public final class ArtScanner {
    private static final String TAG = "ObArt";
    private static final long MAX_IMAGE = 12L * 1024 * 1024;

    private static volatile boolean running;
    private static volatile String progress = "";

    private ArtScanner() {}

    public static boolean isRunning() { return running; }
    public static String progress() { return progress; }

    public static synchronized void start() {
        if (running || LibraryDb.get() == null || TagScanner.isRunning() && !Thread.currentThread().getName().equals("ob-tags")) return;
        running = true;
        new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                try { scan(); } catch (Throwable e) { Log.w(TAG, "artwork pass stopped", e); }
                progress = "";
                running = false;
            }
        }, "ob-art").start();
    }

    private static void scan() {
        LibraryDb db = LibraryDb.get();
        while (true) {
            List<LibraryDb.Song> batch = db.artCandidates(20);
            if (batch.isEmpty()) return;
            int left = db.artPending();
            for (LibraryDb.Song rep : batch) {
                String key = rep.albumKey;
                if (!Art.has(key)) {
                    boolean network = Net.onWifi();
                    if (!network && !hasLocal(db, key)) {
                        progress = "Artwork paused (Wi-Fi only)";
                        return; // try again later on Wi-Fi; album not marked as tried
                    }
                    progress = "Finding artwork… " + left + " albums left";
                    try {
                        if (!fromLocal(db, key) && network) {
                            if (!fromFolderImage(db, key)) fromThumbnail(key, rep.id);
                        }
                    } catch (Exception | OutOfMemoryError e) {
                        Log.d(TAG, "artwork failed for " + key + ": " + e);
                    }
                }
                db.markArtTried(key);
                left--;
                try { Thread.sleep(40); } catch (InterruptedException ignored) { }
            }
        }
    }

    private static boolean hasLocal(LibraryDb db, String key) {
        for (LibraryDb.Song s : db.albumSongs(key)) if (Downloads.localFile(s) != null) return true;
        return false;
    }

    private static boolean fromLocal(LibraryDb db, String key) {
        for (LibraryDb.Song s : db.albumSongs(key)) {
            File f = Downloads.localFile(s);
            if (f == null) continue;
            byte[] pic = TagScanner.embeddedPicture(f);
            if (pic != null) { Art.save(key, pic); if (Art.has(key)) return true; }
        }
        return false;
    }

    private static boolean fromFolderImage(LibraryDb db, String key) throws IOException {
        String fileId = db.folderImage(db.folderOf(key));
        if (fileId == null) return false;
        File tmp = new File(AudioCache.dir(), "cover.tmp");
        try {
            if (!download(Drive.mediaUrl(fileId), tmp, true)) return false;
            Art.saveFromFile(key, tmp);
            return Art.has(key);
        } finally {
            tmp.delete();
        }
    }

    private static boolean fromThumbnail(String key, String fileId) throws IOException {
        JSONObject j = Drive.getJson(Drive.API + "/" + fileId + "?fields=hasThumbnail,thumbnailLink&supportsAllDrives=true");
        String link = j.optString("thumbnailLink", "");
        if (!j.optBoolean("hasThumbnail", false) || link.length() == 0) return false;
        link = link.replaceAll("=s\\d+$", "=s400");
        File tmp = new File(AudioCache.dir(), "thumb.tmp");
        try {
            if (!download(link, tmp, true) && !download(link, tmp, false)) return false;
            Art.saveFromFile(key, tmp);
            return Art.has(key);
        } finally {
            tmp.delete();
        }
    }

    private static boolean download(final String url, File to, final boolean auth) throws IOException {
        final String token = auth ? Auth.token() : null;
        HttpURLConnection c = Net.execute(new Net.Request() {
            public HttpURLConnection run(boolean extended) throws IOException {
                HttpURLConnection h = Net.open(url, extended);
                if (token != null) h.setRequestProperty("Authorization", "Bearer " + token);
                h.setInstanceFollowRedirects(true);
                return h;
            }
        });
        try {
            int code = c.getResponseCode();
            if (code == 401 && auth) Auth.invalidate();
            if (code != 200) return false;
            InputStream in = c.getInputStream();
            FileOutputStream out = new FileOutputStream(to);
            long total = 0;
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    total += n;
                    if (total > MAX_IMAGE) return false;
                }
            } finally {
                out.close();
                in.close();
            }
            return total > 100;
        } finally {
            c.disconnect();
        }
    }
}
