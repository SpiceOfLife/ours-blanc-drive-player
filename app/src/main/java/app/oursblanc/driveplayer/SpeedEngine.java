package app.oursblanc.driveplayer;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

/**
 * Variable-speed MP3 playback for Android 2.3, whose MediaPlayer has no speed control:
 * JLayer decodes the MP3 in Java, {@link Wsola} stretches it with the pitch kept, AudioTrack plays it.
 * Works for local files and for the StreamProxy URL (seeks are HTTP Range requests).
 */
final class SpeedEngine implements Runnable {
    private static final String TAG = "SpeedEngine";

    interface Listener {
        void onReady(SpeedEngine e);
        void onComplete(SpeedEngine e);
        void onError(SpeedEngine e, String message);
    }

    static boolean supports(String fileName) {
        return fileName != null && fileName.toLowerCase(java.util.Locale.US).endsWith(".mp3");
    }

    private final String source;
    private final boolean isUrl;
    private final Listener listener;

    private volatile float rate;
    private volatile int seekReq;
    private volatile boolean paused, released;
    private volatile int durationMs;

    // position bookkeeping (written by the decode thread, read by the UI)
    private volatile int baseMs;
    private volatile long headBase;
    private volatile float baseRate;
    private volatile AudioTrack track;
    private volatile int sampleRate = 44100;

    private long totalBytes, dataStart;
    private final Thread thread;
    private final Object lock = new Object();

    SpeedEngine(String source, boolean isUrl, int startMs, float rate, Listener l) {
        this.source = source;
        this.isUrl = isUrl;
        this.rate = rate;
        this.listener = l;
        this.seekReq = Math.max(0, startMs);
        thread = new Thread(this, "speed-engine");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    // ------------------------------------------------------------------ controls (any thread)

    void setRate(float r) { rate = r; }
    float rate() { return rate; }
    void seek(int ms) { seekReq = Math.max(0, ms); }
    int durationMs() { return durationMs; }
    boolean isPlaying() { return !paused && !released; }

    void pause() {
        paused = true;
        AudioTrack t = track;
        if (t != null) try { t.pause(); } catch (IllegalStateException ignored) { }
    }

    void resume() {
        synchronized (lock) { paused = false; lock.notifyAll(); }
        AudioTrack t = track;
        if (t != null) try { t.play(); } catch (IllegalStateException ignored) { }
    }

    void release() {
        released = true;
        synchronized (lock) { lock.notifyAll(); }
        AudioTrack t = track;
        if (t != null) try { t.pause(); t.flush(); } catch (IllegalStateException ignored) { }
    }

    int positionMs() {
        int pending = seekReq;
        if (pending >= 0) return pending;
        AudioTrack t = track;
        long head = 0;
        if (t != null) try { head = t.getPlaybackHeadPosition() & 0xffffffffL; } catch (IllegalStateException ignored) { }
        long ms = baseMs + (long) ((head - headBase) * 1000.0 * baseRate / sampleRate);
        return (int) Math.max(0, durationMs > 0 ? Math.min(durationMs, ms) : ms);
    }

    // ------------------------------------------------------------------ decode thread

    public void run() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        InputStream in = null;
        Bitstream bs = null;
        Decoder dec = new Decoder();
        Wsola wsola = null;
        int channels = 0;
        boolean readySent = false;
        try {
            probe();
            while (!released) {
                int req = seekReq;
                if (req >= 0) {
                    // (re)open the stream at the byte offset for `req` ms
                    if (bs != null) try { bs.close(); } catch (Exception ignored) { }
                    long off = durationMs > 0 ? dataStart + (long) ((totalBytes - dataStart) * (req / (double) durationMs)) : dataStart;
                    in = open(Math.min(off, Math.max(dataStart, totalBytes - 1)));
                    bs = new Bitstream(in);
                    dec = new Decoder();
                    if (wsola != null) wsola.reset();
                    AudioTrack t = track;
                    if (t != null) { try { t.pause(); t.flush(); } catch (IllegalStateException ignored) { } t.release(); track = null; }
                    baseMs = req;
                    seekReq = -1;
                }
                Header h = bs.readFrame();
                if (h == null) {
                    // drain, then report the end
                    AudioTrack t = track;
                    if (t != null) {
                        long end = System.currentTimeMillis() + 4000;
                        while (!released && seekReq < 0 && System.currentTimeMillis() < end && positionMs() < durationMs - 150) Thread.sleep(50);
                    }
                    if (seekReq >= 0) continue;
                    if (!released) listener.onComplete(this);
                    return;
                }
                SampleBuffer sb;
                try {
                    sb = (SampleBuffer) dec.decodeFrame(h, bs);
                } catch (Exception e) {
                    bs.closeFrame();
                    continue; // skip a corrupt frame
                }
                bs.closeFrame();
                if (track == null) {
                    channels = sb.getChannelCount();
                    sampleRate = sb.getSampleFrequency();
                    track = newTrack(sampleRate, channels);
                    wsola = new Wsola(channels, sampleRate);
                    headBase = 0;
                    baseRate = rate;
                    wsola.setRate(rate);
                    if (!paused) track.play();
                    if (!readySent) { readySent = true; listener.onReady(this); }
                }
                // speed change: rebase the clock at the current position
                if (rate != baseRate) {
                    int now = positionMs();
                    baseMs = now;
                    headBase = track.getPlaybackHeadPosition() & 0xffffffffL;
                    baseRate = rate;
                    wsola.setRate(rate);
                }
                wsola.put(sb.getBuffer(), sb.getBufferLength());
                short[] outPcm = wsola.take();
                int off = 0;
                while (off < outPcm.length && !released && seekReq < 0) {
                    synchronized (lock) { while (paused && !released && seekReq < 0) lock.wait(200); }
                    if (released || seekReq >= 0) break;
                    int w = track.write(outPcm, off, outPcm.length - off);
                    if (w <= 0) { Thread.sleep(10); continue; }
                    off += w;
                }
            }
        } catch (Throwable e) {
            Log.w(TAG, "speed engine failed", e);
            if (!released) listener.onError(this, e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            if (bs != null) try { bs.close(); } catch (Exception ignored) { }
            AudioTrack t = track;
            if (t != null) { try { t.stop(); } catch (IllegalStateException ignored) { } t.release(); track = null; }
        }
    }

    @SuppressWarnings("deprecation")
    private static AudioTrack newTrack(int sr, int channels) {
        int cfg = channels == 2 ? AudioFormat.CHANNEL_CONFIGURATION_STEREO : AudioFormat.CHANNEL_CONFIGURATION_MONO;
        int min = AudioTrack.getMinBufferSize(sr, cfg, AudioFormat.ENCODING_PCM_16BIT);
        return new AudioTrack(AudioManager.STREAM_MUSIC, sr, cfg, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(min * 2, sr * channels), AudioTrack.MODE_STREAM);
    }

    /** File size, start of the MP3 data (after an ID3v2 tag) and duration. */
    private void probe() throws Exception {
        InputStream in = open(0);
        try {
            byte[] hd = new byte[10];
            int r = readFully(in, hd);
            dataStart = 0;
            if (r == 10 && hd[0] == 'I' && hd[1] == 'D' && hd[2] == '3') {
                dataStart = 10 + ((hd[6] & 0x7f) << 21 | (hd[7] & 0x7f) << 14 | (hd[8] & 0x7f) << 7 | (hd[9] & 0x7f));
            }
        } finally { in.close(); }
        InputStream s = open(dataStart);
        try {
            Bitstream b = new Bitstream(s);
            Header h = b.readFrame();
            if (h != null) durationMs = (int) h.total_ms((int) Math.min(Integer.MAX_VALUE, totalBytes - dataStart));
            b.close();
        } finally { try { s.close(); } catch (IOException ignored) { } }
    }

    private static int readFully(InputStream in, byte[] b) throws IOException {
        int n = 0;
        while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
        return n;
    }

    private InputStream open(long offset) throws IOException {
        if (!isUrl) {
            File f = new File(source);
            totalBytes = f.length();
            FileInputStream fin = new FileInputStream(f);
            long skipped = 0;
            while (skipped < offset) { long k = fin.skip(offset - skipped); if (k <= 0) break; skipped += k; }
            return new BufferedInputStream(fin, 32 * 1024);
        }
        HttpURLConnection c = (HttpURLConnection) new URL(source).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Range", "bytes=" + offset + "-");
        c.connect();
        String cr = c.getHeaderField("Content-Range");
        if (cr != null && cr.indexOf('/') > 0) {
            try { totalBytes = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (NumberFormatException ignored) { }
        } else if (offset == 0 && c.getContentLength() > 0) {
            totalBytes = c.getContentLength();
        }
        return new BufferedInputStream(c.getInputStream(), 32 * 1024);
    }
}
