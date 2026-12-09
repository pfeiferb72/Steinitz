package at.steinitz.eval;

import at.steinitz.core.Board;

import static at.steinitz.core.Bits.*;
import static at.steinitz.core.Piece.*;

/**
 * Hybride Bewertung: handoptimierte klassische Terme (Tapered Eval mit Mittel-/Endspielwerten)
 * plus optional ein neuronales Netz ({@link Network}) als gelernte Korrektur.
 * Zustandslos und damit von allen Such-Threads gemeinsam nutzbar.
 */
public final class Evaluator {
    private volatile Network network;
    private volatile int networkWeight = 100; // Prozent

    private static final java.util.List<EvalPlugin> PLUGINS = loadPlugins();

    private static java.util.List<EvalPlugin> loadPlugins() {
        java.util.List<EvalPlugin> list = new java.util.ArrayList<>();
        try {
            for (EvalPlugin p : java.util.ServiceLoader.load(EvalPlugin.class)) list.add(p);
        } catch (java.util.ServiceConfigurationError e) {
            System.err.println("Bewertungs-Plugin konnte nicht geladen werden: " + e.getMessage());
        }
        return java.util.List.copyOf(list);
    }

    /** Geladene Bewertungs-Plugins (K-03). */
    public static java.util.List<EvalPlugin> plugins() { return PLUGINS; }

    public void setNetwork(Network n) { this.network = n; }
    public Network network() { return network; }
    public void setNetworkWeight(int percent) { this.networkWeight = percent; }

    static final int[] MG_VAL = {82, 337, 365, 477, 1025, 0};
    static final int[] EG_VAL = {94, 281, 297, 512, 936, 0};
    static final int[] PHASE = {0, 1, 1, 2, 4, 0};

    // Tabellen aus Sicht von Weiß, erste Zeile = 8. Reihe
    static final int[] PAWN_MG = {
            0, 0, 0, 0, 0, 0, 0, 0,
            50, 50, 50, 50, 50, 50, 50, 50,
            10, 10, 20, 30, 30, 20, 10, 10,
            5, 5, 10, 25, 25, 10, 5, 5,
            0, 0, 0, 20, 20, 0, 0, 0,
            5, -5, -10, 0, 0, -10, -5, 5,
            5, 10, 10, -20, -20, 10, 10, 5,
            0, 0, 0, 0, 0, 0, 0, 0};
    static final int[] PAWN_EG = {
            0, 0, 0, 0, 0, 0, 0, 0,
            80, 80, 80, 80, 80, 80, 80, 80,
            50, 50, 50, 50, 50, 50, 50, 50,
            30, 30, 30, 30, 30, 30, 30, 30,
            15, 15, 15, 15, 15, 15, 15, 15,
            5, 5, 5, 5, 5, 5, 5, 5,
            0, 0, 0, 0, 0, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0};
    static final int[] KNIGHT_T = {
            -50, -40, -30, -30, -30, -30, -40, -50,
            -40, -20, 0, 0, 0, 0, -20, -40,
            -30, 0, 10, 15, 15, 10, 0, -30,
            -30, 5, 15, 20, 20, 15, 5, -30,
            -30, 0, 15, 20, 20, 15, 0, -30,
            -30, 5, 10, 15, 15, 10, 5, -30,
            -40, -20, 0, 5, 5, 0, -20, -40,
            -50, -40, -30, -30, -30, -30, -40, -50};
    static final int[] BISHOP_T = {
            -20, -10, -10, -10, -10, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 10, 10, 5, 0, -10,
            -10, 5, 5, 10, 10, 5, 5, -10,
            -10, 0, 10, 10, 10, 10, 0, -10,
            -10, 10, 10, 10, 10, 10, 10, -10,
            -10, 5, 0, 0, 0, 0, 5, -10,
            -20, -10, -10, -10, -10, -10, -10, -20};
    static final int[] ROOK_T = {
            0, 0, 0, 0, 0, 0, 0, 0,
            5, 10, 10, 10, 10, 10, 10, 5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            0, 0, 0, 5, 5, 0, 0, 0};
    static final int[] QUEEN_T = {
            -20, -10, -10, -5, -5, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 5, 5, 5, 0, -10,
            -5, 0, 5, 5, 5, 5, 0, -5,
            0, 0, 5, 5, 5, 5, 0, -5,
            -10, 5, 5, 5, 5, 5, 0, -10,
            -10, 0, 5, 0, 0, 0, 0, -10,
            -20, -10, -10, -5, -5, -10, -10, -20};
    static final int[] KING_MG = {
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -10, -20, -20, -20, -20, -20, -20, -10,
            20, 20, 0, 0, 0, 0, 20, 20,
            20, 30, 10, 0, 0, 10, 30, 20};
    static final int[] KING_EG = {
            -50, -40, -30, -20, -20, -30, -40, -50,
            -30, -20, -10, 0, 0, -10, -20, -30,
            -30, -10, 20, 30, 30, 20, -10, -30,
            -30, -10, 30, 40, 40, 30, -10, -30,
            -30, -10, 30, 40, 40, 30, -10, -30,
            -30, -10, 20, 30, 30, 20, -10, -30,
            -30, -30, 0, 0, 0, 0, -30, -30,
            -50, -30, -30, -30, -30, -30, -30, -50};

    static final int[][] PST_MG = {PAWN_MG, KNIGHT_T, BISHOP_T, ROOK_T, QUEEN_T, KING_MG};
    static final int[][] PST_EG = {PAWN_EG, KNIGHT_T, BISHOP_T, ROOK_T, QUEEN_T, KING_EG};

    static final int[] PASSED_MG = {0, 5, 10, 15, 30, 55, 90, 0};
    static final int[] PASSED_EG = {0, 10, 20, 35, 60, 100, 160, 0};

    static final long[] FILE_MASK = new long[8];
    static final long[] ADJ_FILES = new long[8];
    static final long[][] PASSED_MASK = new long[2][64];
    static final long[][] SHIELD = new long[2][64];

    static {
        for (int f = 0; f < 8; f++) {
            FILE_MASK[f] = FILE_A << f;
            ADJ_FILES[f] = (f > 0 ? FILE_A << (f - 1) : 0) | (f < 7 ? FILE_A << (f + 1) : 0);
        }
        for (int sq = 0; sq < 64; sq++) {
            int f = file(sq), r = rank(sq);
            long span = FILE_MASK[f] | ADJ_FILES[f];
            long ahead = 0, behind = 0;
            for (int rr = r + 1; rr < 8; rr++) ahead |= RANK_1 << (8 * rr);
            for (int rr = r - 1; rr >= 0; rr--) behind |= RANK_1 << (8 * rr);
            PASSED_MASK[WHITE][sq] = span & ahead;
            PASSED_MASK[BLACK][sq] = span & behind;
            long wShield = 0, bShield = 0;
            for (int rr = r + 1; rr <= Math.min(7, r + 2); rr++) wShield |= span & (RANK_1 << (8 * rr));
            for (int rr = r - 1; rr >= Math.max(0, r - 2); rr--) bShield |= span & (RANK_1 << (8 * rr));
            SHIELD[WHITE][sq] = wShield;
            SHIELD[BLACK][sq] = bShield;
        }
    }

    private static int pstIndex(int color, int sq) {
        return color == WHITE ? (7 - rank(sq)) * 8 + file(sq) : sq;
    }

    /** Bewertung in Centipawns aus Sicht der Partei am Zug. */
    public int evaluate(Board b) {
        int white = evaluateWhite(b);
        return b.side == WHITE ? white : -white;
    }

    /** Nur klassische Terme (ohne Netz), Sicht von Weiß. */
    public int classicalWhite(Board b) {
        if (b.isInsufficientMaterial()) return 0;
        int[] mg = new int[2], eg = new int[2];
        int phase = 0;
        long allPawns = b.pieces[make(WHITE, PAWN)] | b.pieces[make(BLACK, PAWN)];
        long[] attacked = new long[2];
        int[] kingAttack = new int[2];
        int[] kingSq = {b.kingSquare(WHITE), b.kingSquare(BLACK)};

        for (int c = 0; c < 2; c++) {
            int them = c ^ 1;
            long own = b.occ[c];
            long kingZone = KING_ATT[kingSq[them]] | bit(kingSq[them]);
            for (int t = 0; t < 6; t++) {
                long bb = b.pieces[make(c, t)];
                while (bb != 0) {
                    int sq = lsb(bb);
                    bb &= bb - 1;
                    int idx = pstIndex(c, sq);
                    mg[c] += MG_VAL[t] + PST_MG[t][idx];
                    eg[c] += EG_VAL[t] + PST_EG[t][idx];
                    phase += PHASE[t];
                    long att;
                    switch (t) {
                        case KNIGHT -> {
                            att = KNIGHT_ATT[sq];
                            int mob = count(att & ~own);
                            mg[c] += 4 * (mob - 4);
                            eg[c] += 4 * (mob - 4);
                        }
                        case BISHOP -> {
                            att = bishopAttacks(sq, b.all);
                            int mob = count(att & ~own);
                            mg[c] += 5 * (mob - 6);
                            eg[c] += 5 * (mob - 6);
                        }
                        case ROOK -> {
                            att = rookAttacks(sq, b.all);
                            int mob = count(att & ~own);
                            mg[c] += 2 * (mob - 7);
                            eg[c] += 4 * (mob - 7);
                            long fm = FILE_MASK[file(sq)];
                            if ((fm & allPawns) == 0) { mg[c] += 25; eg[c] += 10; }
                            else if ((fm & b.pieces[make(c, PAWN)]) == 0) { mg[c] += 12; eg[c] += 8; }
                            if (rank(sq) == (c == WHITE ? 6 : 1)) { mg[c] += 10; eg[c] += 20; }
                        }
                        case QUEEN -> {
                            att = queenAttacks(sq, b.all);
                            int mob = count(att & ~own);
                            mg[c] += (mob - 13);
                            eg[c] += 2 * (mob - 13);
                        }
                        case PAWN -> {
                            att = PAWN_ATTACKS[c][sq];
                            long myPawns = b.pieces[make(c, PAWN)];
                            long theirPawns = b.pieces[make(them, PAWN)];
                            int f = file(sq);
                            if ((ADJ_FILES[f] & myPawns) == 0) { mg[c] -= 10; eg[c] -= 15; }
                            if ((PASSED_MASK[c][sq] & FILE_MASK[f] & myPawns) != 0) { mg[c] -= 10; eg[c] -= 20; }
                            if ((PASSED_MASK[c][sq] & theirPawns) == 0
                                    && (PASSED_MASK[c][sq] & FILE_MASK[f] & myPawns) == 0) {
                                int rr = c == WHITE ? rank(sq) : 7 - rank(sq);
                                mg[c] += PASSED_MG[rr];
                                eg[c] += PASSED_EG[rr];
                                // freier Weg / Königsabstand im Endspiel
                                int stop = sq + (c == WHITE ? 8 : -8);
                                if (stop >= 0 && stop < 64 && b.mailbox[stop] == -1) eg[c] += PASSED_EG[rr] / 4;
                                eg[c] += 4 * rr * (dist(kingSq[them], stop) - dist(kingSq[c], stop)) / 2;
                            }
                            // geschützter Bauer
                            if ((PAWN_ATTACKS[them][sq] & myPawns) != 0) { mg[c] += 7; eg[c] += 7; }
                        }
                        default -> {
                            att = KING_ATT[sq];
                            if (t == KING) {
                                int shield = count(SHIELD[c][sq] & b.pieces[make(c, PAWN)]);
                                mg[c] += 12 * Math.min(shield, 3);
                            }
                        }
                    }
                    attacked[c] |= att;
                    if (t != KING && t != PAWN && (att & kingZone) != 0) {
                        kingAttack[c] += count(att & kingZone) * (t == QUEEN ? 5 : t == ROOK ? 3 : 2);
                    }
                }
            }
            if (count(b.pieces[make(c, BISHOP)]) >= 2) { mg[c] += 30; eg[c] += 50; }
        }
        for (int c = 0; c < 2; c++) {
            int ka = kingAttack[c];
            mg[c] += ka * ka / 4;
            // hängende Figuren (angegriffen, nicht gedeckt)
        }
        phase = Math.min(phase, 24);
        int mgScore = mg[WHITE] - mg[BLACK];
        int egScore = eg[WHITE] - eg[BLACK];
        int score = (mgScore * phase + egScore * (24 - phase)) / 24;

        // Mop-up: gegnerischen Einzelkönig an den Rand treiben
        for (int c = 0; c < 2; c++) {
            int them = c ^ 1;
            if (b.occ[them] == b.pieces[make(them, KING)] && (mg[c] - mg[them]) > 300) {
                int bonus = 10 * centerDist(kingSq[them]) + 4 * (14 - dist2(kingSq[c], kingSq[them]));
                score += c == WHITE ? bonus : -bonus;
            }
        }
        // Remistendenz: ohne Bauern und kleinem Materialvorteil skalieren
        long wPawns = b.pieces[make(WHITE, PAWN)], bPawns = b.pieces[make(BLACK, PAWN)];
        if (score > 0 && wPawns == 0 && mg[WHITE] - mg[BLACK] < 400) score /= 4;
        if (score < 0 && bPawns == 0 && mg[BLACK] - mg[WHITE] < 400) score /= 4;

        score += b.side == WHITE ? 10 : -10; // Tempo
        return score;
    }

    public int evaluateWhite(Board b) {
        int s = classicalWhite(b);
        if (!PLUGINS.isEmpty() && s != 0) for (EvalPlugin p : PLUGINS) s += p.evaluateWhite(b);
        Network n = network;
        if (n != null && s != 0) s += n.evaluateWhite(b) * networkWeight / 100;
        return s;
    }

    private static int dist(int a, int b) {
        if (a < 0 || a > 63 || b < 0 || b > 63) return 0;
        return Math.max(Math.abs(file(a) - file(b)), Math.abs(rank(a) - rank(b)));
    }

    private static int dist2(int a, int b) {
        return Math.abs(file(a) - file(b)) + Math.abs(rank(a) - rank(b));
    }

    private static int centerDist(int sq) {
        int f = file(sq), r = rank(sq);
        return Math.max(3 - f, f - 4) + Math.max(3 - r, r - 4);
    }

}
