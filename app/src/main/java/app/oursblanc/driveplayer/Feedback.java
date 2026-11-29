package app.oursblanc.driveplayer;

import android.content.Context;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Vibrator;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** The click-wheel "tick": a tiny synthesized click (SoundPool) plus an optional short vibration. */
public final class Feedback {
    private static SoundPool pool;
    private static int tickId;
    private static Vibrator vibrator;
    private static long lastTick;

    private Feedback() {}

    public static void init(Context c) {
        if (pool != null) return;
        vibrator = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        pool = new SoundPool(2, AudioManager.STREAM_SYSTEM, 0);
        try {
            File f = new File(c.getCacheDir(), "tick.wav");
            if (!f.isFile()) writeTick(f);
            tickId = pool.load(f.getAbsolutePath(), 1);
        } catch (IOException ignored) { }
    }

    public static void tick() {
        long now = System.currentTimeMillis();
        if (now - lastTick < 25) return; // don't machine-gun when spinning fast
        lastTick = now;
        if (Prefs.clicker() && tickId != 0) pool.play(tickId, 0.35f, 0.35f, 1, 0, 1f);
        if (Prefs.haptics() && vibrator != null) vibrator.vibrate(6);
    }

    public static void press() {
        if (Prefs.haptics() && vibrator != null) vibrator.vibrate(14);
    }

    /** 6 ms decaying 3 kHz click, 16-bit mono 22050 Hz WAV. */
    private static void writeTick(File f) throws IOException {
        int sr = 22050, n = sr * 6 / 1000;
        byte[] pcm = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            double env = Math.exp(-i / (n / 5.0));
            double s = Math.sin(2 * Math.PI * 3000 * i / sr) * env + (Math.random() * 2 - 1) * 0.25 * env;
            short v = (short) Math.max(-32767, Math.min(32767, s * 22000));
            pcm[2 * i] = (byte) (v & 0xFF);
            pcm[2 * i + 1] = (byte) ((v >> 8) & 0xFF);
        }
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(new byte[]{'R', 'I', 'F', 'F'});
            le32(o, 36 + pcm.length);
            o.write(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
            le32(o, 16); le16(o, 1); le16(o, 1); le32(o, sr); le32(o, sr * 2); le16(o, 2); le16(o, 16);
            o.write(new byte[]{'d', 'a', 't', 'a'});
            le32(o, pcm.length);
            o.write(pcm);
        } finally { o.close(); }
    }

    private static void le32(FileOutputStream o, int v) throws IOException {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF); o.write((v >> 16) & 0xFF); o.write((v >> 24) & 0xFF);
    }

    private static void le16(FileOutputStream o, int v) throws IOException {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF);
    }
}
