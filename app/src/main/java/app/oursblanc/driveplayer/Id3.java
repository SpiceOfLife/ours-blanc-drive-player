package app.oursblanc.driveplayer;

import java.io.UnsupportedEncodingException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;

/**
 * Minimal ID3v2.2 / 2.3 / 2.4 reader: title, artist, album artist, album, genre, track, disc
 * and the front-cover picture. Latin-1 text that is really Shift_JIS (common in Japanese MP3s)
 * is decoded as Shift_JIS.
 */
public final class Id3 {
    public String title, artist, albumArtist, album, genre;
    public int track, disc;
    public byte[] picture;

    private Id3() {}

    /** Total tag length (header + body) from the first 10 bytes, or -1 when there is no ID3v2 tag. */
    public static int tagLength(byte[] head) {
        if (head.length < 10 || head[0] != 'I' || head[1] != 'D' || head[2] != '3') return -1;
        int size = ((head[6] & 0x7F) << 21) | ((head[7] & 0x7F) << 14) | ((head[8] & 0x7F) << 7) | (head[9] & 0x7F);
        boolean footer = (head[5] & 0x10) != 0;
        return 10 + size + (footer ? 10 : 0);
    }

    public static Id3 parse(byte[] d, int len) {
        if (tagLength(d) < 0) return null;
        int ver = d[3] & 0xFF;
        boolean unsync = (d[5] & 0x80) != 0;
        int end = Math.min(len, tagLength(d));
        if (unsync && ver < 4) {
            d = deunsync(d, end);
            end = d.length;
        }
        int pos = 10;
        if ((d[5] & 0x40) != 0 && ver >= 3 && pos + 4 <= end) { // extended header
            int ext = ver == 4 ? synchsafe(d, pos) : int32(d, pos) + 4;
            pos += ext;
        }
        Id3 t = new Id3();
        int idLen = ver == 2 ? 3 : 4, hdr = ver == 2 ? 6 : 10;
        while (pos + hdr <= end) {
            if (d[pos] == 0) break;
            String id;
            try { id = new String(d, pos, idLen, "ISO-8859-1"); } catch (UnsupportedEncodingException e) { break; }
            int size;
            if (ver == 2) size = ((d[pos + 3] & 0xFF) << 16) | ((d[pos + 4] & 0xFF) << 8) | (d[pos + 5] & 0xFF);
            else if (ver == 4) size = synchsafe(d, pos + 4);
            else size = int32(d, pos + 4);
            int body = pos + hdr;
            if (size <= 0 || body + size > end) break;
            t.frame(id, d, body, size);
            pos = body + size;
        }
        return t;
    }

    private void frame(String id, byte[] d, int off, int size) {
        if (id.equals("TIT2") || id.equals("TT2")) title = text(d, off, size);
        else if (id.equals("TPE1") || id.equals("TP1")) artist = text(d, off, size);
        else if (id.equals("TPE2") || id.equals("TP2")) albumArtist = text(d, off, size);
        else if (id.equals("TALB") || id.equals("TAL")) album = text(d, off, size);
        else if (id.equals("TCON") || id.equals("TCO")) genre = cleanGenre(text(d, off, size));
        else if (id.equals("TRCK") || id.equals("TRK")) track = leadingInt(text(d, off, size));
        else if (id.equals("TPOS") || id.equals("TPA")) disc = leadingInt(text(d, off, size));
        else if ((id.equals("APIC") || id.equals("PIC")) && picture == null) picture(id, d, off, size);
    }

    private void picture(String id, byte[] d, int off, int size) {
        int enc = d[off] & 0xFF, p = off + 1, end = off + size;
        if (id.equals("PIC")) p += 3; // image format
        else { while (p < end && d[p] != 0) p++; p++; } // MIME type
        if (p >= end) return;
        p++; // picture type
        p = skipString(d, p, end, enc);
        if (p < end) {
            picture = new byte[end - p];
            System.arraycopy(d, p, picture, 0, end - p);
        }
    }

    private static int skipString(byte[] d, int p, int end, int enc) {
        if (enc == 1 || enc == 2) {
            while (p + 1 < end && !(d[p] == 0 && d[p + 1] == 0)) p += 2;
            return p + 2;
        }
        while (p < end && d[p] != 0) p++;
        return p + 1;
    }

    private static final Charset SJIS = Charset.forName("Shift_JIS");

    static String text(byte[] d, int off, int size) {
        if (size < 1) return null;
        int enc = d[off] & 0xFF;
        int start = off + 1, len = size - 1;
        try {
            String s;
            switch (enc) {
                case 1: s = new String(d, start, len, "UTF-16"); break;
                case 2: s = new String(d, start, len, "UTF-16BE"); break;
                case 3: s = new String(d, start, len, "UTF-8"); break;
                default: s = latin1OrSjis(d, start, len); break;
            }
            int nul = s.indexOf('\u0000');
            if (nul >= 0) s = s.substring(0, nul);
            s = s.trim();
            return s.length() == 0 ? null : s;
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    private static String latin1OrSjis(byte[] d, int start, int len) throws UnsupportedEncodingException {
        boolean high = false;
        for (int i = start; i < start + len; i++) if ((d[i] & 0x80) != 0) { high = true; break; }
        if (high) {
            CharsetDecoder dec = SJIS.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            try {
                CharBuffer cb = dec.decode(ByteBuffer.wrap(d, start, len));
                return cb.toString();
            } catch (CharacterCodingException ignored) { }
        }
        return new String(d, start, len, "ISO-8859-1");
    }

    private static final String[] GENRES = {"Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge",
            "Hip-Hop", "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno",
            "Industrial", "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack", "Euro-Techno", "Ambient",
            "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance", "Classical", "Instrumental", "Acid", "House", "Game",
            "Sound Clip", "Gospel", "Noise", "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative",
            "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic",
            "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40", "Christian Rap",
            "Pop/Funk", "Jungle", "Native American", "Cabaret", "New Wave", "Psychadelic", "Rave", "Showtunes",
            "Trailer", "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock"};

    /** "(8)" or "8" → "Jazz"; "(8)Bebop" → "Bebop". */
    static String cleanGenre(String g) {
        if (g == null) return null;
        String s = g.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\((\\d+)\\)(.*)$").matcher(s);
        if (m.matches()) {
            String rest = m.group(2).trim();
            if (rest.length() > 0) return rest;
            s = m.group(1);
        }
        if (s.matches("\\d+")) {
            int i = Integer.parseInt(s);
            return i < GENRES.length ? GENRES[i] : null;
        }
        return s;
    }

    static int leadingInt(String s) {
        if (s == null) return 0;
        int n = 0, i = 0;
        while (i < s.length() && Character.isDigit(s.charAt(i))) { n = n * 10 + (s.charAt(i) - '0'); i++; if (n > 9999) break; }
        return n;
    }

    private static int synchsafe(byte[] d, int p) {
        return ((d[p] & 0x7F) << 21) | ((d[p + 1] & 0x7F) << 14) | ((d[p + 2] & 0x7F) << 7) | (d[p + 3] & 0x7F);
    }

    private static int int32(byte[] d, int p) {
        return ((d[p] & 0xFF) << 24) | ((d[p + 1] & 0xFF) << 16) | ((d[p + 2] & 0xFF) << 8) | (d[p + 3] & 0xFF);
    }

    private static byte[] deunsync(byte[] d, int len) {
        byte[] out = new byte[len];
        int o = 0;
        for (int i = 0; i < len; i++) {
            out[o++] = d[i];
            if ((d[i] & 0xFF) == 0xFF && i + 1 < len && d[i + 1] == 0) i++;
        }
        byte[] r = new byte[o];
        System.arraycopy(out, 0, r, 0, o);
        return r;
    }
}
