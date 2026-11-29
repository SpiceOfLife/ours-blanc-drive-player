package app.oursblanc.driveplayer;

import java.io.IOException;
import java.io.UnsupportedEncodingException;

/**
 * iTunes-style MP4/M4A metadata: moov › udta › meta › ilst (©nam, ©ART, aART, ©alb, ©gen/gnre,
 * trkn, disk, covr). Works on a byte range that starts at the moov box, so callers can fetch
 * just that box wherever it sits in the file.
 */
public final class Mp4Tags {
    public String title, artist, albumArtist, album, genre;
    public int track, disc;
    public byte[] picture;

    /** Random access to the file: local or ranged HTTP. */
    public interface Source {
        long length() throws IOException;
        byte[] read(long offset, int len) throws IOException;
    }

    private static final int MAX_MOOV = 6 * 1024 * 1024;

    /** Find the top-level moov box and parse it. Null when the file isn't MP4 or has no tags. */
    public static Mp4Tags read(Source src) throws IOException {
        long len = src.length();
        long pos = 0;
        for (int guard = 0; guard < 64 && pos + 8 <= len; guard++) {
            byte[] h = src.read(pos, 16);
            if (h.length < 8) return null;
            long size = u32(h, 0);
            String type = type(h, 4);
            int hdr = 8;
            if (size == 1 && h.length >= 16) { size = u64(h, 8); hdr = 16; }
            else if (size == 0) size = len - pos;
            if (size < hdr) return null;
            if (guard == 0 && !type.equals("ftyp")) return null; // not MP4
            if (type.equals("moov")) {
                if (size > MAX_MOOV) return null;
                byte[] moov = src.read(pos, (int) size);
                Mp4Tags t = new Mp4Tags();
                t.walk(moov, hdr, moov.length, "moov");
                return t;
            }
            pos += size;
        }
        return null;
    }

    private void walk(byte[] d, int start, int end, String parent) {
        int p = start;
        while (p + 8 <= end) {
            long size = u32(d, p);
            String type = type(d, p + 4);
            int hdr = 8;
            if (size == 1 && p + 16 <= end) { size = u64(d, p + 8); hdr = 16; }
            else if (size == 0) size = end - p;
            if (size < hdr || p + size > end) return;
            int body = p + hdr, boxEnd = (int) (p + size);
            if (type.equals("udta") || type.equals("ilst")) walk(d, body, boxEnd, type);
            else if (type.equals("meta")) walk(d, body + 4, boxEnd, type); // full box: skip version/flags
            else if (parent.equals("ilst")) item(type, d, body, boxEnd);
            p = boxEnd;
        }
    }

    private void item(String key, byte[] d, int start, int end) {
        // each item holds a "data" box: size, "data", type(4), locale(4), payload
        int p = start;
        while (p + 16 <= end) {
            long size = u32(d, p);
            if (size < 16 || p + size > end) return;
            if (type(d, p + 4).equals("data")) {
                int payload = p + 16, plen = (int) size - 16;
                apply(key, d, payload, plen);
                return;
            }
            p += (int) size;
        }
    }

    private void apply(String key, byte[] d, int off, int len) {
        try {
            if (key.equals("©nam")) title = str(d, off, len);
            else if (key.equals("©ART")) artist = str(d, off, len);
            else if (key.equals("aART")) albumArtist = str(d, off, len);
            else if (key.equals("©alb")) album = str(d, off, len);
            else if (key.equals("©gen")) genre = str(d, off, len);
            else if (key.equals("gnre") && len >= 2 && genre == null) {
                int g = ((d[off] & 0xFF) << 8 | (d[off + 1] & 0xFF)) - 1;
                genre = Id3.cleanGenre(String.valueOf(g));
            } else if (key.equals("trkn") && len >= 4) track = (d[off + 2] & 0xFF) << 8 | (d[off + 3] & 0xFF);
            else if (key.equals("disk") && len >= 4) disc = (d[off + 2] & 0xFF) << 8 | (d[off + 3] & 0xFF);
            else if (key.equals("covr") && picture == null && len > 0) {
                picture = new byte[len];
                System.arraycopy(d, off, picture, 0, len);
            }
        } catch (UnsupportedEncodingException ignored) { }
    }

    private static String str(byte[] d, int off, int len) throws UnsupportedEncodingException {
        String s = new String(d, off, len, "UTF-8").trim();
        return s.length() == 0 ? null : s;
    }

    private static String type(byte[] d, int p) {
        try { return new String(d, p, 4, "ISO-8859-1"); } catch (UnsupportedEncodingException e) { return ""; }
    }

    private static long u32(byte[] d, int p) {
        return ((long) (d[p] & 0xFF) << 24) | ((d[p + 1] & 0xFF) << 16) | ((d[p + 2] & 0xFF) << 8) | (d[p + 3] & 0xFF);
    }

    private static long u64(byte[] d, int p) {
        return (u32(d, p) << 32) | u32(d, p + 4);
    }
}
