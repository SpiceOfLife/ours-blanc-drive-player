package app.oursblanc.driveplayer;

import android.content.Context;
import android.content.Intent;
import android.os.Environment;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Songs kept permanently on the SD card under /sdcard/DrivePlayer/Music/Artist/Album/NN Title.ext.
 * Unlike the streaming cache these are never evicted. A .nomedia file keeps them out of the
 * stock music app so they don't show up twice.
 */
public final class Downloads {
    private Downloads() {}

    public static File root() {
        File r = new File(Environment.getExternalStorageDirectory(), "DrivePlayer");
        if (!r.isDirectory()) r.mkdirs();
        File nomedia = new File(r, ".nomedia");
        if (!nomedia.exists()) {
            try { nomedia.createNewFile(); } catch (IOException ignored) { }
        }
        return r;
    }

    public static boolean sdAvailable() {
        return Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState());
    }

    /** Where a song is (or would be) saved. */
    static File target(LibraryDb.Song s) {
        String ext = "";
        int dot = s.name.lastIndexOf('.');
        if (dot > 0) ext = s.name.substring(dot).toLowerCase(Locale.US);
        String num = s.track > 0 ? String.format(Locale.US, "%02d ", s.track) : "";
        File dir = new File(new File(new File(root(), "Music"), safe(s.artist)), safe(s.album));
        dir.mkdirs();
        File f = new File(dir, safe(num + s.title) + ext);
        // Different Drive files with the same name: keep them apart
        if (f.exists() && !s.id.equals(owner(f))) f = new File(dir, safe(num + s.title) + " [" + s.id.substring(0, 6) + "]" + ext);
        return f;
    }

    private static String owner(File f) {
        LibraryDb db = LibraryDb.get();
        List<LibraryDb.Song> l = db.songs("download = ?", new String[]{f.getAbsolutePath()}, "id");
        return l.isEmpty() ? null : l.get(0).id;
    }

    static String safe(String s) {
        if (s == null || s.trim().length() == 0) return "Unknown";
        String r = s.replaceAll("[\\\\/:*?\"<>|\\u0000-\\u001f]", "_").trim();
        if (r.startsWith(".")) r = "_" + r.substring(1);
        return r.length() > 80 ? r.substring(0, 80) : r;
    }

    /** The best local copy: a download, then the streaming cache. */
    public static File localFile(LibraryDb.Song s) {
        if (s.isDownloaded()) return new File(s.download);
        File c = AudioCache.complete(s.id);
        return c.isFile() ? c : null;
    }

    public static File localFile(String id) {
        LibraryDb db = LibraryDb.get();
        LibraryDb.Song s = db == null ? null : db.song(id);
        if (s != null) return localFile(s);
        File c = AudioCache.complete(id);
        return c.isFile() ? c : null;
    }

    public static boolean playableOffline(LibraryDb.Song s) { return localFile(s) != null; }

    /** Queue songs and make sure the download service is running. */
    public static void queue(Context c, List<LibraryDb.Song> songs) {
        LibraryDb.get().queueDownloads(songs);
        c.startService(new Intent(c, DownloadService.class));
    }

    public static void remove(List<LibraryDb.Song> songs) {
        LibraryDb db = LibraryDb.get();
        for (LibraryDb.Song s : songs) {
            if (s.download != null) {
                File f = new File(s.download);
                f.delete();
                File album = f.getParentFile();
                if (album != null && album.list() != null && album.list().length == 0) {
                    album.delete();
                    File artist = album.getParentFile();
                    if (artist != null && artist.list() != null && artist.list().length == 0) artist.delete();
                }
            }
            db.setDownload(s.id, LibraryDb.DL_NONE, null);
        }
    }
}
