package app.oursblanc.driveplayer;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Local index of the music in Google Drive. Browsing never touches the network,
 * so the iPod menus work offline and stay instant with thousands of songs.
 */
public final class LibraryDb extends SQLiteOpenHelper {
    private static LibraryDb instance;

    public static synchronized LibraryDb get(Context c) {
        if (instance == null) instance = new LibraryDb(c.getApplicationContext());
        return instance;
    }

    public static LibraryDb get() { return instance; }

    private LibraryDb(Context c) { super(c, "library.db", null, 2); }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE tracks (id TEXT PRIMARY KEY, name TEXT, title TEXT, artist TEXT, album_artist TEXT,"
                + " album TEXT, album_key TEXT, genre TEXT, track INTEGER, disc INTEGER, folder_id TEXT, size INTEGER,"
                + " mime TEXT, modified INTEGER, added INTEGER, tagged INTEGER DEFAULT 0, download TEXT,"
                + " dl_state INTEGER DEFAULT 0, plays INTEGER DEFAULT 0, last_played INTEGER DEFAULT 0, seen INTEGER)");
        db.execSQL("CREATE INDEX t_artist ON tracks(artist COLLATE NOCASE)");
        db.execSQL("CREATE INDEX t_album ON tracks(album_key)");
        db.execSQL("CREATE INDEX t_folder ON tracks(folder_id)");
        db.execSQL("CREATE TABLE folders (id TEXT PRIMARY KEY, name TEXT, parent TEXT)");
        db.execSQL("CREATE TABLE otg (pos INTEGER PRIMARY KEY AUTOINCREMENT, track_id TEXT)");
        createArtTables(db);
    }

    private static void createArtTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS art_tried (album_key TEXT PRIMARY KEY)");
        db.execSQL("CREATE TABLE IF NOT EXISTS folder_images (folder_id TEXT PRIMARY KEY, file_id TEXT, name TEXT, rank INTEGER)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int o, int n) {
        if (o < 2) {
            createArtTables(db);
            // v0.2.x skipped MP4 tags; read those files again for titles and artwork
            db.execSQL("UPDATE tracks SET tagged = 0 WHERE name LIKE '%.m4a' OR name LIKE '%.mp4' OR name LIKE '%.aac'");
        }
    }

    // ------------------------------------------------------------------ artwork bookkeeping

    /** One representative song per album that hasn't been through the artwork pass yet. */
    public List<Song> artCandidates(int limit) {
        return songs("album_key NOT IN (SELECT album_key FROM art_tried) GROUP BY album_key", null, "album_key LIMIT " + limit);
    }

    public int artPending() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(DISTINCT album_key) FROM tracks"
                + " WHERE album_key NOT IN (SELECT album_key FROM art_tried)", null);
        try { return c.moveToFirst() ? c.getInt(0) : 0; } finally { c.close(); }
    }

    public int albumCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(DISTINCT album_key) FROM tracks", null);
        try { return c.moveToFirst() ? c.getInt(0) : 0; } finally { c.close(); }
    }

    public void markArtTried(String albumKey) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO art_tried (album_key) VALUES (?)", new Object[]{albumKey});
    }

    public void clearArtTried() { getWritableDatabase().execSQL("DELETE FROM art_tried"); }

    public String folderOf(String albumKey) {
        Cursor c = getReadableDatabase().rawQuery("SELECT folder_id FROM tracks WHERE album_key = ? LIMIT 1", new String[]{albumKey});
        try { return c.moveToFirst() ? c.getString(0) : null; } finally { c.close(); }
    }

    /** Cover image file id for a folder, also looking one level up (Album/CD1/…). */
    public String folderImage(String folderId) {
        for (int i = 0; i < 2 && folderId != null; i++) {
            Cursor c = getReadableDatabase().rawQuery("SELECT file_id FROM folder_images WHERE folder_id = ?", new String[]{folderId});
            try { if (c.moveToFirst()) return c.getString(0); } finally { c.close(); }
            Cursor p = getReadableDatabase().rawQuery("SELECT parent FROM folders WHERE id = ?", new String[]{folderId});
            try { folderId = p.moveToFirst() ? p.getString(0) : null; } finally { p.close(); }
        }
        return null;
    }

    /** Songs of an album that are on the phone (downloaded first). */
    public List<Song> albumSongs(String albumKey) {
        return songs("album_key = ?", new String[]{albumKey}, "dl_state DESC, track");
    }

    // ------------------------------------------------------------------ model

    public static final int DL_NONE = 0, DL_QUEUED = 1, DL_DONE = 2;

    public static final class Song {
        public String id, name, title, artist, album, albumKey, genre, download;
        public int track, dlState;
        public long size;

        public PlayerService.Track toTrack() {
            return new PlayerService.Track(id, name, title, artist, album, albumKey);
        }

        public boolean isDownloaded() { return dlState == DL_DONE && download != null && new File(download).isFile(); }
    }

    /** Grouped row: an artist, album, genre or folder, with a song count. */
    public static final class Group {
        public String key, name, detail;
        public int count;
    }

    private static final String SONG_COLS = "id,name,title,artist,album,album_key,genre,track,download,dl_state,size";

    private static Song song(Cursor c) {
        Song s = new Song();
        s.id = c.getString(0); s.name = c.getString(1); s.title = c.getString(2); s.artist = c.getString(3);
        s.album = c.getString(4); s.albumKey = c.getString(5); s.genre = c.getString(6); s.track = c.getInt(7);
        s.download = c.getString(8); s.dlState = c.getInt(9); s.size = c.getLong(10);
        return s;
    }

    public List<Song> songs(String where, String[] args, String order) {
        List<Song> out = new ArrayList<Song>();
        Cursor c = getReadableDatabase().rawQuery("SELECT " + SONG_COLS + " FROM tracks"
                + (where == null ? "" : " WHERE " + where) + " ORDER BY " + order, args);
        try { while (c.moveToNext()) out.add(song(c)); } finally { c.close(); }
        return out;
    }

    public Song song(String id) {
        List<Song> l = songs("id = ?", new String[]{id}, "id");
        return l.isEmpty() ? null : l.get(0);
    }

    static String dlFilter(boolean downloadedOnly) { return downloadedOnly ? "dl_state = 2" : "1"; }

    public static final String TITLE_ORDER = "title COLLATE NOCASE";
    public static final String ALBUM_ORDER = "disc, track, title COLLATE NOCASE";

    public List<Group> artists(boolean dl) {
        return groups("SELECT artist, artist, COUNT(*), COUNT(DISTINCT album_key) FROM tracks WHERE " + dlFilter(dl)
                + " GROUP BY artist COLLATE NOCASE ORDER BY " + sortExpr("artist"), null, true);
    }

    public List<Group> albums(String artist, boolean dl) {
        String where = dlFilter(dl) + (artist != null ? " AND artist = ? COLLATE NOCASE" : "");
        return groups("SELECT album_key, album, COUNT(*), MAX(album_artist) FROM tracks WHERE " + where
                + " GROUP BY album_key ORDER BY " + sortExpr("album"), artist != null ? new String[]{artist} : null, false);
    }

    public List<Group> genres(boolean dl) {
        return groups("SELECT genre, genre, COUNT(*), COUNT(DISTINCT artist) FROM tracks WHERE " + dlFilter(dl)
                + " AND genre IS NOT NULL AND genre != '' GROUP BY genre COLLATE NOCASE ORDER BY genre COLLATE NOCASE", null, true);
    }

    public List<Group> genreArtists(String genre) {
        return groups("SELECT artist, artist, COUNT(*), COUNT(DISTINCT album_key) FROM tracks WHERE genre = ? COLLATE NOCASE"
                + " GROUP BY artist COLLATE NOCASE ORDER BY " + sortExpr("artist"), new String[]{genre}, true);
    }

    public List<Group> subfolders(String parent) {
        List<Group> out = new ArrayList<Group>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT f.id, f.name, (SELECT COUNT(*) FROM tracks t WHERE t.folder_id = f.id) FROM folders f"
                        + " WHERE f.parent = ? AND (EXISTS (SELECT 1 FROM tracks t WHERE t.folder_id = f.id)"
                        + " OR EXISTS (SELECT 1 FROM folders g WHERE g.parent = f.id)) ORDER BY f.name COLLATE NOCASE",
                new String[]{parent});
        try {
            while (c.moveToNext()) {
                Group g = new Group();
                g.key = c.getString(0); g.name = c.getString(1); g.count = c.getInt(2);
                out.add(g);
            }
        } finally { c.close(); }
        return out;
    }

    private List<Group> groups(String sql, String[] args, boolean countIsSecondary) {
        List<Group> out = new ArrayList<Group>();
        Cursor c = getReadableDatabase().rawQuery(sql, args);
        try {
            while (c.moveToNext()) {
                Group g = new Group();
                g.key = c.getString(0);
                g.name = c.getString(1);
                g.count = c.getInt(2);
                g.detail = c.getString(3);
                if (g.name == null || g.name.length() == 0) g.name = "Unknown";
                out.add(g);
            }
        } finally { c.close(); }
        return out;
    }

    /** Sort ignoring a leading "The " like iTunes/iPod. */
    private static String sortExpr(String col) {
        return "CASE WHEN " + col + " LIKE 'the %' THEN substr(" + col + ", 5) ELSE " + col + " END COLLATE NOCASE";
    }

    public int count(boolean dl) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM tracks WHERE " + dlFilter(dl), null);
        try { return c.moveToFirst() ? c.getInt(0) : 0; } finally { c.close(); }
    }

    public long downloadedBytes() {
        Cursor c = getReadableDatabase().rawQuery("SELECT SUM(size) FROM tracks WHERE dl_state = 2", null);
        try { return c.moveToFirst() ? c.getLong(0) : 0; } finally { c.close(); }
    }

    // ------------------------------------------------------------------ updates

    public void markPlayed(String id) {
        getWritableDatabase().execSQL("UPDATE tracks SET plays = plays + 1, last_played = ? WHERE id = ?",
                new Object[]{System.currentTimeMillis(), id});
    }

    public void setDownload(String id, int state, String path) {
        ContentValues v = new ContentValues();
        v.put("dl_state", state);
        v.put("download", path);
        getWritableDatabase().update("tracks", v, "id = ?", new String[]{id});
    }

    public void queueDownloads(List<Song> songs) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Song s : songs) {
                if (s.dlState == DL_NONE) db.execSQL("UPDATE tracks SET dl_state = 1 WHERE id = ? AND dl_state = 0", new Object[]{s.id});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    public Song nextQueuedDownload() {
        List<Song> l = songs("dl_state = 1", null, "artist COLLATE NOCASE, album_key, disc, track LIMIT 1");
        return l.isEmpty() ? null : l.get(0);
    }

    public int queuedDownloads() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM tracks WHERE dl_state = 1", null);
        try { return c.moveToFirst() ? c.getInt(0) : 0; } finally { c.close(); }
    }

    public void cancelQueuedDownloads() {
        getWritableDatabase().execSQL("UPDATE tracks SET dl_state = 0 WHERE dl_state = 1");
    }

    public void applyTags(String id, String title, String artist, String albumArtist, String album, String genre, int track, int disc) {
        Song s = song(id);
        if (s == null) return;
        ContentValues v = new ContentValues();
        v.put("tagged", 1);
        if (nz(title)) v.put("title", title.trim());
        if (nz(artist)) v.put("artist", artist.trim());
        String aa = nz(albumArtist) ? albumArtist.trim() : (nz(artist) ? artist.trim() : s.artist);
        v.put("album_artist", aa);
        String al = nz(album) ? album.trim() : s.album;
        v.put("album", al);
        v.put("album_key", albumKey(al, aa));
        if (nz(genre)) v.put("genre", genre.trim());
        if (track > 0) v.put("track", track);
        if (disc > 0) v.put("disc", disc);
        getWritableDatabase().update("tracks", v, "id = ?", new String[]{id});
    }

    public void markTagged(String id) {
        getWritableDatabase().execSQL("UPDATE tracks SET tagged = 1 WHERE id = ?", new Object[]{id});
    }

    public List<Song> untagged(int limit) {
        return songs("tagged = 0", null, "added DESC LIMIT " + limit);
    }

    public int untaggedCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM tracks WHERE tagged = 0", null);
        try { return c.moveToFirst() ? c.getInt(0) : 0; } finally { c.close(); }
    }

    // On-The-Go playlist
    public void otgAdd(List<Song> songs) {
        SQLiteDatabase db = getWritableDatabase();
        for (Song s : songs) db.execSQL("INSERT INTO otg (track_id) VALUES (?)", new Object[]{s.id});
    }

    public void otgClear() { getWritableDatabase().execSQL("DELETE FROM otg"); }

    public List<Song> otg() {
        List<Song> out = new ArrayList<Song>();
        Cursor c = getReadableDatabase().rawQuery("SELECT t.id,t.name,t.title,t.artist,t.album,t.album_key,t.genre,t.track,"
                + "t.download,t.dl_state,t.size FROM otg o JOIN tracks t ON t.id = o.track_id ORDER BY o.pos", null);
        try { while (c.moveToNext()) out.add(song(c)); } finally { c.close(); }
        return out;
    }

    static boolean nz(String s) { return s != null && s.trim().length() > 0; }

    public static String albumKey(String album, String albumArtist) {
        return (album == null ? "" : album.toLowerCase(Locale.US).trim()) + "|"
                + (albumArtist == null ? "" : albumArtist.toLowerCase(Locale.US).trim());
    }
}
