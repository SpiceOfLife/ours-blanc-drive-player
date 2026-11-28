package app.oursblanc.driveplayer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

import app.oursblanc.driveplayer.ui.Segmented;
import app.oursblanc.driveplayer.ui.Theme;
import app.oursblanc.driveplayer.ui.Toggle;
import app.oursblanc.driveplayer.ui.Ui;

public class SettingsActivity extends Activity {
    private TextView used;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BACKGROUND);
        root.addView(Ui.navBar(this, "Settings", "Library", null, null));
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, Theme.dp(24));
        scroll.addView(col);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));

        col.addView(Ui.sectionHeader(this, "Google Drive"));
        col.addView(Ui.groupOf(this,
                Ui.row(this, "Account", Auth.isLinked() ? (Auth.account().length() > 0 ? Auth.account() : "Linked") : "Not linked", false, null),
                Ui.row(this, "How to link", null, true, new View.OnClickListener() {
                    public void onClick(View v) { startActivity(new Intent(SettingsActivity.this, LinkActivity.class)); }
                })));

        col.addView(Ui.sectionHeader(this, "Offline storage"));
        LinearLayout limitRow = new LinearLayout(this);
        limitRow.setOrientation(LinearLayout.VERTICAL);
        limitRow.setPadding(Theme.dp(16), Theme.dp(12), Theme.dp(16), Theme.dp(12));
        limitRow.addView(Ui.text(this, "Cache size on SD card", 16, Theme.LABEL, false));
        limitRow.addView(new Segmented(this, Prefs.CACHE_NAMES, Prefs.cacheChoice(), new Segmented.OnSelect() {
            public void onSelect(int i) {
                Prefs.setCacheChoice(i);
                AudioCache.trim(Prefs.cacheLimitBytes(), null);
                updateUsed();
            }
        }), Ui.margins(Ui.MATCH, Theme.dp(32), 0, 10, 0, 0));
        LinearLayout usedRow = Ui.row(this, "Used", "", false, null);
        used = (TextView) usedRow.getTag();
        LinearLayout wifiRow = Ui.row(this, "Stream on Wi-Fi only", null, false, null);
        wifiRow.addView(new Toggle(this, Prefs.wifiOnly(), new Toggle.OnToggle() {
            public void onToggle(boolean on) { Prefs.setWifiOnly(on); }
        }));
        col.addView(Ui.groupOf(this, limitRow, usedRow, wifiRow));
        col.addView(Ui.footer(this, "Every song you play is kept on the SD card, so it plays offline next time. "
                + "Long-press a folder in the library to save the whole folder. With Wi-Fi only on, "
                + "songs that aren't saved are skipped on mobile data."));

        TextView clear = Ui.plainButton(this, "Clear offline songs", Theme.RED, new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(SettingsActivity.this)
                        .setMessage("Delete all songs saved on this phone? They stay in Google Drive.")
                        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { AudioCache.clear(); updateUsed(); }
                        })
                        .setNegativeButton("Cancel", null).show();
            }
        });
        col.addView(clear, Ui.margins(Ui.MATCH, Ui.WRAP, 16, 16, 16, 0));

        TextView unlink = Ui.plainButton(this, "Unlink Google Drive", Theme.RED, new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(SettingsActivity.this)
                        .setMessage("Remove the Google sign-in from this phone? Run link_drive.py again to reconnect.")
                        .setPositiveButton("Unlink", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) {
                                Auth.unlink();
                                PlayerService.command(SettingsActivity.this, PlayerService.ACTION_STOP);
                                finish();
                            }
                        })
                        .setNegativeButton("Cancel", null).show();
            }
        });
        col.addView(unlink, Ui.margins(Ui.MATCH, Ui.WRAP, 16, 10, 16, 0));

        col.addView(Ui.sectionHeader(this, "About"));
        String version = "";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        col.addView(Ui.groupOf(this,
                Ui.row(this, "Drive Player", version, false, null),
                Ui.row(this, "Android", android.os.Build.VERSION.RELEASE, false, null),
                Ui.row(this, "Cache folder", AudioCache.dir().getAbsolutePath(), false, null)));

        setContentView(root);
        updateUsed();
    }

    private void updateUsed() {
        used.setText(String.format(Locale.US, "%.0f MB of %s", AudioCache.sizeBytes() / 1048576.0,
                Prefs.CACHE_NAMES[Prefs.cacheChoice()]));
    }
}
