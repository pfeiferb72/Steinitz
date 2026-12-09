package at.steinitz.core;

/**
 * Zugkodierung in einem {@code int}:
 * Bits 0-5 Startfeld, 6-11 Zielfeld, 12-14 Umwandlungsfigur (0 = keine, sonst Figurtyp),
 * 15-16 Flag (0 normal, 1 Rochade, 2 en passant, 3 Doppelschritt). 0 bedeutet "kein Zug".
 */
public final class Move {
    private Move() {}

    public static final int NONE = 0;
    public static final int NORMAL = 0, CASTLE = 1, EN_PASSANT = 2, DOUBLE_PUSH = 3;

    public static int of(int from, int to) { return from | (to << 6); }
    public static int of(int from, int to, int promo, int flag) { return from | (to << 6) | (promo << 12) | (flag << 15); }
    public static int from(int m) { return m & 63; }
    public static int to(int m) { return (m >>> 6) & 63; }
    public static int promo(int m) { return (m >>> 12) & 7; }
    public static int flag(int m) { return (m >>> 15) & 3; }
    public static boolean isPromo(int m) { return promo(m) != 0; }

    /** UCI-Notation, z. B. e2e4, e7e8q. Rochade wird als Königszug zwei Felder notiert. */
    public static String uci(int m) {
        if (m == NONE) return "0000";
        String s = Bits.squareName(from(m)) + Bits.squareName(to(m));
        if (isPromo(m)) s += "pnbrqk".charAt(promo(m));
        return s;
    }
}
