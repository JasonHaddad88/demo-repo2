package app.drivedeck.ui;

import android.graphics.Typeface;

/** Colours and fonts shared by every screen: a dark dashboard look with cyan/violet accents. */
public final class Palette {
    public static final int BG = 0xFF090D12;
    public static final int PANEL = 0xFF111820;
    public static final int PANEL_EDGE = 0xFF1F2A36;
    public static final int TRACK = 0xFF1A232D;
    public static final int TEXT = 0xFFEAF2FF;
    public static final int DIM = 0xFF7D8B9C;
    public static final int ACCENT = 0xFF22D3F5;
    public static final int ACCENT2 = 0xFF8B5CFF;
    public static final int HOT = 0xFFFF3D5A;
    public static final int GOOD = 0xFF3DDC84;
    public static final int WARN = 0xFFFFB020;

    private static Typeface bold;
    private static Typeface regular;

    private Palette() { }

    /** Condensed bold: dashboard-style digits and labels. Available on Android 4.1+. */
    public static Typeface bold() {
        if (bold == null) bold = Typeface.create("sans-serif-condensed", Typeface.BOLD);
        return bold;
    }

    public static Typeface regular() {
        if (regular == null) regular = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
        return regular;
    }

    /** Same colour with a different alpha (0-255). */
    public static int alpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
