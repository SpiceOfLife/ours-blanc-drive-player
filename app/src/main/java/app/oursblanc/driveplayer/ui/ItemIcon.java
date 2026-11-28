package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Folder / note glyph for list rows; a green dot marks tracks saved offline. */
public class ItemIcon extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private boolean folder, offline, playing;

    public ItemIcon(Context c) { super(c); }

    public void set(boolean folder, boolean offline, boolean playing) {
        this.folder = folder;
        this.offline = offline;
        this.playing = playing;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Theme.dp(34), Theme.dp(34));
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = getWidth(), u = s / 10f;
        if (folder) {
            paint.setColor(Theme.BLUE);
            rect.set(u, 2.4f * u, 4.6f * u, 4f * u);
            c.drawRoundRect(rect, u * 0.6f, u * 0.6f, paint);
            rect.set(u, 3.2f * u, 9f * u, 8.2f * u);
            c.drawRoundRect(rect, u * 0.8f, u * 0.8f, paint);
            return;
        }
        paint.setColor(playing ? Theme.GREEN : Theme.ORANGE);
        rect.set(0.6f * u, 0.6f * u, 9.4f * u, 9.4f * u);
        c.drawRoundRect(rect, 2f * u, 2f * u, paint);
        paint.setColor(0xFFFFFFFF);
        if (playing) { // speaker-ish bars
            for (int i = 0; i < 3; i++) {
                float x = (3.2f + i * 1.8f) * u, hgt = (i == 1 ? 4.4f : 2.8f) * u;
                rect.set(x - 0.5f * u, 5f * u - hgt / 2, x + 0.5f * u, 5f * u + hgt / 2);
                c.drawRoundRect(rect, 0.5f * u, 0.5f * u, paint);
            }
        } else { // eighth note
            c.drawCircle(4f * u, 6.8f * u, 1.3f * u, paint);
            rect.set(4.75f * u, 2.6f * u, 5.35f * u, 6.9f * u);
            c.drawRect(rect, paint);
            path.reset();
            path.moveTo(5.35f * u, 2.6f * u);
            path.lineTo(7.2f * u, 3.6f * u);
            path.lineTo(7.2f * u, 4.6f * u);
            path.lineTo(5.35f * u, 3.7f * u);
            path.close();
            c.drawPath(path, paint);
        }
        if (offline) {
            paint.setColor(Theme.BACKGROUND);
            c.drawCircle(8.7f * u, 8.7f * u, 1.6f * u, paint);
            paint.setColor(Theme.GREEN);
            c.drawCircle(8.7f * u, 8.7f * u, 1.15f * u, paint);
        }
    }
}
