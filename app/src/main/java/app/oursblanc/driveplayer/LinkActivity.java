package app.oursblanc.driveplayer;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.oursblanc.driveplayer.ui.Theme;
import app.oursblanc.driveplayer.ui.Ui;

/**
 * Linking screen. tools/link_drive.py on the Mac starts this activity over adb with the
 * OAuth client and refresh token as extras:
 *   adb shell am start -n app.oursblanc.driveplayer/.LinkActivity
 *       --es client_id … --es client_secret … --es refresh_token … --es account …
 */
public class LinkActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        Intent in = getIntent();
        String clientId = in.getStringExtra("client_id");
        String secret = in.getStringExtra("client_secret");
        String refresh = in.getStringExtra("refresh_token");
        boolean justLinked = false;
        if (clientId != null && secret != null && refresh != null && refresh.length() > 10) {
            Auth.save(clientId, secret, refresh, in.getStringExtra("account"));
            justLinked = true;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BACKGROUND);
        root.addView(Ui.navBar(this, "Link Google Drive", "Library", new View.OnClickListener() {
            public void onClick(View v) { openLibrary(); }
        }, null));
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Theme.dp(20), Theme.dp(12), Theme.dp(20), Theme.dp(24));
        scroll.addView(col);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));

        if (justLinked || Auth.isLinked()) {
            TextView ok = Ui.text(this, justLinked ? "Linked" : "Already linked", 28, Theme.GREEN, true);
            col.addView(ok);
            String acct = Auth.account();
            TextView who = Ui.text(this, acct.length() > 0 ? acct : "Google Drive (read-only)", 15, Theme.LABEL2, false);
            who.setPadding(0, Theme.dp(6), 0, Theme.dp(20));
            col.addView(who);
            col.addView(Ui.button(this, "Open library", Theme.ORANGE, new View.OnClickListener() {
                public void onClick(View v) { openLibrary(); }
            }));
            TextView again = Ui.text(this, "\nTo switch accounts, run link_drive.py again.", 13, Theme.LABEL3, false);
            col.addView(again);
        } else {
            col.addView(Ui.text(this, "Link from your Mac", 24, Theme.LABEL, true));
            TextView steps = Ui.text(this,
                    "Android 2.3 can't open Google's sign-in page, so you sign in on your Mac once and the Mac "
                            + "passes the permission to this phone over USB.\n\n"
                            + "1. Turn on Settings › Applications › Development › USB debugging.\n"
                            + "2. Connect the phone to the Mac with a USB cable.\n"
                            + "3. On the Mac, run:\n     python3 tools/link_drive.py\n"
                            + "4. Sign in to Google in the browser that opens and allow read-only access.\n\n"
                            + "This screen switches to “Linked” when it's done. Your password never "
                            + "touches the phone, and the app can only read your Drive, never change it.",
                    15, Theme.LABEL2, false);
            steps.setLineSpacing(0, 1.3f);
            steps.setPadding(0, Theme.dp(12), 0, 0);
            col.addView(steps);
        }
        setContentView(root);
    }

    private void openLibrary() {
        startActivity(new Intent(this, IPodActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
    }
}
