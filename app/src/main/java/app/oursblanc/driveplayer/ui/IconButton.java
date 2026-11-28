package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Round-rect button with a vector transport glyph. Drawn rather than typed because
 * Android 2.3 fonts lack ▶ / ❚❚ glyphs.
 */
public class IconButton extends View {
    public static final int PLAY = 0, PAUSE = 1, PREV = 2, NEXT = 3, NOTE = 4;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private int kind;
    private int bg, fg;
    private boolean pressed;

    public IconButton(Context c, int kind, int bg, int fg, OnClickListener l) {
        super(c);
        this.kind = kind;
        this.bg = bg;
        this.fg = fg;
        setClickable(true);
        setOnClickListener(l);
    }

    public void setKind(int k) { if (k != kind) { kind = k; invalidate(); } }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getAction();
        if (a == MotionEvent.ACTION_DOWN) { pressed = true; invalidate(); }
        else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { pressed = false; invalidate(); }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (bg != 0) {
            paint.setColor(pressed ? Ui.darker(bg) : bg);
            rect.set(0, 0, w, h);
            float r = Math.min(Theme.dpf(14), h / 2f);
            c.drawRoundRect(rect, r, r, paint);
        }
        paint.setColor(pressed && bg == 0 ? Theme.alpha(fg, 0.5f) : fg);
        float s = Math.min(w, h) * (kind == NOTE ? 0.5f : 0.36f);
        float cx = w / 2f, cy = h / 2f;
        switch (kind) {
            case PLAY:
                triangle(c, cx - s * 0.38f, cy, s, true);
                break;
            case PAUSE: {
                float bw = s * 0.28f, gap = s * 0.2f;
                rect.set(cx - gap - bw, cy - s / 2, cx - gap, cy + s / 2);
                c.drawRoundRect(rect, bw * 0.25f, bw * 0.25f, paint);
                rect.set(cx + gap, cy - s / 2, cx + gap + bw, cy + s / 2);
                c.drawRoundRect(rect, bw * 0.25f, bw * 0.25f, paint);
                break;
            }
            case NEXT:
                triangle(c, cx - s * 0.55f, cy, s * 0.62f, true);
                triangle(c, cx - s * 0.05f, cy, s * 0.62f, true);
                c.drawRect(cx + s * 0.5f, cy - s * 0.31f, cx + s * 0.6f, cy + s * 0.31f, paint);
                break;
            case PREV:
                triangle(c, cx + s * 0.55f, cy, s * 0.62f, false);
                triangle(c, cx + s * 0.05f, cy, s * 0.62f, false);
                c.drawRect(cx - s * 0.6f, cy - s * 0.31f, cx - s * 0.5f, cy + s * 0.31f, paint);
                break;
            case NOTE:
            default: {
                float u = s / 4f;
                c.drawCircle(cx - 1.2f * u, cy + 1.6f * u, 1.1f * u, paint);
                c.drawCircle(cx + 1.8f * u, cy + 1.1f * u, 1.1f * u, paint);
                c.drawRect(cx - 0.35f * u, cy - 2.2f * u, cx - 0.1f * u, cy + 1.6f * u, paint);
                c.drawRect(cx + 2.65f * u, cy - 2.7f * u, cx + 2.9f * u, cy + 1.1f * u, paint);
                path.reset();
                path.moveTo(cx - 0.35f * u, cy - 2.2f * u);
                path.lineTo(cx + 2.9f * u, cy - 2.7f * u);
                path.lineTo(cx + 2.9f * u, cy - 1.8f * u);
                path.lineTo(cx - 0.35f * u, cy - 1.3f * u);
                path.close();
                c.drawPath(path, paint);
                break;
            }
        }
    }

    /** Triangle of height {@code s}; {@code x} is its flat side when pointing right, its tip-side base when left. */
    private void triangle(Canvas c, float x, float cy, float s, boolean right) {
        path.reset();
        if (right) {
            path.moveTo(x, cy - s / 2);
            path.lineTo(x + s * 0.87f, cy);
            path.lineTo(x, cy + s / 2);
        } else {
            path.moveTo(x, cy - s / 2);
            path.lineTo(x - s * 0.87f, cy);
            path.lineTo(x, cy + s / 2);
        }
        path.close();
        c.drawPath(path, paint);
    }
}
