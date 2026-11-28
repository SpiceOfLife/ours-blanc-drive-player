package app.oursblanc.driveplayer;

import android.content.Context;
import android.content.SharedPreferences;

public final class Prefs {
    private Prefs() {}

    private static SharedPreferences sp;

    /** Cache size choices in MB, shown in Settings. */
    public static final int[] CACHE_MB = {500, 1000, 2000, 4000};
    public static final String[] CACHE_NAMES = {"500 MB", "1 GB", "2 GB", "4 GB"};

    public static void init(Context c) { sp = c.getSharedPreferences("player", Context.MODE_PRIVATE); }

    public static int cacheChoice() { return sp.getInt("cache", 1); }
    public static void setCacheChoice(int i) { sp.edit().putInt("cache", i).commit(); }
    public static long cacheLimitBytes() { return CACHE_MB[Math.max(0, Math.min(3, cacheChoice()))] * 1024L * 1024L; }

    public static boolean wifiOnly() { return sp.getBoolean("wifiOnly", false); }
    public static void setWifiOnly(boolean v) { sp.edit().putBoolean("wifiOnly", v).commit(); }

    public static boolean shuffle() { return sp.getBoolean("shuffle", false); }
    public static void setShuffle(boolean v) { sp.edit().putBoolean("shuffle", v).commit(); }

    /** 0 off, 1 all, 2 one */
    public static int repeat() { return sp.getInt("repeat", 1); }
    public static void setRepeat(int v) { sp.edit().putInt("repeat", v).commit(); }
}
