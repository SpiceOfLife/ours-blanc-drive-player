package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The iPod "screen": a title bar, then either a menu list with the blue selection bar
 * and scroll bar, or the Now Playing view. All drawn by hand — no ListView — so it stays
 * smooth on a 1 GHz phone with thousands of rows.
 */
public class IPodScreen extends View {

    public static final class Row {
        public String text, detail, artKey, letter;
        public boolean chevron, dim, downloaded, queued;
        public Object payload;
    }

    public static class Page {
        public String title;
        public final List<Row> rows = new ArrayList<Row>();
        public int selected, top;
        public boolean tall;          // two-line rows with artwork (albums)
        public boolean nowPlaying;
        public String empty = "No music";
        public Object tag;            // what the activity needs to rebuild / act on the page
    }

    /** What the Now Playing view shows; filled by the activity. */
    public static final class NowPlaying {
        public String title = "", artist = "", album = "", artKey, counter = "", status = "";
        public int positionMs, durationMs;
        public boolean playing;
        public int mode;            // 0 progress, 1 volume, 2 scrub, 3 speed, 4 A-B repeat
        public float volume;
        public float speed = 1f;
        public int loopA = -1, loopB = -1;
    }

    public interface Listener {
        void onRowTapped(int index);
    }

    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Rect src = new Rect();
    private Page page;
    private NowPlaying np;
    private Listener listener;
    private String bigLetter;
    private long bigLetterUntil;
    private int battery = -1;

    public IPodScreen(Context c) {
        super(c);
        text.setTypeface(Theme.REGULAR);
    }

    public void setListener(Listener l) { listener = l; }

    public void show(Page p) { page = p; ensureVisible(); invalidate(); }

    public Page page() { return page; }

    public void setNowPlaying(NowPlaying n) { np = n; if (page != null && page.nowPlaying) invalidate(); }

    public void flashLetter(String letter) {
        bigLetter = letter;
        bigLetterUntil = SystemClock.uptimeMillis() + 700;
        invalidate();
        postInvalidateDelayed(720);
    }

    public void refreshBattery() {
        Intent b = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            battery = lvl < 0 ? -1 : lvl * 100 / Math.max(1, sc);
        }
    }

    // ------------------------------------------------------------------ geometry

    private float barH() { return Theme.dpf(24); }
    private float rowH() { return Theme.dpf(page != null && page.tall ? 46 : 30); }
    private int visibleRows() { return Math.max(1, (int) ((getHeight() - barH()) / rowH())); }

    public void ensureVisible() {
        if (page == null || page.nowPlaying || getHeight() == 0) return;
        int vis = visibleRows();
        if (page.selected < page.top) page.top = page.selected;
        if (page.selected >= page.top + vis) page.top = page.selected - vis + 1;
        page.top = Math.max(0, Math.min(page.top, Math.max(0, page.rows.size() - vis)));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) { ensureVisible(); }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        paint.setShader(null);
        paint.setColor(Theme.BACKGROUND);
        c.drawRect(0, 0, w, h, paint);
        if (page == null) return;
        drawTitleBar(c, w);
        if (page.nowPlaying) drawNowPlaying(c, w, h);
        else drawList(c, w, h);
        if (bigLetter != null && SystemClock.uptimeMillis() < bigLetterUntil) {
            float s = Theme.dpf(72);
            paint.setColor(0xCC2C2C2E);
            rect.set(w / 2f - s / 2, h / 2f - s / 2 + barH() / 2, w / 2f + s / 2, h / 2f + s / 2 + barH() / 2);
            c.drawRoundRect(rect, Theme.dpf(14), Theme.dpf(14), paint);
            text.setColor(Theme.LABEL);
            text.setTextSize(Theme.dpf(40));
            text.setTypeface(Theme.MEDIUM);
            text.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = text.getFontMetrics();
            c.drawText(bigLetter, rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) / 2, text);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(Theme.REGULAR);
        }
    }

    private void drawTitleBar(Canvas c, int w) {
        float bh = barH();
        paint.setShader(new LinearGradient(0, 0, 0, bh, 0xFF2C2C2E, 0xFF1C1C1E, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, bh, paint);
        paint.setShader(null);
        paint.setColor(Theme.SEPARATOR);
        c.drawRect(0, bh - 1, w, bh, paint);
        text.setColor(Theme.LABEL);
        text.setTextSize(Theme.dpf(13));
        text.setTypeface(Theme.MEDIUM);
        text.setTextAlign(Paint.Align.CENTER);
        String t = TextUtils.ellipsize(page.title == null ? "" : page.title, text, w - Theme.dpf(150), TextUtils.TruncateAt.END).toString();
        Paint.FontMetrics fm = text.getFontMetrics();
        float ty = bh / 2 - (fm.ascent + fm.descent) / 2;
        c.drawText(t, w / 2f, ty, text);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Theme.REGULAR);

        // play state (left)
        if (np != null && (np.playing || np.title.length() > 0)) {
            paint.setColor(np.playing ? Theme.BLUE : Theme.LABEL2);
            float x = Theme.dpf(10), cy = bh / 2, s = Theme.dpf(8);
            if (np.playing) {
                android.graphics.Path p = new android.graphics.Path();
                p.moveTo(x, cy - s / 2); p.lineTo(x + s * 0.85f, cy); p.lineTo(x, cy + s / 2); p.close();
                c.drawPath(p, paint);
            } else {
                c.drawRect(x, cy - s / 2, x + s * 0.3f, cy + s / 2, paint);
                c.drawRect(x + s * 0.55f, cy - s / 2, x + s * 0.85f, cy + s / 2, paint);
            }
        }
        // clock + battery (right) — the Android status bar is hidden
        float clockRight = w - Theme.dpf(10) - (battery >= 0 ? Theme.dpf(28) : 0);
        text.setTextSize(Theme.dpf(12));
        text.setColor(Theme.LABEL2);
        text.setTextAlign(Paint.Align.RIGHT);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        c.drawText(String.format(Locale.US, "%d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE)),
                clockRight, ty, text);
        text.setTextAlign(Paint.Align.LEFT);
        if (battery >= 0) {
            float bw = Theme.dpf(20), bht = Theme.dpf(9), x = w - Theme.dpf(10) - bw, y = bh / 2 - bht / 2;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Theme.dpf(1));
            paint.setColor(Theme.LABEL2);
            rect.set(x, y, x + bw, y + bht);
            c.drawRoundRect(rect, Theme.dpf(2), Theme.dpf(2), paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawRect(x + bw, y + bht * 0.3f, x + bw + Theme.dpf(1.5f), y + bht * 0.7f, paint);
            paint.setColor(battery <= 20 ? Theme.RED : Theme.GREEN);
            float inset = Theme.dpf(1.8f);
            c.drawRect(x + inset, y + inset, x + inset + (bw - 2 * inset) * battery / 100f, y + bht - inset, paint);
        }
    }

    private void drawList(Canvas c, int w, int h) {
        float bh = barH(), rh = rowH();
        int vis = visibleRows();
        if (page.rows.isEmpty()) {
            text.setColor(Theme.LABEL2);
            text.setTextSize(Theme.dpf(14));
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText(page.empty, w / 2f, bh + (h - bh) / 2f, text);
            text.setTextAlign(Paint.Align.LEFT);
            return;
        }
        boolean scroll = page.rows.size() > vis;
        float right = w - (scroll ? Theme.dpf(10) : 0);
        for (int i = 0; i < vis + 1; i++) {
            int idx = page.top + i;
            if (idx >= page.rows.size()) break;
            Row r = page.rows.get(idx);
            float y = bh + i * rh;
            boolean sel = idx == page.selected;
            if (sel) {
                paint.setShader(new LinearGradient(0, y, 0, y + rh, 0xFF3D8BFF, 0xFF0A60D8, Shader.TileMode.CLAMP));
                c.drawRect(0, y, right, y + rh, paint);
                paint.setShader(null);
            } else if (i > 0) {
                paint.setColor(0xFF1C1C1E);
                c.drawRect(Theme.dpf(10), y, right, y + 1, paint);
            }
            float x = Theme.dpf(10);
            if (page.tall) {
                float a = rh - Theme.dpf(8);
                Bitmap art = r.artKey != null ? app.oursblanc.driveplayer.Art.load(r.artKey, (int) a) : null;
                rect.set(x, y + Theme.dpf(4), x + a, y + Theme.dpf(4) + a);
                if (art != null) {
                    src.set(0, 0, art.getWidth(), art.getHeight());
                    c.drawBitmap(art, src, rect, paint);
                } else {
                    paint.setColor(sel ? 0x40FFFFFF : Theme.ELEVATED);
                    c.drawRoundRect(rect, Theme.dpf(3), Theme.dpf(3), paint);
                }
                x += a + Theme.dpf(8);
            }
            float trailing = Theme.dpf(r.chevron ? 22 : 8) + (r.downloaded || r.queued ? Theme.dpf(14) : 0);
            float tw = right - x - trailing;
            text.setTextSize(Theme.dpf(15));
            text.setTypeface(sel ? Theme.MEDIUM : Theme.REGULAR);
            text.setColor(sel ? 0xFFFFFFFF : (r.dim ? Theme.LABEL3 : Theme.LABEL));
            Paint.FontMetrics fm = text.getFontMetrics();
            if (page.tall && r.detail != null) {
                c.drawText(TextUtils.ellipsize(r.text, text, tw, TextUtils.TruncateAt.END).toString(), x, y + rh * 0.45f, text);
                text.setTextSize(Theme.dpf(12));
                text.setTypeface(Theme.REGULAR);
                text.setColor(sel ? 0xDDFFFFFF : Theme.LABEL2);
                c.drawText(TextUtils.ellipsize(r.detail, text, tw, TextUtils.TruncateAt.END).toString(), x, y + rh * 0.82f, text);
            } else {
                float ty = y + rh / 2 - (fm.ascent + fm.descent) / 2;
                String main = r.text;
                if (r.detail != null) {
                    text.setTextSize(Theme.dpf(12));
                    float dw = Math.min(text.measureText(r.detail), tw * 0.4f);
                    text.setColor(sel ? 0xDDFFFFFF : Theme.LABEL2);
                    String d = TextUtils.ellipsize(r.detail, text, dw, TextUtils.TruncateAt.END).toString();
                    c.drawText(d, x + tw - text.measureText(d), ty, text);
                    tw -= dw + Theme.dpf(8);
                    text.setTextSize(Theme.dpf(15));
                    text.setTypeface(sel ? Theme.MEDIUM : Theme.REGULAR);
                    text.setColor(sel ? 0xFFFFFFFF : (r.dim ? Theme.LABEL3 : Theme.LABEL));
                }
                c.drawText(TextUtils.ellipsize(main, text, tw, TextUtils.TruncateAt.END).toString(), x, ty, text);
            }
            float cy = y + rh / 2;
            float ax = right - Theme.dpf(r.chevron ? 22 : 8);
            if (r.downloaded || r.queued) {
                paint.setColor(sel ? 0xFFFFFFFF : (r.downloaded ? Theme.GREEN : Theme.ORANGE));
                if (r.downloaded) c.drawCircle(ax - Theme.dpf(5), cy, Theme.dpf(3.5f), paint);
                else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Theme.dpf(1.5f));
                    c.drawCircle(ax - Theme.dpf(5), cy, Theme.dpf(3.5f), paint);
                    paint.setStyle(Paint.Style.FILL);
                }
            }
            if (r.chevron) {
                paint.setColor(sel ? 0xFFFFFFFF : Theme.LABEL3);
                paint.setStrokeWidth(Theme.dpf(2));
                paint.setStrokeCap(Paint.Cap.ROUND);
                float cx = right - Theme.dpf(12);
                c.drawLine(cx - Theme.dpf(3), cy - Theme.dpf(5), cx + Theme.dpf(2), cy, paint);
                c.drawLine(cx + Theme.dpf(2), cy, cx - Theme.dpf(3), cy + Theme.dpf(5), paint);
            }
        }
        if (scroll) { // scroll bar
            float trackTop = bh + Theme.dpf(2), trackH = h - bh - Theme.dpf(4);
            paint.setColor(0xFF2C2C2E);
            rect.set(w - Theme.dpf(7), trackTop, w - Theme.dpf(3), trackTop + trackH);
            c.drawRoundRect(rect, Theme.dpf(2), Theme.dpf(2), paint);
            float frac = vis / (float) page.rows.size();
            float thumbH = Math.max(Theme.dpf(16), trackH * frac);
            float pos = page.top / (float) Math.max(1, page.rows.size() - vis);
            float ty = trackTop + (trackH - thumbH) * Math.min(1f, pos);
            paint.setColor(Theme.LABEL2);
            rect.set(w - Theme.dpf(7), ty, w - Theme.dpf(3), ty + thumbH);
            c.drawRoundRect(rect, Theme.dpf(2), Theme.dpf(2), paint);
        }
    }

    private void drawNowPlaying(Canvas c, int w, int h) {
        if (np == null) return;
        float bh = barH(), pad = Theme.dpf(12);
        float area = h - bh;
        float art = Math.min(area * 0.62f, w * 0.42f);
        float ax = pad, ay = bh + pad;
        Bitmap b = np.artKey != null ? app.oursblanc.driveplayer.Art.load(np.artKey, (int) art) : null;
        rect.set(ax, ay, ax + art, ay + art);
        if (b != null) {
            src.set(0, 0, b.getWidth(), b.getHeight());
            c.drawBitmap(b, src, rect, paint);
        } else {
            paint.setShader(new LinearGradient(ax, ay, ax + art, ay + art, Theme.ORANGE, Theme.PINK, Shader.TileMode.CLAMP));
            c.drawRoundRect(rect, Theme.dpf(6), Theme.dpf(6), paint);
            paint.setShader(null);
            paint.setColor(0xCCFFFFFF);
            float u = art / 10f, cx = rect.centerX(), cy = rect.centerY();
            c.drawCircle(cx - 1.2f * u, cy + 1.6f * u, 1.1f * u, paint);
            c.drawCircle(cx + 1.8f * u, cy + 1.1f * u, 1.1f * u, paint);
            c.drawRect(cx - 0.35f * u, cy - 2.2f * u, cx - 0.1f * u, cy + 1.6f * u, paint);
            c.drawRect(cx + 2.65f * u, cy - 2.7f * u, cx + 2.9f * u, cy + 1.1f * u, paint);
            c.drawRect(cx - 0.35f * u, cy - 2.6f * u, cx + 2.9f * u, cy - 1.9f * u, paint);
        }
        // text block
        float tx = ax + art + pad, tw = w - tx - pad;
        text.setTextSize(Theme.dpf(16));
        text.setTypeface(Theme.MEDIUM);
        text.setColor(Theme.LABEL);
        float ty = ay + Theme.dpf(16);
        ty = drawWrapped(c, np.title, tx, ty, tw, 2, Theme.dpf(19));
        text.setTypeface(Theme.REGULAR);
        text.setTextSize(Theme.dpf(13));
        text.setColor(Theme.LABEL2);
        c.drawText(TextUtils.ellipsize(np.artist, text, tw, TextUtils.TruncateAt.END).toString(), tx, ty + Theme.dpf(6), text);
        c.drawText(TextUtils.ellipsize(np.album, text, tw, TextUtils.TruncateAt.END).toString(), tx, ty + Theme.dpf(24), text);
        if (np.status.length() > 0) {
            text.setColor(Theme.ORANGE);
            text.setTextSize(Theme.dpf(11));
            c.drawText(TextUtils.ellipsize(np.status, text, tw, TextUtils.TruncateAt.END).toString(), tx, ty + Theme.dpf(42), text);
        }

        // bottom bar: progress / volume / scrub
        float barY = h - Theme.dpf(30), left = pad + Theme.dpf(38), right = w - pad - Theme.dpf(42);
        text.setTextSize(Theme.dpf(11));
        text.setColor(Theme.LABEL2);
        if (np.mode == 3) {
            c.drawText("50%", pad, barY + Theme.dpf(4), text);
            drawBar(c, left, right, barY, (np.speed - 0.5f), Theme.ORANGE, true);
            paint.setColor(Theme.LABEL2); // 100 % tick
            float tickX = left + (right - left) * 0.5f;
            c.drawRect(tickX - 1, barY - Theme.dpf(6), tickX + 1, barY + Theme.dpf(6), paint);
            c.drawText("150%", right + Theme.dpf(6), barY + Theme.dpf(4), text);
        } else if (np.mode == 1) {
            float vx = pad + Theme.dpf(6);
            paint.setColor(Theme.LABEL2);
            c.drawRect(vx, barY - Theme.dpf(3), vx + Theme.dpf(5), barY + Theme.dpf(3), paint);
            drawBar(c, left, right, barY, np.volume, Theme.BLUE, false);
            c.drawText(Math.round(np.volume * 100) + "%", right + Theme.dpf(8), barY + Theme.dpf(4), text);
        } else {
            float frac = np.durationMs > 0 ? Math.min(1f, np.positionMs / (float) np.durationMs) : 0f;
            c.drawText(fmt(np.positionMs), pad, barY + Theme.dpf(4), text);
            if (np.loopA >= 0 && np.durationMs > 0) { // A-B range
                float a = left + (right - left) * Math.min(1f, np.loopA / (float) np.durationMs);
                float bEnd = np.loopB >= 0 ? np.loopB : np.positionMs;
                float bx = left + (right - left) * Math.min(1f, bEnd / (float) np.durationMs);
                paint.setColor(0x6630D158);
                rect.set(a, barY - Theme.dpf(6), Math.max(a + 2, bx), barY + Theme.dpf(6));
                c.drawRect(rect, paint);
            }
            drawBar(c, left, right, barY, frac, np.mode == 2 ? Theme.ORANGE : np.mode == 4 ? Theme.GREEN : Theme.BLUE, np.mode == 2 || np.mode == 4);
            if (np.durationMs > 0) {
                text.setTextAlign(Paint.Align.CENTER);
                text.setColor(Theme.GREEN);
                if (np.loopA >= 0) c.drawText("A", left + (right - left) * Math.min(1f, np.loopA / (float) np.durationMs), barY + Theme.dpf(17), text);
                if (np.loopB >= 0) c.drawText("B", left + (right - left) * Math.min(1f, np.loopB / (float) np.durationMs), barY + Theme.dpf(17), text);
                text.setTextAlign(Paint.Align.LEFT);
                text.setColor(Theme.LABEL2);
            }
            String rem = np.durationMs > 0 ? "-" + fmt(Math.max(0, np.durationMs - np.positionMs)) : "";
            c.drawText(rem, right + Theme.dpf(6), barY + Theme.dpf(4), text);
        }
        if (np.counter.length() > 0) {
            text.setTextAlign(Paint.Align.CENTER);
            String label;
            if (np.mode == 2) label = "Scrubbing — turn the wheel";
            else if (np.mode == 1) label = "Volume";
            else if (np.mode == 3) label = "Speed " + Math.round(np.speed * 100) + "%";
            else if (np.mode == 4) label = np.loopB >= 0 ? "A-B Repeat · turn to fine-tune B"
                    : np.loopA >= 0 ? "\u23ED Set B · turn to fine-tune A" : "\u23EE Set A   \u23ED Set B";
            else {
                label = np.counter;
                if (np.speed != 1f) label += "  ·  " + Math.round(np.speed * 100) + "%";
                if (np.loopB >= 0) label += "  ·  A-B";
            }
            c.drawText(label,
                    w / 2f, barY - Theme.dpf(14), text);
            text.setTextAlign(Paint.Align.LEFT);
        }
    }

    private float drawWrapped(Canvas c, String s, float x, float y, float width, int maxLines, float lineH) {
        if (s == null) s = "";
        int start = 0;
        for (int line = 0; line < maxLines && start < s.length(); line++) {
            int n = text.breakText(s, start, s.length(), true, width, null);
            if (n <= 0) break;
            String part = s.substring(start, start + n);
            if (line == maxLines - 1 && start + n < s.length()) {
                part = TextUtils.ellipsize(s.substring(start), text, width, TextUtils.TruncateAt.END).toString();
            }
            c.drawText(part, x, y, text);
            y += lineH;
            start += n;
        }
        return y;
    }

    private void drawBar(Canvas c, float l, float r, float y, float frac, int color, boolean diamond) {
        float th = Theme.dpf(5);
        paint.setColor(0xFF3A3A3C);
        rect.set(l, y - th / 2, r, y + th / 2);
        c.drawRoundRect(rect, th / 2, th / 2, paint);
        paint.setColor(color);
        rect.set(l, y - th / 2, l + (r - l) * frac, y + th / 2);
        c.drawRoundRect(rect, th / 2, th / 2, paint);
        if (diamond) {
            float x = l + (r - l) * frac, s = Theme.dpf(7);
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(x, y - s); p.lineTo(x + s, y); p.lineTo(x, y + s); p.lineTo(x - s, y); p.close();
            paint.setColor(0xFFFFFFFF);
            c.drawPath(p, paint);
        }
    }

    private static String fmt(int ms) {
        int s = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    // ------------------------------------------------------------------ touch: drag to scroll, tap to open

    private float downY, lastY;
    private boolean dragging;
    private float dragAccum;

    /** The screen is display-only: everything is done with the click wheel, like a real iPod. */
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return true; // swallow touches
    }
}
