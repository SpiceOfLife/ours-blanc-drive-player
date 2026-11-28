package app.oursblanc.driveplayer.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Builders for the code-only UI (no XML layouts, keeps the APK tiny and fast to inflate). */
public final class Ui {
    private Ui() {}

    public static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    public static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    public static GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Theme.dpf(radiusDp));
        return d;
    }

    public static Drawable pressable(int color, int pressed, float radiusDp) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(pressed, radiusDp));
        s.addState(new int[]{}, rounded(color, radiusDp));
        return s;
    }

    @SuppressWarnings("deprecation")
    public static void setBg(View v, Drawable d) {
        v.setBackgroundDrawable(d);
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Theme.MEDIUM : Theme.REGULAR);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** Filled, rounded button (HIG "filled" style). */
    public static TextView button(Context c, String label, int tint, View.OnClickListener l) {
        TextView b = text(c, label, 16, Theme.LABEL, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Theme.dp(16), Theme.dp(11), Theme.dp(16), Theme.dp(11));
        setBg(b, pressable(tint, darker(tint), 12));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    /** Gray "tinted" button. */
    public static TextView plainButton(Context c, String label, int textColor, View.OnClickListener l) {
        TextView b = text(c, label, 16, textColor, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Theme.dp(14), Theme.dp(10), Theme.dp(14), Theme.dp(10));
        setBg(b, pressable(Theme.ELEVATED, Theme.FILL, 10));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    public static int darker(int c) {
        int r = ((c >> 16) & 0xFF) * 3 / 4, g = ((c >> 8) & 0xFF) * 3 / 4, b = (c & 0xFF) * 3 / 4;
        return (c & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    /** Navigation bar: "‹ back" button (finishes the activity unless a listener is given), title, trailing view. */
    public static FrameLayout navBar(final Activity a, String title, String backLabel, View.OnClickListener onBack, View trailing) {
        FrameLayout bar = new FrameLayout(a);
        bar.setLayoutParams(new LinearLayout.LayoutParams(MATCH, Theme.dp(46)));
        bar.setPadding(Theme.dp(6), 0, Theme.dp(8), 0);
        TextView t = text(a, title, 17, Theme.LABEL, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(Theme.dp(100), 0, Theme.dp(100), 0);
        bar.addView(t, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
        if (backLabel != null) {
            TextView b = text(a, "‹ " + backLabel, 17, Theme.BLUE, false);
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setMaxWidth(Theme.dp(110));
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setPadding(Theme.dp(8), 0, Theme.dp(12), 0);
            b.setOnClickListener(onBack != null ? onBack : new View.OnClickListener() {
                public void onClick(View v) { a.finish(); }
            });
            bar.addView(b, new FrameLayout.LayoutParams(WRAP, MATCH, Gravity.LEFT | Gravity.CENTER_VERTICAL));
        }
        if (trailing != null) {
            bar.addView(trailing, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        }
        return bar;
    }

    /** Uppercase section header above a grouped list. */
    public static TextView sectionHeader(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), 12, Theme.LABEL2, false);
        t.setPadding(Theme.dp(32), Theme.dp(18), Theme.dp(16), Theme.dp(6));
        return t;
    }

    public static TextView footer(Context c, String s) {
        TextView t = text(c, s, 12, Theme.LABEL2, false);
        t.setPadding(Theme.dp(32), Theme.dp(6), Theme.dp(24), Theme.dp(4));
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    /** Inset grouped container (rounded card holding rows). */
    public static LinearLayout group(Context c) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        setBg(g, rounded(Theme.GROUPED, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(Theme.dp(16), 0, Theme.dp(16), 0);
        g.setLayoutParams(lp);
        return g;
    }

    /** A list row: title left, value / accessory right. Returns the row; value TextView is tagged. */
    public static LinearLayout row(Context c, String title, String value, boolean chevron, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(Theme.dp(46));
        r.setPadding(Theme.dp(16), Theme.dp(8), Theme.dp(14), Theme.dp(8));
        TextView t = text(c, title, 16, Theme.LABEL, false);
        r.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView v = text(c, value == null ? "" : value, 16, Theme.LABEL2, false);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setMaxWidth(Theme.dp(190));
        r.addView(v, new LinearLayout.LayoutParams(WRAP, WRAP));
        r.setTag(v);
        if (chevron) {
            TextView ch = text(c, "  ›", 20, Theme.LABEL3, false);
            r.addView(ch, new LinearLayout.LayoutParams(WRAP, WRAP));
        }
        if (l != null) {
            r.setClickable(true);
            r.setOnClickListener(l);
            setBg(r, pressable(0x00000000, Theme.ELEVATED, 0));
        }
        return r;
    }

    public static View separator(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Theme.SEPARATOR);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, Math.max(1, Theme.dp(0.5f)));
        lp.leftMargin = Theme.dp(16);
        v.setLayoutParams(lp);
        return v;
    }

    /** Adds rows to a group with separators between them. */
    public static LinearLayout groupOf(Context c, View... rows) {
        LinearLayout g = group(c);
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) g.addView(separator(c));
            g.addView(rows[i]);
        }
        return g;
    }

    public static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, MATCH, w);
    }

    public static LinearLayout.LayoutParams margins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.setMargins(Theme.dp(l), Theme.dp(t), Theme.dp(r), Theme.dp(b));
        return lp;
    }
}
