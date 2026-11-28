package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** HIG switch: green capsule when on. */
public class Toggle extends View {
    public interface OnToggle { void onToggle(boolean on); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private boolean on;
    private final OnToggle listener;

    public Toggle(Context c, boolean on, OnToggle l) {
        super(c);
        this.on = on;
        this.listener = l;
        setClickable(true);
        setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                setOn(!Toggle.this.on);
                if (listener != null) listener.onToggle(Toggle.this.on);
            }
        });
    }

    public void setOn(boolean v) { on = v; invalidate(); }

    public boolean isOn() { return on; }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Theme.dp(51), Theme.dp(31));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), r = h / 2f;
        paint.setColor(on ? Theme.GREEN : Theme.FILL);
        rect.set(0, 0, w, h);
        c.drawRoundRect(rect, r, r, paint);
        float knob = r - Theme.dpf(2);
        float cx = on ? w - r : r;
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(cx, r, knob, paint);
    }
}
