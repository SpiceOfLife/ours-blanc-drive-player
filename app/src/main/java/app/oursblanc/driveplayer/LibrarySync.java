package app.oursblanc.driveplayer;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the local library from Drive in two requests-worth of paging: every audio file and
 * every folder. Artist / album / track are inferred from the usual "Artist/Album/01 Title.mp3"
 * layout and file names; {@link TagScanner} refines them later from the files' own tags.
 */
public final class LibrarySync {
    private static final String TAG = "ObSync";
    private static final String FOLDER = "application/vnd.google-apps.folder";

    public interface Listener { void onSyncProgress(String text, boolean done); }

    private static volatile boolean running;
    private static volatile String progress = "";

    private LibrarySync() {}

    public static boolean isRunning() { return running; }
    public static String progress() { return progress; }

    public static void start(final Listener l) {
        if (running) return;
        running = true;
        new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                String result;
                try {
                    int n = sync(l);
                    result = "Library updated · " + n + " songs";
                    Prefs.setLastSync(System.currentTimeMillis());
                } catch (Throwable e) {
                    Log.w(TAG, "sync failed", e);
                    result = "Update failed: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                }
                progress = result;
                running = false;
                if (l != null) l.onSyncProgress(result, true);
                TagScanner.start();
            }
        }, "ob-sync").start();
    }

    private static void report(Listener l, String s) {
        progress = s;
        if (l != null) l.onSyncProgress(s, false);
    }

    private interface PageHandler { void onPage(JSONArray files) throws JSONException; }

    /**
     * Folders are read first (small), then music page by page: each page of 400 songs is written
     * in its own short transaction, so memory stays flat and the UI thread never waits long on
     * the database (Android 2.3 has one shared SQLite connection, no WAL).
     */
    private static int sync(final Listener l) throws IOException, JSONException {
        report(l, "Reading folders\u2026");
        final Map<String, String[]> folders = new HashMap<String, String[]>(); // id -> {name, parent}
        listAll("mimeType = '" + FOLDER + "' and trashed = false", "nextPageToken,files(id,name,parents)", new PageHandler() {
            public void onPage(JSONArray arr) throws JSONException {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject f = arr.getJSONObject(i);
                    folders.put(f.getString("id"), new String[]{f.optString("name", ""), firstParent(f)});
                }
                report(l, "Reading folders\u2026 " + folders.size());
            }
        });

        final SQLiteDatabase db = LibraryDb.get().getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("folders", null, null);
            int n = 0;
            for (Map.Entry<String, String[]> e : folders.entrySet()) {
                ContentValues v = new ContentValues();
                v.put("id", e.getKey());
                v.put("name", e.getValue()[0]);
                v.put("parent", e.getValue()[1] == null ? "root" : e.getValue()[1]);
                db.insert("folders", null, v);
                if (++n % 300 == 0) { // let readers in now and then
                    db.setTransactionSuccessful();
                    db.endTransaction();
                    pause();
                    db.beginTransaction();
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        syncFolderImages(l, db);

        final String root = Prefs.libraryRoot();
        final long now = System.currentTimeMillis();
        final int[] count = {0};
        listAll("mimeType contains 'audio/' and trashed = false",
                "nextPageToken,files(id,name,mimeType,size,parents,modifiedTime)", new PageHandler() {
            public void onPage(JSONArray arr) throws JSONException {
                db.beginTransaction();
                try {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject f = arr.getJSONObject(i);
                        String name = f.optString("name", "");
                        String mime = f.optString("mimeType", "");
                        if (!Drive.isAudio(name, mime)) continue;
                        String parent = firstParent(f);
                        List<String> path = pathOf(parent, folders);
                        if (root.length() > 0 && !path.contains(root) && !root.equals(parent)) continue;
                        String id = f.getString("id");
                        ContentValues v = new ContentValues();
                        v.put("name", name);
                        v.put("folder_id", parent == null ? "root" : parent);
                        v.put("size", f.optLong("size", 0));
                        v.put("mime", mime);
                        v.put("seen", now);
                        long modified = parseTime(f.optString("modifiedTime", ""));
                        v.put("modified", modified);
                        int updated = db.update("tracks", v, "id = ?", new String[]{id});
                        if (updated == 0) {
                            Guess g = guess(name, folderNames(path, folders, root));
                            v.put("id", id);
                            v.put("title", g.title);
                            v.put("artist", g.artist);
                            v.put("album_artist", g.artist);
                            v.put("album", g.album);
                            v.put("album_key", LibraryDb.albumKey(g.album, g.artist));
                            v.put("track", g.track);
                            v.put("disc", g.disc);
                            v.put("added", modified > 0 ? modified : now);
                            db.insert("tracks", null, v);
                        }
                        count[0]++;
                    }
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
                report(l, "Reading music\u2026 " + count[0] + " songs");
                pause();
            }
        });

        // Remove songs that disappeared from Drive (their downloaded files stay on the SD card)
        db.delete("tracks", "seen IS NULL OR seen < ?", new String[]{String.valueOf(now)});
        return count[0];
    }

    private static final String[] COVER_WORDS = {"cover", "folder", "front", "albumart", "jacket", "artwork"};

    /** Remember cover.jpg / folder.jpg-style images next to the music, one per folder. */
    private static void syncFolderImages(final Listener l, final SQLiteDatabase db) throws IOException, JSONException {
        report(l, "Looking for cover images\u2026");
        StringBuilder q = new StringBuilder("mimeType contains 'image/' and trashed = false and (");
        for (int i = 0; i < COVER_WORDS.length; i++) {
            if (i > 0) q.append(" or ");
            q.append("name contains '").append(COVER_WORDS[i]).append("'");
        }
        q.append(")");
        final Map<String, String[]> best = new HashMap<String, String[]>(); // folder -> {fileId, name, rank}
        listAll(q.toString(), "nextPageToken,files(id,name,parents)", new PageHandler() {
            public void onPage(JSONArray arr) throws JSONException {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject f = arr.getJSONObject(i);
                    String parent = firstParent(f);
                    if (parent == null) continue;
                    String name = f.optString("name", "").toLowerCase(java.util.Locale.US);
                    int rank = 9;
                    for (int w = 0; w < COVER_WORDS.length; w++) if (name.startsWith(COVER_WORDS[w])) { rank = w; break; }
                    if (rank == 9) for (int w = 0; w < COVER_WORDS.length; w++) if (name.contains(COVER_WORDS[w])) { rank = 5 + w; break; }
                    String[] cur = best.get(parent);
                    if (cur == null || rank < Integer.parseInt(cur[2])) best.put(parent, new String[]{f.getString("id"), name, String.valueOf(rank)});
                }
            }
        });
        db.beginTransaction();
        try {
            db.delete("folder_images", null, null);
            for (Map.Entry<String, String[]> e : best.entrySet()) {
                ContentValues v = new ContentValues();
                v.put("folder_id", e.getKey());
                v.put("file_id", e.getValue()[0]);
                v.put("name", e.getValue()[1]);
                v.put("rank", Integer.parseInt(e.getValue()[2]));
                db.insert("folder_images", null, v);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void pause() {
        try { Thread.sleep(60); } catch (InterruptedException ignored) { }
    }

    private static void listAll(String q, String fields, PageHandler handler) throws IOException, JSONException {
        String pageToken = null;
        int pages = 0;
        do {
            StringBuilder url = new StringBuilder(Drive.API);
            url.append("?q=").append(Auth.enc(q))
                    .append("&pageSize=400&spaces=drive&corpora=user")
                    .append("&fields=").append(Auth.enc(fields));
            if (pageToken != null) url.append("&pageToken=").append(Auth.enc(pageToken));
            JSONObject j = Drive.getJson(url.toString());
            handler.onPage(j.getJSONArray("files"));
            pageToken = j.has("nextPageToken") ? j.getString("nextPageToken") : null;
            j = null; // let the page be collected before fetching the next
        } while (pageToken != null && ++pages < 500);
    }

    private static String firstParent(JSONObject f) {
        JSONArray p = f.optJSONArray("parents");
        return p != null && p.length() > 0 ? p.optString(0) : null;
    }

    /** Folder ids from the file's folder up to the top. */
    private static List<String> pathOf(String folder, Map<String, String[]> folders) {
        List<String> out = new ArrayList<String>();
        String cur = folder;
        int guard = 0;
        while (cur != null && folders.containsKey(cur) && guard++ < 32) {
            out.add(cur);
            cur = folders.get(cur)[1];
        }
        return out;
    }

    /** Folder names nearest-first, stopping at the library root. */
    private static List<String> folderNames(List<String> path, Map<String, String[]> folders, String root) {
        List<String> names = new ArrayList<String>();
        for (String id : path) {
            if (id.equals(root)) break;
            names.add(folders.get(id)[0]);
        }
        return names;
    }

    // ------------------------------------------------------------------ metadata inference

    static final class Guess {
        String title, artist, album;
        int track, disc;
    }

    private static final Pattern NUM_PREFIX = Pattern.compile("^(?:(\\d)[-.](\\d{1,3})|(\\d{1,3}))[\\s._\\-]+(.+)$");
    private static final Pattern DISC_FOLDER = Pattern.compile("(?i)^(cd|disc|disk)\\s*(\\d+)$");
    private static final Set<String> GENERIC = new HashSet<String>();
    static {
        for (String s : new String[]{"music", "mp3", "audio", "songs", "my music", "itunes", "itunes media",
                "ミュージック", "音楽", "music library", "drive", "my drive"}) GENERIC.add(s);
    }

    static Guess guess(String fileName, List<String> folderNames) {
        Guess g = new Guess();
        String base = fileName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        base = base.replace('_', ' ').trim();

        Matcher m = NUM_PREFIX.matcher(base);
        if (m.matches() && m.group(4).trim().length() > 0) {
            if (m.group(1) != null) { g.disc = parse(m.group(1)); g.track = parse(m.group(2)); }
            else g.track = parse(m.group(3));
            if (g.track > 0 && g.track < 400) base = m.group(4).trim();
            else g.track = 0;
        }

        List<String> names = new ArrayList<String>();
        for (String n : folderNames) {
            Matcher d = DISC_FOLDER.matcher(n.trim());
            if (d.matches()) { if (g.disc == 0) g.disc = parse(d.group(2)); continue; }
            if (GENERIC.contains(n.trim().toLowerCase())) break;
            names.add(n.trim());
        }

        String artistFromName = null;
        int dash = base.indexOf(" - ");
        if (dash > 0) { artistFromName = base.substring(0, dash).trim(); base = base.substring(dash + 3).trim(); }
        g.title = base.length() > 0 ? base : fileName;

        if (names.size() >= 2) {
            g.album = names.get(0);
            g.artist = names.get(1);
        } else if (names.size() == 1) {
            String n = names.get(0);
            int d = n.indexOf(" - ");
            if (d > 0) { g.artist = n.substring(0, d).trim(); g.album = n.substring(d + 3).trim(); }
            else { g.album = n; g.artist = artistFromName; }
        }
        // "Artist - Album" album folders
        if (g.album != null && g.artist != null && g.album.toLowerCase().startsWith(g.artist.toLowerCase() + " - ")) {
            g.album = g.album.substring(g.artist.length() + 3).trim();
        }
        if (artistFromName != null && (g.artist == null || names.size() < 2)) g.artist = artistFromName;
        if (g.artist == null || g.artist.length() == 0) g.artist = "Unknown Artist";
        if (g.album == null || g.album.length() == 0) g.album = "Unknown Album";
        return g;
    }

    private static int parse(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; }
    }

    private static long parseTime(String iso) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return f.parse(iso.length() >= 19 ? iso.substring(0, 19) : iso).getTime();
        } catch (Exception e) {
            return 0;
        }
    }
}
