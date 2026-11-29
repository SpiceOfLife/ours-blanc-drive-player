package app.oursblanc.driveplayer;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;

/**
 * Works through the download queue in the database, one song at a time, resuming partial
 * files with Range requests. Runs as a foreground service so it survives the screen turning off.
 */
public class DownloadService extends Service implements Runnable {
    private static final String TAG = "ObDownload";
    private static final int NOTIFICATION_ID = 2;
    public static final String ACTION_CANCEL = "app.oursblanc.driveplayer.CANCEL_DOWNLOADS";

    private static volatile boolean running;
    private static volatile String progress = "";

    public static boolean isRunning() { return running; }
    public static String progress() { return progress; }

    private Thread worker;
    private volatile boolean stop;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            LibraryDb.get().cancelQueuedDownloads();
            stop = true;
            return START_NOT_STICKY;
        }
        if (worker == null || !worker.isAlive()) {
            stop = false;
            running = true;
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ob-download");
            wake.acquire();
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null) { wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL, "ob-download"); wifi.acquire(); }
            notifyProgress("Preparing downloads…");
            worker = new Thread(this, "ob-download");
            worker.start();
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void run() {
        // Low priority: on Android 2.3 background threads get a small CPU share, so the UI stays smooth
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        LibraryDb db = LibraryDb.get(this);
        int done = 0, failed = 0;
        while (!stop) {
            if (!Downloads.sdAvailable()) { progress = "SD card not available"; break; }
            if (Prefs.downloadWifiOnly() && !Net.onWifi()) { progress = "Waiting for Wi-Fi to download"; break; }
            LibraryDb.Song s = db.nextQueuedDownload();
            if (s == null) break;
            int left = db.queuedDownloads();
            String label = s.title + " — " + left + " left";
            progress = "Downloading " + label;
            notifyProgress(progress);
            File target = Downloads.target(s);
            File cached = AudioCache.complete(s.id);
            boolean ok;
            if (cached.isFile() && (s.size <= 0 || cached.length() == s.size)) {
                ok = cached.renameTo(target) || copy(cached, target);
            } else {
                ok = fetch(s, target);
            }
            if (ok) {
                db.setDownload(s.id, LibraryDb.DL_DONE, target.getAbsolutePath());
                done++;
                if (!Art.has(s.albumKey)) TagScanner.artFromFile(s.albumKey, target);
            } else if (!stop) {
                failed++;
                db.setDownload(s.id, LibraryDb.DL_NONE, null);
                if (!Net.online()) { progress = "Offline — downloads paused"; break; }
            }
        }
        if (progress.startsWith("Downloading") || progress.startsWith("Preparing")) {
            progress = done + " downloaded" + (failed > 0 ? ", " + failed + " failed" : "");
        }
        running = false;
        stopSelf();
    }

    private boolean fetch(final LibraryDb.Song s, File target) {
        File part = new File(target.getPath() + ".part");
        for (int attempt = 0; attempt < 3 && !stop; attempt++) {
            HttpURLConnection c = null;
            try {
                final long have = part.isFile() ? part.length() : 0;
                final String token = Auth.token();
                c = Net.execute(new Net.Request() {
                    public HttpURLConnection run(boolean extended) throws IOException {
                        HttpURLConnection h = Net.open(Drive.mediaUrl(s.id), extended);
                        h.setRequestProperty("Authorization", "Bearer " + token);
                        if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
                        h.setReadTimeout(60000);
                        return h;
                    }
                });
                int code = c.getResponseCode();
                if (code == 401) { Auth.invalidate(); continue; }
                if (code == 416) { // already complete
                    return part.renameTo(target);
                }
                if (code != 200 && code != 206) { Log.w(TAG, "HTTP " + code + " for " + s.name); return false; }
                boolean append = code == 206 && have > 0;
                InputStream in = c.getInputStream();
                FileOutputStream out = new FileOutputStream(part, append);
                try {
                    byte[] buf = new byte[32 * 1024];
                    int n;
                    long sinceNap = 0;
                    while (!stop && (n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        sinceNap += n;
                        if (sinceNap >= 256 * 1024) { sinceNap = 0; Thread.yield(); }
                    }
                } finally {
                    out.close();
                    in.close();
                }
                if (stop) return false;
                if (s.size > 0 && part.length() != s.size) continue; // retry / resume
                if (target.exists()) target.delete();
                return part.renameTo(target);
            } catch (IOException e) {
                Log.w(TAG, "download error (" + s.name + "): " + e.getMessage());
                try { Thread.sleep(2000); } catch (InterruptedException ignored) { }
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return false;
    }

    private static boolean copy(File from, File to) {
        try {
            InputStream in = new java.io.FileInputStream(from);
            FileOutputStream out = new FileOutputStream(to);
            try {
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally { in.close(); out.close(); }
            from.delete();
            return true;
        } catch (IOException e) {
            to.delete();
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private void notifyProgress(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(this, IPodActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 0);
        Notification n;
        if (Build.VERSION.SDK_INT >= 11) {
            n = new Notification.Builder(this).setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle("Drive Player").setContentText(text).setContentIntent(open).setOngoing(true)
                    .getNotification();
        } else {
            n = new Notification(android.R.drawable.stat_sys_download, null, System.currentTimeMillis());
            n.flags |= Notification.FLAG_ONGOING_EVENT;
            try {
                Method m = Notification.class.getMethod("setLatestEventInfo",
                        Context.class, CharSequence.class, CharSequence.class, PendingIntent.class);
                m.invoke(n, this, "Drive Player", text, open);
            } catch (Exception e) { n.contentIntent = open; }
        }
        startForeground(NOTIFICATION_ID, n);
    }

    @Override
    public void onDestroy() {
        stop = true;
        running = false;
        stopForeground(true);
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        super.onDestroy();
    }
}
