package app.oursblanc.driveplayer;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/** Album artwork: one 300 px JPEG per album on the SD card, plus a small in-memory LRU. */
public final class Art {
    private Art() {}

    private static final int MAX_ENTRIES = 40;
    private static final Map<String, Bitmap> memory = new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > MAX_ENTRIES; }
    };

    static File dir() {
        File d = new File(Downloads.root(), ".art");
        d.mkdirs();
        return d;
    }

    static File file(String albumKey) {
        return new File(dir(), md5(albumKey == null ? "" : albumKey) + ".jpg");
    }

    public static boolean has(String albumKey) { return file(albumKey).isFile(); }

    /** Save the picture from a tag (any size) as a 300 px JPEG, once per album. */
    public static void save(String albumKey, byte[] picture) {
        if (picture == null || picture.length < 100 || has(albumKey)) return;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(picture, 0, picture.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 300 && o.outHeight / (sample * 2) >= 300) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeByteArray(picture, 0, picture.length, o);
            if (b == null) return;
            writeScaled(albumKey, b);
        } catch (Exception | OutOfMemoryError ignored) { }
    }

    /** Save an image file (cover.jpg, Drive thumbnail…) as the album's artwork. */
    public static void saveFromFile(String albumKey, File src) {
        if (has(albumKey) || !src.isFile()) return;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(src.getAbsolutePath(), o);
            if (o.outWidth <= 0) return;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 300 && o.outHeight / (sample * 2) >= 300) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeFile(src.getAbsolutePath(), o);
            if (b == null) return;
            writeScaled(albumKey, b);
        } catch (Exception | OutOfMemoryError ignored) { }
    }

    private static void writeScaled(String albumKey, Bitmap b) throws java.io.IOException {
        if (b.getWidth() > 300 || b.getHeight() > 300) {
            float s = 300f / Math.max(b.getWidth(), b.getHeight());
            Bitmap r = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * s), Math.round(b.getHeight() * s), true);
            if (r != b) b.recycle();
            b = r;
        }
        FileOutputStream out = new FileOutputStream(file(albumKey));
        try { b.compress(Bitmap.CompressFormat.JPEG, 85, out); } finally { out.close(); }
        b.recycle();
        synchronized (Art.class) { memory.clear(); }
    }

    /** Artwork scaled to about {@code px}, or null. Call off the UI thread for large lists if possible. */
    public static synchronized Bitmap load(String albumKey, int px) {
        String k = albumKey + "@" + px;
        Bitmap b = memory.get(k);
        if (b != null) return b;
        File f = file(albumKey);
        if (!f.isFile()) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = px <= 80 ? 4 : (px <= 160 ? 2 : 1);
            b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (OutOfMemoryError e) {
            memory.clear();
            return null;
        }
        if (b != null) memory.put(k, b);
        return b;
    }

    private static String md5(String s) {
        try {
            byte[] h = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : h) sb.append(Integer.toHexString((x & 0xFF) | 0x100).substring(1));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
