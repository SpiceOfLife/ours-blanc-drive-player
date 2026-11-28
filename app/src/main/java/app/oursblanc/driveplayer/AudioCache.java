package app.oursblanc.driveplayer;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.util.Arrays;
import java.util.Comparator;

/**
 * Audio files kept on the SD card: complete downloads are "<fileId>", in-progress ones "<fileId>.part".
 * Oldest files are evicted when the cache grows past the limit set in Settings.
 */
public final class AudioCache {
    private static File dir;

    private AudioCache() {}

    public static void init(Context c) {
        File base = null;
        if (Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
            base = new File(Environment.getExternalStorageDirectory(), "Android/data/" + c.getPackageName() + "/audio");
        }
        if (base == null || !(base.isDirectory() || base.mkdirs())) {
            base = new File(c.getCacheDir(), "audio"); // internal fallback (small)
            base.mkdirs();
        }
        dir = base;
    }

    public static File dir() { return dir; }

    public static File complete(String id) { return new File(dir, id); }

    public static File partial(String id) { return new File(dir, id + ".part"); }

    public static boolean has(String id) { return complete(id).isFile(); }

    public static long sizeBytes() {
        long total = 0;
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) total += f.length();
        return total;
    }

    public static void clear() {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
    }

    /** Delete least-recently-used complete files until the cache is under {@code limitBytes}. */
    public static synchronized void trim(long limitBytes, String keepId) {
        File[] files = dir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= limitBytes) return;
        Arrays.sort(files, new Comparator<File>() {
            public int compare(File a, File b) {
                long d = a.lastModified() - b.lastModified();
                return d < 0 ? -1 : (d > 0 ? 1 : 0);
            }
        });
        for (File f : files) {
            if (total <= limitBytes) break;
            if (f.getName().startsWith(keepId == null ? "\u0000" : keepId)) continue;
            total -= f.length();
            f.delete();
        }
    }

    /** Mark a cached file as recently used. */
    public static void touch(String id) {
        File f = complete(id);
        if (f.isFile()) f.setLastModified(System.currentTimeMillis());
    }
}
