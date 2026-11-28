package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** HIG segmented control. */
public class Segmented extends View {
    public interface OnSelect { void onSelect(int index); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final String[] items;
    private int selected;
    private final OnSelect listener;

    public Segmented(Context c, String[] items, int selected, OnSelect l) {
        super(c);
        this.items = items;
        this.selected = selected;
        this.listener = l;
        paint.setTextSize(Theme.dpf(13));
        paint.setTextAlign(Paint.Align.CENTER);
    }

    public void setSelected(int i) { selected = i; invalidate(); }

    public int getSelectedIndex() { return selected; }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(getDefaultSize(Theme.dp(60) * items.length, w), Theme.dp(32));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), r = Theme.dpf(8);
        paint.setColor(Theme.ELEVATED);
        rect.set(0, 0, w, h);
        c.drawRoundRect(rect, r, r, paint);
        float seg = w / items.length;
        float inset = Theme.dpf(2);
        if (selected >= 0) {
            paint.setColor(0xFF636366);
            rect.set(seg * selected + inset, inset, seg * (selected + 1) - inset, h - inset);
            c.drawRoundRect(rect, r - inset, r - inset, paint);
        }
        Paint.FontMetrics fm = paint.getFontMetrics();
        float ty = h / 2f - (fm.ascent + fm.descent) / 2f;
        for (int i = 0; i < items.length; i++) {
            if (i > 0 && i != selected && i - 1 != selected) {
                paint.setColor(Theme.FILL);
                c.drawRect(seg * i - 0.5f, h * 0.25f, seg * i + 0.5f, h * 0.75f, paint);
            }
            paint.setColor(Theme.LABEL);
            paint.setTypeface(i == selected ? Theme.MEDIUM : Theme.REGULAR);
            c.drawText(items[i], seg * i + seg / 2f, ty, paint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            int i = (int) (e.getX() / (getWidth() / (float) items.length));
            if (i >= 0 && i < items.length) {
                selected = i;
                invalidate();
                if (listener != null) listener.onSelect(i);
            }
        }
        return true;
    }
}
