package app.oursblanc.driveplayer.ui;

import android.content.Context;
import android.graphics.Typeface;

/** Colors and metrics following Apple's Human Interface Guidelines (dark appearance). */
public final class Theme {
    private Theme() {}

    public static final int BACKGROUND = 0xFF000000;
    public static final int GROUPED = 0xFF1C1C1E;       // secondarySystemBackground
    public static final int ELEVATED = 0xFF2C2C2E;      // tertiarySystemBackground
    public static final int FILL = 0xFF3A3A3C;
    public static final int SEPARATOR = 0xFF38383A;
    public static final int LABEL = 0xFFFFFFFF;
    public static final int LABEL2 = 0x99EBEBF5;        // secondaryLabel
    public static final int LABEL3 = 0x4DEBEBF5;        // tertiaryLabel

    public static final int BLUE = 0xFF0A84FF;
    public static final int GREEN = 0xFF30D158;
    public static final int ORANGE = 0xFFFF9F0A;
    public static final int RED = 0xFFFF453A;
    public static final int PINK = 0xFFFF375F;
    public static final int PURPLE = 0xFFBF5AF2;
    public static final int TEAL = 0xFF64D2FF;
    public static final int YELLOW = 0xFFFFD60A;
    public static final int INDIGO = 0xFF5E5CE6;
    public static final int GRAY = 0xFF8E8E93;

    public static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    public static final Typeface MEDIUM = Typeface.create("sans-serif", Typeface.BOLD);
    public static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);

    private static float density = 1.5f;

    public static void init(Context c) {
        density = c.getResources().getDisplayMetrics().density;
    }

    public static int dp(float v) { return Math.round(v * density); }

    public static float dpf(float v) { return v * density; }

    /** Same hue, alpha applied (0..1). */
    public static int alpha(int color, float a) {
        return (Math.round(a * 255) << 24) | (color & 0x00FFFFFF);
    }
}
