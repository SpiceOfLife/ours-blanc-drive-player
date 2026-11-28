package app.oursblanc.driveplayer;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

import app.oursblanc.driveplayer.ui.IconButton;
import app.oursblanc.driveplayer.ui.Slider;
import app.oursblanc.driveplayer.ui.Theme;
import app.oursblanc.driveplayer.ui.Ui;

public class NowPlayingActivity extends Activity implements PlayerService.Listener {
    private static final String[] REPEAT = {"Repeat Off", "Repeat All", "Repeat One"};

    private final Handler handler = new Handler();
    private TextView title, folder, status, elapsed, remaining, shuffleButton, repeatButton;
    private IconButton playButton;
    private Slider seek;
    private long lastSeekTouch;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BACKGROUND);
        root.addView(Ui.navBar(this, "Now Playing", "Library", null, null));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Theme.dp(24), Theme.dp(12), Theme.dp(24), Theme.dp(24));
        root.addView(col, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));

        // Artwork placeholder: rounded gradient square with a big note
        IconButton art = new IconButton(this, IconButton.NOTE, 0, 0xCCFFFFFF, null);
        art.setClickable(false);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{Theme.ORANGE, Theme.PINK});
        g.setCornerRadius(Theme.dpf(20));
        Ui.setBg(art, g);
        col.addView(art, new LinearLayout.LayoutParams(Theme.dp(220), Theme.dp(220)));

        title = Ui.text(this, "", 22, Theme.LABEL, true);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, Theme.dp(24), 0, Theme.dp(4));
        col.addView(title, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        folder = Ui.text(this, "", 15, Theme.LABEL2, false);
        folder.setGravity(Gravity.CENTER);
        folder.setSingleLine(true);
        col.addView(folder, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        status = Ui.text(this, "", 12, Theme.ORANGE, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, Theme.dp(6), 0, 0);
        col.addView(status, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        seek = new Slider(this, null, 0, new Slider.OnChange() {
            public void onChange(float v) {
                lastSeekTouch = SystemClock.uptimeMillis();
                handler.removeCallbacks(doSeek);
                handler.postDelayed(doSeek, 250);
            }
        }).tint(Theme.ORANGE);
        col.addView(seek, Ui.margins(Ui.MATCH, Ui.WRAP, 0, 18, 0, 0));
        LinearLayout times = new LinearLayout(this);
        elapsed = Ui.text(this, "0:00", 12, Theme.LABEL2, false);
        remaining = Ui.text(this, "", 12, Theme.LABEL2, false);
        remaining.setGravity(Gravity.RIGHT);
        times.addView(elapsed, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        times.addView(remaining, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        times.setPadding(Theme.dp(12), 0, Theme.dp(12), 0);
        col.addView(times, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        LinearLayout transport = new LinearLayout(this);
        transport.setGravity(Gravity.CENTER);
        IconButton prev = new IconButton(this, IconButton.PREV, 0, Theme.LABEL, cmd(PlayerService.ACTION_PREV));
        playButton = new IconButton(this, IconButton.PLAY, Theme.ORANGE, Theme.LABEL, cmd(PlayerService.ACTION_TOGGLE));
        IconButton next = new IconButton(this, IconButton.NEXT, 0, Theme.LABEL, cmd(PlayerService.ACTION_NEXT));
        transport.addView(prev, new LinearLayout.LayoutParams(Theme.dp(72), Theme.dp(56)));
        transport.addView(playButton, Ui.margins(Theme.dp(96), Theme.dp(64), 18, 0, 18, 0));
        transport.addView(next, new LinearLayout.LayoutParams(Theme.dp(72), Theme.dp(56)));
        col.addView(transport, Ui.margins(Ui.MATCH, Ui.WRAP, 0, 22, 0, 0));

        LinearLayout modes = new LinearLayout(this);
        modes.setGravity(Gravity.CENTER);
        shuffleButton = Ui.plainButton(this, "Shuffle", Theme.LABEL2, new View.OnClickListener() {
            public void onClick(View v) { PlayerService.setShuffle(!Prefs.shuffle()); refreshModes(); }
        });
        shuffleButton.setTextSize(14);
        repeatButton = Ui.plainButton(this, "", Theme.LABEL2, new View.OnClickListener() {
            public void onClick(View v) { Prefs.setRepeat((Prefs.repeat() + 1) % 3); refreshModes(); }
        });
        repeatButton.setTextSize(14);
        modes.addView(shuffleButton, Ui.margins(0, Ui.WRAP, 0, 0, 6, 0));
        ((LinearLayout.LayoutParams) shuffleButton.getLayoutParams()).weight = 1;
        modes.addView(repeatButton, Ui.margins(0, Ui.WRAP, 6, 0, 0, 0));
        ((LinearLayout.LayoutParams) repeatButton.getLayoutParams()).weight = 1;
        col.addView(modes, Ui.margins(Ui.MATCH, Ui.WRAP, 0, 22, 0, 0));

        setContentView(root);
        refreshModes();
    }

    private View.OnClickListener cmd(final String action) {
        return new View.OnClickListener() {
            public void onClick(View v) { PlayerService.command(NowPlayingActivity.this, action); }
        };
    }

    private final Runnable doSeek = new Runnable() {
        public void run() {
            int d = PlayerService.durationMs();
            if (d > 0) PlayerService.seekTo(Math.round(seek.getValue() * d));
        }
    };

    private final Runnable tick = new Runnable() {
        public void run() {
            updateTime();
            handler.postDelayed(this, 500);
        }
    };

    private void refreshModes() {
        boolean sh = Prefs.shuffle();
        shuffleButton.setTextColor(sh ? Theme.ORANGE : Theme.LABEL2);
        int r = Prefs.repeat();
        repeatButton.setText(REPEAT[r]);
        repeatButton.setTextColor(r > 0 ? Theme.ORANGE : Theme.LABEL2);
    }

    private void updateTime() {
        int d = PlayerService.durationMs(), p = PlayerService.positionMs();
        elapsed.setText(fmt(p));
        remaining.setText(d > 0 ? "-" + fmt(Math.max(0, d - p)) : "");
        if (d > 0 && SystemClock.uptimeMillis() - lastSeekTouch > 1200) seek.setValue(p / (float) d);
    }

    @Override
    public void onPlayerChanged() {
        PlayerService.Track t = PlayerService.current();
        if (t == null) { finish(); return; }
        title.setText(t.title());
        folder.setText(PlayerService.folder());
        String st = PlayerService.isPreparing() ? "Loading…" : PlayerService.status();
        status.setText(st);
        playButton.setKind(PlayerService.isPlaying() ? IconButton.PAUSE : IconButton.PLAY);
        updateTime();
    }

    private static String fmt(int ms) {
        int s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    @Override
    protected void onResume() {
        super.onResume();
        PlayerService.addListener(this);
        onPlayerChanged();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        PlayerService.removeListener(this);
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
