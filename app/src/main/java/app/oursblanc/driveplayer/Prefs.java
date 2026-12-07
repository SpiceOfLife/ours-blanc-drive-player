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

    /** Drive folder id the library is limited to ("" = all of My Drive). */
    public static String libraryRoot() { return sp.getString("libRoot", ""); }
    public static String libraryRootName() { return sp.getString("libRootName", "All of My Drive"); }
    public static void setLibraryRoot(String id, String name) { sp.edit().putString("libRoot", id).putString("libRootName", name).commit(); }

    /** Drive Changes API cursor: only files changed after this point are fetched on the next update. */
    public static String changesToken() { return sp.getString("changesToken", ""); }
    public static void setChangesToken(String t) { sp.edit().putString("changesToken", t == null ? "" : t).commit(); }

    public static long lastCheck() { return sp.getLong("lastCheck", 0); }
    public static void setLastCheck(long t) { sp.edit().putLong("lastCheck", t).commit(); }

    public static long lastSync() { return sp.getLong("lastSync", 0); }
    public static void setLastSync(long t) { sp.edit().putLong("lastSync", t).commit(); }

    public static boolean downloadWifiOnly() { return sp.getBoolean("dlWifi", true); }
    public static void setDownloadWifiOnly(boolean v) { sp.edit().putBoolean("dlWifi", v).commit(); }

    public static boolean lockScreen() { return sp.getBoolean("lockScreen", true); }
    public static void setLockScreen(boolean v) { sp.edit().putBoolean("lockScreen", v).commit(); }

    public static boolean clicker() { return sp.getBoolean("clicker", true); }
    public static void setClicker(boolean v) { sp.edit().putBoolean("clicker", v).commit(); }

    public static boolean haptics() { return sp.getBoolean("haptics", true); }
    public static void setHaptics(boolean v) { sp.edit().putBoolean("haptics", v).commit(); }

    public static boolean shuffle() { return sp.getBoolean("shuffle", false); }
    public static void setShuffle(boolean v) { sp.edit().putBoolean("shuffle", v).commit(); }

    /** 0 off, 1 all, 2 one */
    public static int repeat() { return sp.getInt("repeat", 1); }
    public static void setRepeat(int v) { sp.edit().putInt("repeat", v).commit(); }
}
