package at.steinitz.core;

/** Figurkonstanten. Figur = Farbe * 6 + Typ; leeres Feld = {@link #NONE}. */
public final class Piece {
    private Piece() {}

    public static final int PAWN = 0, KNIGHT = 1, BISHOP = 2, ROOK = 3, QUEEN = 4, KING = 5;
    public static final int WHITE = 0, BLACK = 1;
    public static final int NONE = -1;

    public static int make(int color, int type) { return color * 6 + type; }
    public static int type(int piece) { return piece % 6; }
    public static int color(int piece) { return piece / 6; }

    public static char fenChar(int piece) {
        char c = "pnbrqk".charAt(type(piece));
        return color(piece) == WHITE ? Character.toUpperCase(c) : c;
    }

    public static int fromFenChar(char c) {
        int t = "pnbrqk".indexOf(Character.toLowerCase(c));
        if (t < 0) return NONE;
        return make(Character.isUpperCase(c) ? WHITE : BLACK, t);
    }

    public static final int[] VALUE = {100, 320, 330, 500, 950, 20000};
}
