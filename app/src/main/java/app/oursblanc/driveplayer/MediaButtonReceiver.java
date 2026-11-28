package app.oursblanc.driveplayer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** Headset / remote buttons: play-pause, next, previous. */
public class MediaButtonReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        KeyEvent e = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (e == null || e.getAction() != KeyEvent.ACTION_DOWN) return;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case 126: // KEYCODE_MEDIA_PLAY (API 11)
            case 127: // KEYCODE_MEDIA_PAUSE (API 11)
                PlayerService.command(c, PlayerService.ACTION_TOGGLE);
                break;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                PlayerService.command(c, PlayerService.ACTION_NEXT);
                break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                PlayerService.command(c, PlayerService.ACTION_PREV);
                break;
            case KeyEvent.KEYCODE_MEDIA_STOP:
                PlayerService.command(c, PlayerService.ACTION_STOP);
                break;
            default:
                break;
        }
        if (isOrderedBroadcast()) abortBroadcast();
    }
}
