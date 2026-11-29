package app.oursblanc.driveplayer;

import android.app.Application;

import app.oursblanc.driveplayer.ui.Theme;

public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Theme.init(this);
        Prefs.init(this);
        Auth.init(this);
        Net.init(this);
        AudioCache.init(this);
        LibraryDb.get(this);
    }
}
