package app.oursblanc.driveplayer;

import java.util.ArrayList;
import java.util.List;

/** "Save for offline": downloads a list of tracks into the cache, one at a time, in the background. */
public final class Offline {
    private Offline() {}

    private static volatile String progress = "";
    private static volatile boolean busy;
    private static final List<PlayerService.Track> pending = new ArrayList<PlayerService.Track>();

    public static String progress() { return progress; }
    public static boolean isBusy() { return busy; }

    public static void save(List<PlayerService.Track> tracks) {
        synchronized (pending) {
            for (PlayerService.Track t : tracks) if (!AudioCache.has(t.id)) pending.add(t);
        }
        if (busy) return;
        busy = true;
        new Thread(new Runnable() {
            public void run() {
                int done = 0, failed = 0;
                while (true) {
                    PlayerService.Track t;
                    int left;
                    synchronized (pending) {
                        if (pending.isEmpty()) break;
                        t = pending.remove(0);
                        left = pending.size();
                    }
                    progress = "Saving " + t.title() + " (" + left + " left)";
                    if (StreamProxy.download(t.id)) done++; else failed++;
                    AudioCache.trim(Prefs.cacheLimitBytes(), t.id);
                }
                progress = "Saved " + done + " track" + (done == 1 ? "" : "s") + (failed > 0 ? ", " + failed + " failed" : "");
                busy = false;
            }
        }, "ob-offline").start();
    }

    public static void remove(String id) {
        AudioCache.complete(id).delete();
    }
}
