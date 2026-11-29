package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Handler;
import android.view.MotionEvent;
import android.view.View;

/**
 * iPod classic click wheel. Sliding a finger round the ring scrolls (24 steps per turn,
 * clockwise = down); pressing the ring at MENU / ⏮ / ⏭ / ▶❚❚ or the centre button acts like
 * the real buttons, and holding them gives the long-press actions.
 */
public class ClickWheel extends View {
    public interface Listener {
        void onWheel(int steps);
        void onMenu();
        void onMenuHold();
        void onSelect();
        void onSelectHold();
        void onPlayPause();
        void onPlayHold();
        void onNext();
        void onPrev();
        /** Repeated while ⏭ / ⏮ is held: +1 forward, -1 back. */
        void onSeekHold(int direction);
    }

    private static final float STEP_DEG = 15f;
    private static final int HOLD_MS = 550;
    private static final int NONE = -1, CENTER = 0, MENU = 1, NEXT = 2, PLAY = 3, PREV = 4;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Handler handler = new Handler();
    private Listener listener;

    private int pressed = NONE;
    private boolean onRing, moved, held;
    private float lastAngle, accum, travel;

    public ClickWheel(Context c) {
        super(c);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Theme.MEDIUM);
    }

    public void setListener(Listener l) { listener = l; }

    private float cx() { return getWidth() / 2f; }
    private float cy() { return getHeight() / 2f; }
    /** iPod nano proportions: the wheel uses ~76% of the space it is given. */
    private static final float SIZE = 0.76f, K = 0.82f;
    private float outer() { return (Math.min(getWidth(), getHeight()) / 2f - Theme.dpf(6)) * SIZE; }
    private float inner() { return outer() * 0.37f; }

    @Override
    protected void onDraw(Canvas c) {
        float x = cx(), y = cy(), R = outer(), r = inner();
        // ring
        paint.setShader(new RadialGradient(x, y - R * 0.3f, R * 1.3f, 0xFF3A3A3C, 0xFF1C1C1E, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, R, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Theme.dpf(1));
        paint.setColor(0xFF48484A);
        c.drawCircle(x, y, R, paint);
        paint.setStyle(Paint.Style.FILL);

        if (pressed >= MENU) { // pressed quadrant glow
            paint.setColor(0x22FFFFFF);
            float start = pressed == MENU ? 225 : pressed == NEXT ? 315 : pressed == PLAY ? 45 : 135;
            c.drawArc(new android.graphics.RectF(x - R, y - R, x + R, y + R), start, 90, true, paint);
        }

        // centre button
        paint.setColor(0xFF000000);
        c.drawCircle(x, y, r + Theme.dpf(2), paint);
        paint.setShader(new RadialGradient(x, y - r * 0.4f, r * 1.4f,
                pressed == CENTER ? 0xFF2C2C2E : 0xFF48484A, 0xFF2C2C2E, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, paint);
        paint.setShader(null);

        // labels
        int fg = 0xFFE5E5EA;
        float mid = (R + r) / 2f;
        paint.setColor(fg);
        paint.setTextSize(Theme.dpf(15) * K);
        c.drawText("MENU", x, y - mid + Theme.dpf(5) * K, paint);
        float s = Theme.dpf(9) * K;
        // ⏭ right
        tri(c, x + mid - s * 0.9f, y, s, true);
        tri(c, x + mid, y, s, true);
        c.drawRect(x + mid + s * 0.85f, y - s / 2, x + mid + s * 0.85f + Theme.dpf(2.2f) * K, y + s / 2, paint);
        // ⏮ left
        tri(c, x - mid + s * 0.9f, y, s, false);
        tri(c, x - mid, y, s, false);
        c.drawRect(x - mid - s * 0.85f - Theme.dpf(2.2f) * K, y - s / 2, x - mid - s * 0.85f, y + s / 2, paint);
        // ▶❚❚ bottom
        float by = y + mid;
        tri(c, x - s * 1.1f, by, s, true);
        c.drawRect(x + s * 0.15f, by - s / 2, x + s * 0.15f + Theme.dpf(2.6f) * K, by + s / 2, paint);
        c.drawRect(x + s * 0.6f, by - s / 2, x + s * 0.6f + Theme.dpf(2.6f) * K, by + s / 2, paint);
    }

    private void tri(Canvas c, float bx, float cy, float s, boolean right) {
        path.reset();
        float h = s * 0.85f;
        if (right) { path.moveTo(bx - h / 2, cy - s / 2); path.lineTo(bx + h / 2, cy); path.lineTo(bx - h / 2, cy + s / 2); }
        else { path.moveTo(bx + h / 2, cy - s / 2); path.lineTo(bx - h / 2, cy); path.lineTo(bx + h / 2, cy + s / 2); }
        path.close();
        c.drawPath(path, paint);
    }

    // ------------------------------------------------------------------ touch

    private float angleOf(float px, float py) {
        return (float) Math.toDegrees(Math.atan2(py - cy(), px - cx()));
    }

    private int regionOf(float angle) {
        float a = (angle + 360) % 360; // 0 = right, 90 = bottom (screen coords)
        if (a >= 225 && a < 315) return MENU;
        if (a >= 315 || a < 45) return NEXT;
        if (a >= 45 && a < 135) return PLAY;
        return PREV;
    }

    private final Runnable holdTimer = new Runnable() {
        public void run() {
            if (listener == null || moved) return;
            held = true;
            switch (pressed) {
                case CENTER: listener.onSelectHold(); break;
                case PLAY: listener.onPlayHold(); break;
                case MENU: listener.onMenuHold(); break;
                case NEXT: listener.onSeekHold(1); handler.postDelayed(seekRepeat, 250); break;
                case PREV: listener.onSeekHold(-1); handler.postDelayed(seekRepeat, 250); break;
                default: break;
            }
        }
    };

    private final Runnable seekRepeat = new Runnable() {
        public void run() {
            if (listener == null || !held) return;
            if (pressed == NEXT) listener.onSeekHold(1);
            else if (pressed == PREV) listener.onSeekHold(-1);
            else return;
            handler.postDelayed(this, 250);
        }
    };

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float px = e.getX(), py = e.getY();
        float dist = (float) Math.hypot(px - cx(), py - cy());
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN: {
                if (dist > outer() + Theme.dpf(16)) return false;
                moved = false;
                held = false;
                accum = 0;
                travel = 0;
                onRing = dist > inner();
                lastAngle = angleOf(px, py);
                pressed = onRing ? regionOf(lastAngle) : CENTER;
                handler.postDelayed(holdTimer, HOLD_MS);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!onRing) return true;
                float a = angleOf(px, py);
                float d = a - lastAngle;
                if (d > 180) d -= 360;
                if (d < -180) d += 360;
                lastAngle = a;
                if (dist < inner() * 0.6f) return true; // too close to the centre to read an angle
                accum += d;
                travel += Math.abs(d);
                if (!moved && travel > 9f) {
                    moved = true;
                    handler.removeCallbacks(holdTimer);
                    pressed = NONE;
                    invalidate();
                }
                int steps = 0;
                while (accum >= STEP_DEG) { steps++; accum -= STEP_DEG; }
                while (accum <= -STEP_DEG) { steps--; accum += STEP_DEG; }
                if (steps != 0 && listener != null) listener.onWheel(steps);
                return true;
            }
            case MotionEvent.ACTION_UP: {
                handler.removeCallbacks(holdTimer);
                handler.removeCallbacks(seekRepeat);
                int p = pressed;
                pressed = NONE;
                invalidate();
                if (listener == null || moved || held) { held = false; return true; }
                switch (p) {
                    case CENTER: listener.onSelect(); break;
                    case MENU: listener.onMenu(); break;
                    case NEXT: listener.onNext(); break;
                    case PREV: listener.onPrev(); break;
                    case PLAY: listener.onPlayPause(); break;
                    default: break;
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(holdTimer);
                handler.removeCallbacks(seekRepeat);
                pressed = NONE;
                held = false;
                invalidate();
                return true;
            default:
                return true;
        }
    }
}
