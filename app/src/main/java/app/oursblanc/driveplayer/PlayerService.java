package app.oursblanc.driveplayer;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/** Background playback: queue, MediaPlayer, audio focus, headset buttons, notification. */
public class PlayerService extends Service implements MediaPlayer.OnPreparedListener,
        MediaPlayer.OnCompletionListener, MediaPlayer.OnErrorListener, AudioManager.OnAudioFocusChangeListener {

    private static final String TAG = "ObPlayer";
    public static final String ACTION_TOGGLE = "app.oursblanc.driveplayer.TOGGLE";
    public static final String ACTION_NEXT = "app.oursblanc.driveplayer.NEXT";
    public static final String ACTION_PREV = "app.oursblanc.driveplayer.PREV";
    public static final String ACTION_STOP = "app.oursblanc.driveplayer.STOP";
    private static final int NOTIFICATION_ID = 1;

    public interface Listener { void onPlayerChanged(); }

    public static final class Track {
        public final String id, name, artist, album, albumKey;
        private final String title;

        public Track(String id, String name) { this(id, name, null, null, null, null); }

        public Track(String id, String name, String title, String artist, String album, String albumKey) {
            this.id = id; this.name = name; this.title = title;
            this.artist = artist; this.album = album; this.albumKey = albumKey;
        }

        public String title() {
            if (title != null && title.length() > 0) return title;
            int dot = name.lastIndexOf('.');
            return dot > 0 ? name.substring(0, dot) : name;
        }
    }

    // ------------------------------------------------------------------ static state shared with the UI

    private static PlayerService running;
    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private static final List<Track> queue = new ArrayList<Track>();
    private static final List<Integer> order = new ArrayList<Integer>();
    private static int position = -1;      // index into order
    private static String folderName = "";
    private static String status = "";

    public static void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public static void removeListener(Listener l) { listeners.remove(l); }

    public static synchronized Track current() {
        return position >= 0 && position < order.size() ? queue.get(order.get(position)) : null;
    }

    public static String folder() { return folderName; }

    /** 1-based position in the queue and its length, for "3 of 12". */
    public static synchronized int queueIndex() { return position + 1; }
    public static synchronized int queueSize() { return order.size(); }
    public static String status() { return status; }
    public static boolean isPlaying() { return running != null && running.playing; }
    public static boolean isPreparing() { return running != null && running.preparing; }
    public static int positionMs() { return running == null ? 0 : running.safePosition(); }
    public static int durationMs() { return running == null ? 0 : running.duration; }

    /** Replace the queue with a folder's tracks and start at {@code start}. */
    public static void playQueue(Context c, List<Track> tracks, int start, String folder) {
        synchronized (PlayerService.class) {
            queue.clear();
            queue.addAll(tracks);
            folderName = folder;
            buildOrder(start);
            position = 0;
        }
        c.startService(new Intent(c, PlayerService.class).setAction("play"));
    }

    public static void command(Context c, String action) {
        c.startService(new Intent(c, PlayerService.class).setAction(action));
    }

    public static void seekTo(int ms) { if (running != null) running.seek(ms); }

    // ------------------------------------------------------------------ ear-copy tools: speed + A-B repeat

    private static float speed = 1f;
    private static int loopA = -1, loopB = -1;

    public static float speed() { return speed; }
    public static int loopA() { return loopA; }
    public static int loopB() { return loopB; }

    /** 0.5 … 1.5, pitch kept. MP3 only (Android 2.3 has no built-in speed control). */
    public static void setSpeed(float r) {
        speed = Math.round(Math.max(0.5f, Math.min(1.5f, r)) * 20) / 20f;
        if (running != null) running.applySpeed();
    }

    public static void setA() {
        if (running == null || current() == null) return;
        loopA = running.safePosition();
        if (loopB >= 0 && loopB <= loopA + 200) loopB = -1;
        running.notifyListeners();
    }

    public static void setB() {
        if (running == null || current() == null) return;
        int a = Math.max(0, loopA), pos = running.safePosition();
        if (pos <= a + 200) return;
        loopA = a;
        loopB = pos;
        running.seek(a);
        running.armLoop();
    }

    /** Fine-tune B (or A while only A is set) by 0.1 s per step. */
    public static void nudgeLoop(int steps) {
        if (running == null) return;
        if (loopB >= 0) loopB = Math.max(loopA + 200, Math.min(running.duration > 0 ? running.duration : Integer.MAX_VALUE, loopB + steps * 100));
        else if (loopA >= 0) { loopA = Math.max(0, loopA + steps * 100); running.seek(loopA); }
        running.notifyListeners();
    }

    public static void clearLoop() {
        loopA = -1; loopB = -1;
        if (running != null) running.notifyListeners();
    }

    public static void setShuffle(boolean on) {
        Prefs.setShuffle(on);
        synchronized (PlayerService.class) {
            Track cur = current();
            int curIdx = cur == null ? 0 : queue.indexOf(cur);
            buildOrder(curIdx);
            position = 0;
        }
        notifyListeners();
    }

    private static void buildOrder(int start) {
        order.clear();
        for (int i = 0; i < queue.size(); i++) order.add(i);
        if (Prefs.shuffle() && !order.isEmpty()) {
            order.remove(Integer.valueOf(start));
            Collections.shuffle(order, new Random());
            order.add(0, start);
        } else if (!order.isEmpty()) {
            // rotate so that 'start' comes first but the rest keeps folder order
            List<Integer> r = new ArrayList<Integer>(order.subList(start, order.size()));
            r.addAll(order.subList(0, start));
            order.clear();
            order.addAll(r);
        }
    }

    private static void notifyListeners() {
        final PlayerService s = running;
        if (s == null) { for (Listener l : listeners) l.onPlayerChanged(); return; }
        s.handler.post(new Runnable() { public void run() { for (Listener l : listeners) l.onPlayerChanged(); } });
    }

    // ------------------------------------------------------------------ service

    private final Handler handler = new Handler();
    private MediaPlayer player;
    private SpeedEngine engine;
    private String source;
    private boolean sourceIsUrl;
    private AudioManager audio;
    private WifiManager.WifiLock wifiLock;
    private boolean playing, preparing, pausedByFocus, foreground;
    private int skipped;
    private int duration;
    private BroadcastReceiver noisy, screenOff;

    @Override
    public void onCreate() {
        super.onCreate();
        running = this;
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        audio.registerMediaButtonEventReceiver(new ComponentName(this, MediaButtonReceiver.class));
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wm != null) {
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL, "ob-player");
            wifiLock.setReferenceCounted(false);
        }
        noisy = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) { if (playing) pause(); }
        };
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        // Lock-screen controls: show our controller over the keyguard when the screen goes off
        screenOff = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                if (Prefs.lockScreen() && current() != null && (playing || preparing || player != null)) {
                    startActivity(new Intent(PlayerService.this, LockScreenActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
                }
            }
        };
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if ("play".equals(a)) startCurrent();
        else if (ACTION_TOGGLE.equals(a)) toggle();
        else if (ACTION_NEXT.equals(a)) next(true);
        else if (ACTION_PREV.equals(a)) previous();
        else if (ACTION_STOP.equals(a)) stopAll();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return new Binder(); }

    @Override
    public void onDestroy() {
        releasePlayer();
        unregisterReceiver(noisy);
        unregisterReceiver(screenOff);
        audio.unregisterMediaButtonEventReceiver(new ComponentName(this, MediaButtonReceiver.class));
        audio.abandonAudioFocus(this);
        running = null;
        notifyListeners();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ playback

    private void startCurrent() {
        final Track t = current();
        if (t == null) { stopAll(); return; }
        releasePlayer();
        if (audio.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            status = "Audio is busy";
            notifyListeners();
            return;
        }
        File local = Downloads.localFile(t.id);
        loopA = -1; loopB = -1;
        if (local != null) {
            source = local.getAbsolutePath();
            if (local.getPath().startsWith(AudioCache.dir().getPath())) AudioCache.touch(t.id);
            skipped = 0;
        } else {
            boolean blocked = !Net.online() || (Prefs.wifiOnly() && !onWifi());
            if (blocked) {
                status = Net.online() ? "Not downloaded \u2014 Wi-Fi only is on" : "Not downloaded \u2014 offline";
                notifyListeners();
                if (++skipped < order.size()) next(false); else { skipped = 0; stopAll(); }
                return;
            }
            skipped = 0;
            source = StreamProxy.get().url(t.id, t.name);
            if (wifiLock != null) wifiLock.acquire();
        }
        sourceIsUrl = local == null;
        if (speed != 1f && SpeedEngine.supports(t.name)) {
            startEngine(0, true);
            goForeground(t);
            notifyListeners();
            return;
        }
        player = new MediaPlayer();
        player.setAudioStreamType(AudioManager.STREAM_MUSIC);
        player.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
        player.setOnPreparedListener(this);
        player.setOnCompletionListener(this);
        player.setOnErrorListener(this);
        try {
            player.setDataSource(source);
            preparing = true;
            duration = 0;
            status = local != null ? "" : "Streaming\u2026";
            player.prepareAsync();
        } catch (Exception e) {
            Log.w(TAG, "setDataSource failed", e);
            status = "Can't play " + t.name;
            preparing = false;
        }
        goForeground(t);
        notifyListeners();
    }

    @Override
    public void onPrepared(MediaPlayer mp) {
        preparing = false;
        duration = Math.max(0, mp.getDuration());
        mp.start();
        playing = true;
        status = "";
        if (LibraryDb.get() != null && current() != null) {
            final String playedId = current().id;
            new Thread(new Runnable() { public void run() { LibraryDb.get().markPlayed(playedId); } }).start();
        }
        goForeground(current());
        notifyListeners();
    }

    @Override
    public void onCompletion(MediaPlayer mp) {
        playing = false;
        if (Prefs.repeat() == 2) { startCurrent(); return; }
        next(false);
    }

    @Override
    public boolean onError(MediaPlayer mp, int what, int extra) {
        Log.w(TAG, "MediaPlayer error " + what + "/" + extra);
        Track t = current();
        status = "Couldn't play " + (t == null ? "" : t.title()) + " (" + what + ")";
        playing = false;
        preparing = false;
        notifyListeners();
        handler.postDelayed(new Runnable() { public void run() { next(false); } }, 1500);
        return true;
    }

    private void toggle() {
        if (player == null && engine == null) { startCurrent(); return; }
        if (playing) pause(); else resume();
    }

    private void pause() {
        if (engine != null && playing) {
            engine.pause();
            playing = false;
            goForeground(current());
            notifyListeners();
            return;
        }
        if (player != null && playing) {
            player.pause();
            playing = false;
            goForeground(current());
            notifyListeners();
        }
    }

    private void resume() {
        if ((player == null && engine == null) || preparing) return;
        if (audio.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
        if (engine != null) engine.resume(); else player.start();
        playing = true;
        if (loopB >= 0) armLoop();
        goForeground(current());
        notifyListeners();
    }

    private void next(boolean user) {
        synchronized (PlayerService.class) {
            if (order.isEmpty()) { stopAll(); return; }
            if (position + 1 < order.size()) position++;
            else if (Prefs.repeat() >= 1 || user) position = 0;
            else { stopAll(); return; }
        }
        startCurrent();
    }

    private void previous() {
        if ((player != null || engine != null) && safePosition() > 3000) { seek(0); return; }
        synchronized (PlayerService.class) {
            if (order.isEmpty()) return;
            position = position > 0 ? position - 1 : order.size() - 1;
        }
        startCurrent();
    }

    private void seek(int ms) {
        if (engine != null) { engine.seek(ms); notifyListeners(); return; }
        if (player != null && !preparing) {
            try { player.seekTo(ms); } catch (IllegalStateException ignored) { }
            notifyListeners();
        }
    }

    private int safePosition() {
        if (engine != null) return preparing ? 0 : engine.positionMs();
        try { return player == null || preparing ? 0 : player.getCurrentPosition(); }
        catch (IllegalStateException e) { return 0; }
    }

    private void startEngine(int startMs, boolean autoplay) {
        preparing = true;
        duration = 0;
        status = sourceIsUrl ? "Streaming\u2026" : "";
        final boolean play = autoplay;
        engine = new SpeedEngine(source, sourceIsUrl, startMs, speed, new SpeedEngine.Listener() {
            public void onReady(final SpeedEngine e) {
                handler.post(new Runnable() { public void run() {
                    if (e != engine) return;
                    preparing = false;
                    duration = e.durationMs();
                    status = "";
                    if (play) { playing = true; } else { e.pause(); playing = false; }
                    goForeground(current());
                    notifyListeners();
                } });
            }
            public void onComplete(final SpeedEngine e) {
                handler.post(new Runnable() { public void run() { if (e == engine) onCompletion(null); } });
            }
            public void onError(final SpeedEngine e, final String msg) {
                handler.post(new Runnable() { public void run() {
                    if (e != engine) return;
                    status = "Speed control can't play this file";
                    speed = 1f;
                    int pos = e.positionMs();
                    releasePlayer();
                    startCurrent();
                    if (pos > 0) handler.postDelayed(new Runnable() { public void run() { seek(pos); } }, 800);
                } });
            }
        });
        if (!play) engine.pause();
    }

    /** Switches to the speed engine when needed (keeps position and play state). */
    private void applySpeed() {
        Track t = current();
        if (engine != null) { engine.setRate(speed); notifyListeners(); return; }
        if (player == null || t == null || speed == 1f) { notifyListeners(); return; }
        if (!SpeedEngine.supports(t.name)) {
            status = "Speed works with MP3 files";
            notifyListeners();
            return;
        }
        int pos = safePosition();
        boolean wasPlaying = playing;
        releasePlayer();
        startEngine(pos, wasPlaying);
        notifyListeners();
    }

    private final Runnable loopCheck = new Runnable() {
        public void run() {
            if (loopA >= 0 && loopB > loopA && (player != null || engine != null) && playing && !preparing) {
                if (safePosition() >= loopB) seek(loopA);
                handler.postDelayed(this, 40);
            }
        }
    };

    private void armLoop() {
        handler.removeCallbacks(loopCheck);
        handler.post(loopCheck);
        notifyListeners();
    }

    private void stopAll() {
        releasePlayer();
        playing = false;
        status = "";
        stopForegroundCompat();
        notifyListeners();
        stopSelf();
    }

    private void releasePlayer() {
        if (engine != null) { engine.release(); engine = null; }
        if (player != null) {
            try { player.reset(); } catch (IllegalStateException ignored) { }
            player.release();
            player = null;
        }
        playing = false;
        preparing = false;
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
    }

    @Override
    public void onAudioFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            pause();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            if (playing) { pausedByFocus = true; pause(); }
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (pausedByFocus) { pausedByFocus = false; resume(); }
        }
    }

    private boolean onWifi() {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        android.net.NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected() && ni.getType() == android.net.ConnectivityManager.TYPE_WIFI;
    }

    // ------------------------------------------------------------------ notification (2.3-compatible)

    @SuppressWarnings("deprecation")
    private void goForeground(Track t) {
        if (t == null) return;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, IPodActivity.class).putExtra("nowPlaying", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 0);
        String title = t.title();
        String text = (t.artist != null ? t.artist : folderName) + (playing ? "" : (preparing ? " \u00B7 Loading" : " \u00B7 Paused"));
        Notification n;
        if (Build.VERSION.SDK_INT >= 11) {
            n = new Notification.Builder(this)
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setContentIntent(open)
                    .setOngoing(true)
                    .getNotification();
        } else {
            n = new Notification(android.R.drawable.ic_media_play, null, System.currentTimeMillis());
            n.flags |= Notification.FLAG_ONGOING_EVENT;
            try {
                // setLatestEventInfo no longer exists in the SDK we compile against, but it does on 2.3.
                Method m = Notification.class.getMethod("setLatestEventInfo",
                        Context.class, CharSequence.class, CharSequence.class, PendingIntent.class);
                m.invoke(n, this, title, text, open);
            } catch (Exception e) {
                n.contentIntent = open;
            }
        }
        startForeground(NOTIFICATION_ID, n);
        foreground = true;
    }

    private void stopForegroundCompat() {
        if (foreground) { stopForeground(true); foreground = false; }
    }
}
