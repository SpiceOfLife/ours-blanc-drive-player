package app.oursblanc.driveplayer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import app.oursblanc.driveplayer.ui.Segmented;
import app.oursblanc.driveplayer.ui.Theme;
import app.oursblanc.driveplayer.ui.Toggle;
import app.oursblanc.driveplayer.ui.Ui;

public class SettingsActivity extends Activity {
    private final Handler handler = new Handler();
    private TextView used, libStatus, libFolder, dlUsed, artStatus;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BACKGROUND);
        root.addView(Ui.navBar(this, "Settings", "Music", null, null));
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, Theme.dp(24));
        scroll.addView(col);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));

        // Library
        col.addView(Ui.sectionHeader(this, "Library"));
        LinearLayout folderRow = Ui.row(this, "Music folder", Prefs.libraryRootName(), true, new View.OnClickListener() {
            public void onClick(View v) { chooseFolder(); }
        });
        libFolder = (TextView) folderRow.getTag();
        LinearLayout statusRow = Ui.row(this, "Songs", "", false, null);
        libStatus = (TextView) statusRow.getTag();
        col.addView(Ui.groupOf(this, folderRow, statusRow,
                Ui.row(this, "Check for New Music", null, true, new View.OnClickListener() {
                    public void onClick(View v) { LibrarySync.start(null); refresh(); }
                }),
                Ui.row(this, "Rebuild Library", null, true, new View.OnClickListener() {
                    public void onClick(View v) { LibrarySync.startFull(null); refresh(); }
                })));
        LinearLayout artRow = Ui.row(this, "Artwork", "", false, null);
        artStatus = (TextView) artRow.getTag();
        col.addView(Ui.groupOf(this, artRow,
                Ui.row(this, "Refresh Artwork", null, true, new View.OnClickListener() {
                    public void onClick(View v) {
                        LibraryDb.get(SettingsActivity.this).clearArtTried();
                        ArtScanner.start();
                        refresh();
                    }
                })));
        col.addView(Ui.footer(this, "Artist and album come from your folders (Artist/Album/01 Title.mp3) and are "
                + "refined from the songs' own tags (MP3 and M4A) on Wi-Fi. Artwork comes from the songs, "
                + "from a cover.jpg / folder.jpg in the album's Drive folder, or from Drive's thumbnail."));

        // Downloads
        col.addView(Ui.sectionHeader(this, "Downloads (SD card)"));
        LinearLayout dlRow = Ui.row(this, "Downloaded", "", false, null);
        dlUsed = (TextView) dlRow.getTag();
        LinearLayout dlWifi = Ui.row(this, "Download on Wi-Fi only", null, false, null);
        dlWifi.addView(new Toggle(this, Prefs.downloadWifiOnly(), new Toggle.OnToggle() {
            public void onToggle(boolean on) { Prefs.setDownloadWifiOnly(on); }
        }));
        col.addView(Ui.groupOf(this, dlRow, dlWifi));
        col.addView(Ui.footer(this, "Hold the centre button on a song, album or artist and choose Download. "
                + "Downloads are kept in /sdcard/DrivePlayer/Music and play without a connection."));

        // Streaming cache
        col.addView(Ui.sectionHeader(this, "Streaming cache"));
        LinearLayout limitRow = new LinearLayout(this);
        limitRow.setOrientation(LinearLayout.VERTICAL);
        limitRow.setPadding(Theme.dp(16), Theme.dp(12), Theme.dp(16), Theme.dp(12));
        limitRow.addView(Ui.text(this, "Cache size", 16, Theme.LABEL, false));
        limitRow.addView(new Segmented(this, Prefs.CACHE_NAMES, Prefs.cacheChoice(), new Segmented.OnSelect() {
            public void onSelect(int i) {
                Prefs.setCacheChoice(i);
                AudioCache.trim(Prefs.cacheLimitBytes(), null);
                refresh();
            }
        }), Ui.margins(Ui.MATCH, Theme.dp(32), 0, 10, 0, 0));
        LinearLayout usedRow = Ui.row(this, "Used", "", false, null);
        used = (TextView) usedRow.getTag();
        LinearLayout wifiRow = Ui.row(this, "Stream on Wi-Fi only", null, false, null);
        wifiRow.addView(new Toggle(this, Prefs.wifiOnly(), new Toggle.OnToggle() {
            public void onToggle(boolean on) { Prefs.setWifiOnly(on); }
        }));
        col.addView(Ui.groupOf(this, limitRow, usedRow, wifiRow,
                Ui.row(this, "Clear Cache", null, false, new View.OnClickListener() {
                    public void onClick(View v) { AudioCache.clear(); refresh(); }
                })));
        col.addView(Ui.footer(this, "Songs you stream are cached too, so recent ones also play offline. "
                + "The oldest are removed when the cache is full; downloads never are."));

        // Click wheel
        col.addView(Ui.sectionHeader(this, "Click wheel"));
        LinearLayout click = Ui.row(this, "Clicker sound", null, false, null);
        click.addView(new Toggle(this, Prefs.clicker(), new Toggle.OnToggle() {
            public void onToggle(boolean on) { Prefs.setClicker(on); }
        }));
        LinearLayout haptic = Ui.row(this, "Vibration", null, false, null);
        haptic.addView(new Toggle(this, Prefs.haptics(), new Toggle.OnToggle() {
            public void onToggle(boolean on) { Prefs.setHaptics(on); }
        }));
        LinearLayout lock = Ui.row(this, "Controls on lock screen", null, false, null);
        lock.addView(new Toggle(this, Prefs.lockScreen(), new Toggle.OnToggle() {
            public void onToggle(boolean on) { Prefs.setLockScreen(on); }
        }));
        col.addView(Ui.groupOf(this, click, haptic, lock));
        col.addView(Ui.footer(this, "Turn: scroll (volume on Now Playing). Centre: select (scrub on Now Playing). "
                + "Hold centre: Download / On-The-Go / Shuffle. MENU: back, hold for the main menu. "
                + "Hold Play/Pause: stop. Hold Next / Previous: fast-forward / rewind."));

        // Account
        col.addView(Ui.sectionHeader(this, "Google Drive"));
        col.addView(Ui.groupOf(this,
                Ui.row(this, "Account", Auth.isLinked() ? (Auth.account().length() > 0 ? Auth.account() : "Linked") : "Not linked", false, null),
                Ui.row(this, "How to link", null, true, new View.OnClickListener() {
                    public void onClick(View v) { startActivity(new Intent(SettingsActivity.this, LinkActivity.class)); }
                }),
                Ui.row(this, "Unlink", null, false, new View.OnClickListener() {
                    public void onClick(View v) { confirmUnlink(); }
                })));

        col.addView(Ui.sectionHeader(this, "About"));
        String version = "";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        col.addView(Ui.groupOf(this,
                Ui.row(this, "Drive Player", version, false, null),
                Ui.row(this, "Android", android.os.Build.VERSION.RELEASE, false, null)));

        setContentView(root);
        refresh();
    }

    private void refresh() {
        LibraryDb db = LibraryDb.get(this);
        String st = LibrarySync.isRunning() ? LibrarySync.progress()
                : (TagScanner.isRunning() ? TagScanner.progress() : db.count(false) + "");
        libStatus.setText(st);
        libFolder.setText(Prefs.libraryRootName());
        dlUsed.setText(String.format(Locale.US, "%d songs · %.0f MB", db.count(true), db.downloadedBytes() / 1048576.0));
        used.setText(String.format(Locale.US, "%.0f MB of %s", AudioCache.sizeBytes() / 1048576.0, Prefs.CACHE_NAMES[Prefs.cacheChoice()]));
        int albums = db.albumCount();
        String[] arts = Art.dir().list();
        int found = arts == null ? 0 : arts.length;
        artStatus.setText(ArtScanner.isRunning() ? ArtScanner.progress() : Math.min(found, albums) + " of " + albums + " albums");
        if (LibrarySync.isRunning() || TagScanner.isRunning() || ArtScanner.isRunning()) {
            handler.postDelayed(new Runnable() { public void run() { refresh(); } }, 1000);
        }
    }

    /** Pick the Drive folder that holds the music (top level of My Drive). */
    private void chooseFolder() {
        libFolder.setText("Loading…");
        new Thread(new Runnable() {
            public void run() {
                final List<Drive.Item> folders = new ArrayList<Drive.Item>();
                String err = null;
                try {
                    for (Drive.Item it : Drive.listFolder(Drive.ROOT)) if (it.isFolder()) folders.add(it);
                } catch (Exception e) { err = e.getMessage(); }
                final String fErr = err;
                handler.post(new Runnable() {
                    public void run() {
                        libFolder.setText(Prefs.libraryRootName());
                        if (fErr != null) { libFolder.setText("Offline"); return; }
                        final String[] names = new String[folders.size() + 1];
                        names[0] = "All of My Drive";
                        for (int i = 0; i < folders.size(); i++) names[i + 1] = folders.get(i).name;
                        new AlertDialog.Builder(SettingsActivity.this).setTitle("Music folder")
                                .setItems(names, new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface d, int which) {
                                        if (which == 0) Prefs.setLibraryRoot("", names[0]);
                                        else Prefs.setLibraryRoot(folders.get(which - 1).id, names[which]);
                                        LibrarySync.startFull(null);
                                        refresh();
                                    }
                                }).show();
                    }
                });
            }
        }).start();
    }

    private void confirmUnlink() {
        new AlertDialog.Builder(this)
                .setMessage("Remove the Google sign-in from this phone? Downloaded songs stay on the SD card. "
                        + "Run link_drive.py again to reconnect.")
                .setPositiveButton("Unlink", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Auth.unlink();
                        PlayerService.command(SettingsActivity.this, PlayerService.ACTION_STOP);
                        finish();
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }
}
