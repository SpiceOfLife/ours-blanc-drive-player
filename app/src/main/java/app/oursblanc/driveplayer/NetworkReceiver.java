package app.oursblanc.driveplayer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Resumes queued downloads when the phone gets back on (Wi-Fi) network. */
public class NetworkReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        LibraryDb db = LibraryDb.get(c);
        if (db.queuedDownloads() == 0 || DownloadService.isRunning()) return;
        if (Prefs.downloadWifiOnly() ? Net.onWifi() : Net.online()) {
            c.startService(new Intent(c, DownloadService.class));
        }
    }
}
