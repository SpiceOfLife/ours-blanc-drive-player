package app.oursblanc.driveplayer;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import app.oursblanc.driveplayer.ui.IconButton;
import app.oursblanc.driveplayer.ui.SlideToUnlock;
import app.oursblanc.driveplayer.ui.Theme;
import app.oursblanc.driveplayer.ui.Ui;

/**
 * Playback controls shown on top of the lock screen. Android 2.3 has no lock-screen media API
 * (that came in 4.0), so — like the music players of that time — PlayerService opens this
 * activity when the screen turns off during playback. "slide to unlock" dismisses it and hands
 * over to the system lock (PIN/pattern stays in force).
 */
public class LockScreenActivity extends Activity implements PlayerService.Listener {
    private final Handler handler = new Handler();
    private TextView time, date, title, artist, elapsed, remaining;
    private ImageView art;
    private View progressFill;
    private FrameLayout progressTrack;
    private IconButton play;
    private SlideToUnlock slider;
    private String shownArt;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF000000);
        root.setPadding(Theme.dp(24), Theme.dp(18), Theme.dp(24), Theme.dp(22));

        time = Ui.text(this, "", 64, Theme.LABEL, false);
        time.setTypeface(Theme.LIGHT);
        time.setGravity(Gravity.CENTER);
        root.addView(time, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        date = Ui.text(this, "", 15, Theme.LABEL2, false);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, Theme.dp(4), 0, Theme.dp(14));
        root.addView(date, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(art, new LinearLayout.LayoutParams(Theme.dp(200), Theme.dp(200)));

        title = Ui.text(this, "", 19, Theme.LABEL, true);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, Theme.dp(14), 0, Theme.dp(4));
        root.addView(title, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        artist = Ui.text(this, "", 14, Theme.LABEL2, false);
        artist.setGravity(Gravity.CENTER);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(artist, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        // progress
        LinearLayout prog = new LinearLayout(this);
        prog.setGravity(Gravity.CENTER_VERTICAL);
        elapsed = Ui.text(this, "0:00", 11, Theme.LABEL2, false);
        remaining = Ui.text(this, "", 11, Theme.LABEL2, false);
        progressTrack = new FrameLayout(this);
        Ui.setBg(progressTrack, Ui.rounded(0xFF3A3A3C, 2));
        progressFill = new View(this);
        Ui.setBg(progressFill, Ui.rounded(Theme.LABEL, 2));
        progressTrack.addView(progressFill, new FrameLayout.LayoutParams(0, Ui.MATCH));
        prog.addView(elapsed, new LinearLayout.LayoutParams(Theme.dp(40), Ui.WRAP));
        prog.addView(progressTrack, new LinearLayout.LayoutParams(0, Theme.dp(4), 1f));
        remaining.setGravity(Gravity.RIGHT);
        prog.addView(remaining, new LinearLayout.LayoutParams(Theme.dp(44), Ui.WRAP));
        root.addView(prog, Ui.margins(Ui.MATCH, Ui.WRAP, 0, 14, 0, 0));

        // transport
        LinearLayout tr = new LinearLayout(this);
        tr.setGravity(Gravity.CENTER);
        IconButton prev = new IconButton(this, IconButton.PREV, 0, Theme.LABEL, cmd(PlayerService.ACTION_PREV));
        play = new IconButton(this, IconButton.PLAY, 0, Theme.LABEL, cmd(PlayerService.ACTION_TOGGLE));
        IconButton next = new IconButton(this, IconButton.NEXT, 0, Theme.LABEL, cmd(PlayerService.ACTION_NEXT));
        tr.addView(prev, new LinearLayout.LayoutParams(Theme.dp(80), Theme.dp(64)));
        tr.addView(play, Ui.margins(Theme.dp(96), Theme.dp(72), 16, 0, 16, 0));
        tr.addView(next, new LinearLayout.LayoutParams(Theme.dp(80), Theme.dp(64)));
        root.addView(tr, Ui.margins(Ui.MATCH, Ui.WRAP, 0, 6, 0, 0));

        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));

        slider = new SlideToUnlock(this, new SlideToUnlock.OnUnlock() {
            public void onUnlock() { unlock(); }
        });
        root.addView(slider, new LinearLayout.LayoutParams(Ui.MATCH, Theme.dp(64)));
        setContentView(root);
    }

    private View.OnClickListener cmd(final String action) {
        return new View.OnClickListener() {
            public void onClick(View v) {
                Feedback.press();
                PlayerService.command(LockScreenActivity.this, action);
            }
        };
    }

    private void unlock() {
        // Dismisses an insecure keyguard; a PIN/pattern lock asks for itself next.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        handler.postDelayed(new Runnable() { public void run() { finish(); } }, 60);
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            update();
            handler.postDelayed(this, 1000);
        }
    };

    private void update() {
        Date now = new Date();
        time.setText(new SimpleDateFormat("H:mm", Locale.US).format(now));
        date.setText(new SimpleDateFormat("EEEE, MMMM d", Locale.US).format(now));
        PlayerService.Track t = PlayerService.current();
        if (t == null) { finish(); return; }
        title.setText(t.title());
        artist.setText(t.artist != null ? t.artist + (t.album != null ? " — " + t.album : "") : PlayerService.folder());
        play.setKind(PlayerService.isPlaying() ? IconButton.PAUSE : IconButton.PLAY);
        String key = t.albumKey == null ? "" : t.albumKey;
        if (!key.equals(shownArt) || art.getDrawable() == null) {
            Bitmap bmp = t.albumKey != null ? Art.load(t.albumKey, Theme.dp(200)) : null;
            if (bmp != null) {
                art.setImageBitmap(bmp);
                Ui.setBg(art, null);
                shownArt = key;
            } else {
                art.setImageDrawable(null);
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{Theme.ORANGE, Theme.PINK});
                g.setCornerRadius(Theme.dpf(10));
                Ui.setBg(art, g);
            }
        }
        int d = PlayerService.durationMs(), p = PlayerService.positionMs();
        elapsed.setText(fmt(p));
        remaining.setText(d > 0 ? "-" + fmt(Math.max(0, d - p)) : "");
        int w = progressTrack.getWidth();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) progressFill.getLayoutParams();
        lp.width = d > 0 ? Math.round(w * Math.min(1f, p / (float) d)) : 0;
        progressFill.setLayoutParams(lp);
    }

    private static String fmt(int ms) {
        int s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    @Override
    public void onPlayerChanged() { update(); }

    @Override
    protected void onResume() {
        super.onResume();
        PlayerService.addListener(this);
        slider.reset();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        PlayerService.removeListener(this);
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SEARCH) {
            return true; // a lock screen ignores these
        }
        return super.onKeyDown(keyCode, e);
    }
}
