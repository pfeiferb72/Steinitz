package at.steinitz.eval;

/**
 * Aufbau des Parametervektors der klassischen Bewertung. Jeder Parameter hat einen Mittelspiel- und einen
 * Endspielwert ({@link EvalWeights#MG}, {@link EvalWeights#EG}). Die Werte werden mit {@code at.steinitz.tools.Texel}
 * automatisch abgestimmt (Texel-Tuning) und als {@code EvalWeights.java} geschrieben.
 */
public final class EvalParams {
    private EvalParams() {}

    private static int n;
    private static final java.util.List<String> NAMES = new java.util.ArrayList<>();

    private static int block(String name, int size) {
        int start = n;
        for (int i = 0; i < size; i++) NAMES.add(size == 1 ? name : name + "[" + i + "]");
        n += size;
        return start;
    }

    public static final int MATERIAL = block("material", 6);
    /** Figurentabellen, Index {@code typ * 64 + feld} aus Sicht von Weiß (0 = a8). */
    public static final int PST = block("pst", 6 * 64);
    public static final int MOB_KNIGHT = block("mobKnight", 9);
    public static final int MOB_BISHOP = block("mobBishop", 14);
    public static final int MOB_ROOK = block("mobRook", 15);
    public static final int MOB_QUEEN = block("mobQueen", 28);
    public static final int ROOK_OPEN = block("rookOpenFile", 1);
    public static final int ROOK_SEMI = block("rookSemiOpenFile", 1);
    public static final int ROOK_7TH = block("rookOn7th", 1);
    public static final int ISOLATED = block("isolatedPawn", 1);
    public static final int DOUBLED = block("doubledPawn", 1);
    public static final int PROTECTED = block("protectedPawn", 1);
    public static final int PASSED = block("passed", 8);
    public static final int PASSED_FREE = block("passedFree", 8);
    public static final int PASSED_KING_THEM = block("passedKingDistThem", 8);
    public static final int PASSED_KING_US = block("passedKingDistUs", 8);
    public static final int SHIELD = block("kingShield", 4);
    public static final int BISHOP_PAIR = block("bishopPair", 1);
    public static final int KING_ATTACK_SIZE = 48;
    public static final int KING_ATTACK = block("kingAttack", KING_ATTACK_SIZE);
    public static final int TEMPO = block("tempo", 1);
    public static final int THREAT_BY_PAWN = block("threatByPawn", 6);
    public static final int THREAT_BY_MINOR = block("threatByMinor", 6);
    public static final int THREAT_BY_ROOK = block("threatByRook", 6);
    public static final int HANGING = block("hanging", 1);
    public static final int OUTPOST_KNIGHT = block("outpostKnight", 1);
    public static final int OUTPOST_BISHOP = block("outpostBishop", 1);
    public static final int BISHOP_PAWNS = block("bishopSameColorPawns", 1);
    public static final int KING_OPEN_FILE = block("kingOpenFile", 1);
    public static final int KING_SEMI_FILE = block("kingSemiOpenFile", 1);
    public static final int SAFE_CHECK = block("safeCheck", 6);
    public static final int PASSED_BLOCKED = block("passedBlocked", 8);
    public static final int ROOK_BEHIND_PASSER = block("rookBehindPasser", 1);
    public static final int SPACE = block("space", 1);

    public static final int COUNT = n;

    public static String name(int i) { return NAMES.get(i); }
}
