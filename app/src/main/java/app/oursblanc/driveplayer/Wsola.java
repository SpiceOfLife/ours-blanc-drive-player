package app.oursblanc.driveplayer;

/**
 * Pitch-preserving time stretch (WSOLA: waveform-similarity overlap-add).
 *
 * Input PCM goes in with {@link #put}; {@link #take} returns stretched PCM. Every hop (23 ms at 44.1 kHz) a
 * 46 ms Hann-windowed segment is taken from around the nominal input position, nudged by up to ±6 ms to the
 * spot that best continues the previous segment's waveform, and overlap-added to the output. rate 0.5 = half
 * speed. Cheap enough for a 1 GHz single-core phone: the similarity search uses a decimated mono signal.
 */
final class Wsola {
    private final int ch, hs, n, search;
    private final float[] win;
    private float rate = 1f;

    private float[] buf = new float[0];   // interleaved input frames
    private int frames;                    // valid frames in buf
    private double readPos;                // nominal start of the next segment (frames, relative to buf)
    private int prevStart = -1;
    private final float[] tail;            // second half of the previous windowed segment
    private short[] out = new short[0];
    private int outLen;

    Wsola(int channels, int sampleRate) {
        ch = channels;
        hs = sampleRate >= 32000 ? 1024 : 512;
        n = hs * 2;
        search = hs / 4;
        win = new float[n];
        for (int i = 0; i < n; i++) win[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / n));
        tail = new float[hs * ch];
    }

    void setRate(float r) { rate = Math.max(0.25f, Math.min(2f, r)); }

    void reset() { frames = 0; readPos = 0; prevStart = -1; outLen = 0; java.util.Arrays.fill(tail, 0); }

    void put(short[] pcm, int len) {
        int add = len / ch;
        ensure(frames + add);
        int o = frames * ch;
        for (int i = 0; i < add * ch; i++) buf[o + i] = pcm[i];
        frames += add;
        run();
    }

    /** Copies the produced samples into a fresh array (may be empty). */
    short[] take() {
        short[] r = new short[outLen];
        System.arraycopy(out, 0, r, 0, outLen);
        outLen = 0;
        return r;
    }

    private void ensure(int f) {
        if (buf.length < f * ch) {
            float[] b = new float[Math.max(f * ch, buf.length * 2)];
            System.arraycopy(buf, 0, b, 0, frames * ch);
            buf = b;
        }
    }

    private float mono(int f) {
        int o = f * ch;
        return ch == 2 ? buf[o] + buf[o + 1] : buf[o];
    }

    private void run() {
        while (true) {
            int nominal = (int) readPos;
            int need = Math.max(nominal + search + n, prevStart < 0 ? 0 : prevStart + n);
            if (need > frames) break;
            int start = nominal;
            if (prevStart >= 0) {
                int ref = prevStart + hs;
                double best = -Double.MAX_VALUE;
                int lo = Math.max(-search, -nominal);
                for (int d = lo; d <= search; d += 2) {
                    double s = 0;
                    int a = nominal + d;
                    for (int i = 0; i < hs; i += 8) s += mono(a + i) * mono(ref + i);
                    if (s > best) { best = s; start = a; }
                }
            }
            // emit hs frames: previous tail + first half of this segment
            if (out.length < (outLen + hs * ch)) {
                short[] o = new short[Math.max(out.length * 2, outLen + hs * ch * 4)];
                System.arraycopy(out, 0, o, 0, outLen);
                out = o;
            }
            for (int i = 0; i < hs; i++) {
                float w1 = win[i], w2 = win[hs + i];
                int si = (start + i) * ch, ti = (start + hs + i) * ch;
                for (int c = 0; c < ch; c++) {
                    float v = tail[i * ch + c] + buf[si + c] * w1;
                    out[outLen++] = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
                    tail[i * ch + c] = buf[ti + c] * w2;
                }
            }
            prevStart = start;
            readPos += hs * rate;
            // drop consumed input
            int keep = Math.min(prevStart, (int) readPos - search);
            if (keep > n * 4) {
                System.arraycopy(buf, keep * ch, buf, 0, (frames - keep) * ch);
                frames -= keep;
                readPos -= keep;
                prevStart -= keep;
            }
        }
    }
}
