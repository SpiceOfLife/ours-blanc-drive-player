package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** HIG-style slider: thin track, tinted fill, white round thumb. Optional label above. */
public class Slider extends View {
    public interface OnChange { void onChange(float value); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float value;
    private int tint = Theme.BLUE;
    private String label;
    private OnChange listener;

    public Slider(Context c, String label, float value, OnChange l) {
        super(c);
        this.label = label;
        this.value = clamp(value);
        this.listener = l;
        paint.setTextSize(Theme.dpf(12));
        paint.setTypeface(Theme.REGULAR);
    }

    public Slider tint(int color) { tint = color; invalidate(); return this; }

    public void setValue(float v) { value = clamp(v); invalidate(); }

    public float getValue() { return value; }

    private static float clamp(float v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }

    @Override
    protected void onMeasure(int w, int h) {
        int height = Theme.dp(label != null ? 50 : 34);
        setMeasuredDimension(getDefaultSize(Theme.dp(160), w), resolveSize(height, h));
    }

    @Override
    protected void onDraw(Canvas c) {
        float pad = Theme.dpf(12);
        float r = Theme.dpf(11);
        float cy = getHeight() - Theme.dpf(17);
        if (label != null) {
            paint.setColor(Theme.LABEL2);
            c.drawText(label, pad - Theme.dpf(2), Theme.dpf(14), paint);
        }
        float left = pad, right = getWidth() - pad;
        float x = left + (right - left) * value;
        float th = Theme.dpf(2);
        paint.setColor(Theme.FILL);
        rect.set(left, cy - th, right, cy + th);
        c.drawRoundRect(rect, th, th, paint);
        paint.setColor(tint);
        rect.set(left, cy - th, x, cy + th);
        c.drawRoundRect(rect, th, th, paint);
        paint.setColor(0x40000000);
        c.drawCircle(x, cy + Theme.dpf(1), r, paint);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(x, cy, r, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                // fall through
            case MotionEvent.ACTION_MOVE: {
                float pad = Theme.dpf(12);
                float v = (e.getX() - pad) / (getWidth() - 2 * pad);
                value = clamp(v);
                invalidate();
                if (listener != null) listener.onChange(value);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                return true;
            default:
                return true;
        }
    }
}
