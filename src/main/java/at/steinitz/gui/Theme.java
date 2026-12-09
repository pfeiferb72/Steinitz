package at.steinitz.gui;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.prefs.Preferences;

/** Farben, Schriften, Sprache und persistente Einstellungen der Oberfläche. */
final class Theme {
    private Theme() {}

    static final Preferences PREFS = Preferences.userRoot().node("at/steinitz/gui");

    static boolean dark = PREFS.getBoolean("dark", true);
    static float fontScale = PREFS.getFloat("fontScale", 1.0f);
    /** Figurensatz: "burnett" (Colin M. L. Burnett, Standard) oder "glyph" (Unicode-Schachsymbole der Systemschrift). */
    static String pieceSet = PREFS.get("pieceSet", "burnett");
    private static ResourceBundle bundle = loadBundle(PREFS.get("lang", defaultLang()));

    // Österreich-Akzent (Rot-Weiß-Rot)
    static final Color AUSTRIA_RED = new Color(0xC8, 0x10, 0x2E);

    static Color bg() { return dark ? new Color(0x16, 0x13, 0x11) : new Color(0xF4, 0xF0, 0xE8); }
    static Color panel() { return dark ? new Color(0x20, 0x1B, 0x17) : new Color(0xFF, 0xFD, 0xF8); }
    static Color border() { return dark ? new Color(0x3A, 0x31, 0x29) : new Color(0xD8, 0xCF, 0xC0); }
    static Color text() { return dark ? new Color(0xEF, 0xE7, 0xDA) : new Color(0x22, 0x1C, 0x17); }
    static Color muted() { return dark ? new Color(0xB9, 0xA8, 0x8F) : new Color(0x6B, 0x5E, 0x4E); }
    static Color accent() { return dark ? new Color(0xD8, 0xA6, 0x4A) : new Color(0x9A, 0x6A, 0x16); }
    static Color lightSquare() { return dark ? new Color(0xE3, 0xD3, 0xB4) : new Color(0xF0, 0xE2, 0xC4); }
    static Color darkSquare() { return dark ? new Color(0x8C, 0x65, 0x45) : new Color(0xB0, 0x83, 0x5C); }
    static Color lastMove() { return new Color(0xE8, 0xC2, 0x4A, 120); }
    static Color selected() { return new Color(0x4A, 0x9A, 0xD8, 150); }
    static Color check() { return new Color(0xE0, 0x30, 0x30, 170); }
    static Color cursor() { return new Color(0x30, 0xA0, 0xFF); }

    static Font font(int style, float size) {
        return new Font(Font.SANS_SERIF, style, Math.round(size * fontScale));
    }

    static Font mono(float size) { return new Font(Font.MONOSPACED, Font.PLAIN, Math.round(size * fontScale)); }

    /** Schrift mit Schach-Glyphen (♔…♟), sonst null. */
    static Font pieceFont() {
        String[] candidates = {"Segoe UI Symbol", "DejaVu Sans", "Noto Sans Symbols2", "Apple Symbols", "Arial Unicode MS", "FreeSerif"};
        String[] available = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        java.util.Set<String> set = new java.util.HashSet<>(java.util.Arrays.asList(available));
        for (String c : candidates) {
            if (!set.contains(c)) continue;
            Font f = new Font(c, Font.PLAIN, 64);
            if (f.canDisplay('♚') && f.canDisplay('♔')) return f;
        }
        for (String name : available) {
            Font f = new Font(name, Font.PLAIN, 64);
            if (f.canDisplay('♚') && f.canDisplay('♟')) return f;
        }
        return null;
    }

    static ResourceBundle loadBundle(String lang) {
        try {
            return ResourceBundle.getBundle("at.steinitz.gui.messages", Locale.forLanguageTag(lang));
        } catch (MissingResourceException e) {
            return null;
        }
    }

    static void setLanguage(String lang) {
        PREFS.put("lang", lang);
        bundle = loadBundle(lang);
    }

    static String lang() { return PREFS.get("lang", defaultLang()); }

    /** Standardsprache: Deutsch, außer das System ist explizit nicht deutschsprachig und -Dsteinitz.lang ist gesetzt. */
    private static String defaultLang() { return System.getProperty("steinitz.lang", "de"); }

    static String t(String key) {
        try {
            return bundle != null ? bundle.getString(key) : key;
        } catch (MissingResourceException e) {
            return key;
        }
    }

    static void save() {
        PREFS.putBoolean("dark", dark);
        PREFS.putFloat("fontScale", fontScale);
        PREFS.put("pieceSet", pieceSet);
    }
}
