package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/** The classic "slide to unlock" bar with a shimmering label. */
public class SlideToUnlock extends View {
    public interface OnUnlock { void onUnlock(); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final OnUnlock listener;
    private float knobX;        // offset of the knob from its start
    private float touchOffset;
    private boolean dragging;

    public SlideToUnlock(Context c, OnUnlock l) {
        super(c);
        listener = l;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Theme.REGULAR);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(getDefaultSize(Theme.dp(300), w), Theme.dp(64));
    }

    private float pad() { return Theme.dpf(5); }
    private float knobW() { return Theme.dpf(70); }
    private float maxX() { return getWidth() - 2 * pad() - knobW(); }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), r = h / 2f;
        paint.setShader(null);
        paint.setColor(0xFF1C1C1E);
        rect.set(0, 0, w, h);
        c.drawRoundRect(rect, r, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Theme.dpf(1));
        paint.setColor(0xFF3A3A3C);
        c.drawRoundRect(rect, r, r, paint);
        paint.setStyle(Paint.Style.FILL);

        // shimmering label
        float textX = pad() + knobW() + (w - pad() - knobW()) / 2f;
        paint.setTextSize(Theme.dpf(19));
        long t = SystemClock.uptimeMillis() % 2200;
        float sx = -w * 0.3f + (w * 1.6f) * (t / 2200f);
        paint.setShader(new LinearGradient(sx - w * 0.15f, 0, sx + w * 0.15f, 0,
                new int[]{0xFF636366, 0xFFFFFFFF, 0xFF636366}, null, Shader.TileMode.CLAMP));
        Paint.FontMetrics fm = paint.getFontMetrics();
        paint.setAlpha(Math.max(0, 255 - (int) (knobX / Math.max(1, maxX()) * 400)));
        c.drawText("slide to unlock", textX, h / 2 - (fm.ascent + fm.descent) / 2, paint);
        paint.setShader(null);
        paint.setAlpha(255);
        if (!dragging) postInvalidateDelayed(40);

        // knob
        float kx = pad() + knobX;
        paint.setShader(new LinearGradient(0, pad(), 0, h - pad(), 0xFFF2F2F7, 0xFFC7C7CC, Shader.TileMode.CLAMP));
        rect.set(kx, pad(), kx + knobW(), h - pad());
        c.drawRoundRect(rect, r - pad(), r - pad(), paint);
        paint.setShader(null);
        // arrow
        paint.setColor(0xFF8E8E93);
        float cx = rect.centerX(), cy = rect.centerY(), s = Theme.dpf(10);
        path.reset();
        path.moveTo(cx - s, cy - s * 0.35f);
        path.lineTo(cx + s * 0.1f, cy - s * 0.35f);
        path.lineTo(cx + s * 0.1f, cy - s * 0.8f);
        path.lineTo(cx + s, cy);
        path.lineTo(cx + s * 0.1f, cy + s * 0.8f);
        path.lineTo(cx + s * 0.1f, cy + s * 0.35f);
        path.lineTo(cx - s, cy + s * 0.35f);
        path.close();
        c.drawPath(path, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX();
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                if (x < pad() + knobX - Theme.dpf(10) || x > pad() + knobX + knobW() + Theme.dpf(10)) return false;
                dragging = true;
                touchOffset = x - knobX;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                knobX = Math.max(0, Math.min(maxX(), x - touchOffset));
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                if (knobX >= maxX() * 0.9f && e.getAction() == MotionEvent.ACTION_UP) {
                    knobX = maxX();
                    invalidate();
                    if (listener != null) listener.onUnlock();
                } else {
                    knobX = 0;
                    invalidate();
                }
                return true;
            default:
                return true;
        }
    }

    public void reset() { knobX = 0; invalidate(); }
}
