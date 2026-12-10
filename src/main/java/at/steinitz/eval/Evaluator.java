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

    static final int[] PHASE = {0, 1, 1, 2, 4, 0};
    private static final int[] MG = EvalWeights.MG, EG = EvalWeights.EG;

    static final long[] FILE_MASK = new long[8];
    static final long[] ADJ_FILES = new long[8];
    static final long[][] PASSED_MASK = new long[2][64];
    static final long[][] SHIELD = new long[2][64];
    static final long[] SPACE_MASK = {
            (FILE_A << 2 | FILE_A << 3 | FILE_A << 4 | FILE_A << 5) & (RANK_1 << 8 | RANK_1 << 16 | RANK_1 << 24),
            (FILE_A << 2 | FILE_A << 3 | FILE_A << 4 | FILE_A << 5) & (RANK_1 << 48 | RANK_1 << 40 | RANK_1 << 32)};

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
        return classical(b, null);
    }

    /**
     * Ergebnis einer Merkmalsaufzeichnung für das Texel-Tuning: Koeffizienten je Parameter (Weiß minus Schwarz),
     * Spielphase (0–24) und ob die Bewertung rein linear ist (keine Mop-up-/Remisskalierung).
     */
    public record Trace(double[] coef, int phase, boolean linear) { }

    /** Aktuelle Gewichte (Kopie): [0] Mittelspiel, [1] Endspiel. */
    public static int[][] weights() { return new int[][]{MG.clone(), EG.clone()}; }

    /** Zeichnet die Merkmale einer Stellung auf (nur für Werkzeuge, nicht in der Suche). */
    public static Trace trace(Board b) {
        double[] t = new double[EvalParams.COUNT];
        int[] info = new int[2];
        classical(b, t, info);
        return new Trace(t, info[0], info[1] == 1);
    }

    private static int classical(Board b, double[] tr) {
        return classical(b, tr, null);
    }

    private static final class Acc {
        final int[] mg = new int[2], eg = new int[2];
        final double[] tr;
        Acc(double[] tr) { this.tr = tr; }
        void add(int c, int idx, int n) {
            mg[c] += MG[idx] * n;
            eg[c] += EG[idx] * n;
            if (tr != null) tr[idx] += c == WHITE ? n : -n;
        }
    }

    private static int classical(Board b, double[] tr, int[] info) {
        if (b.isInsufficientMaterial()) {
            if (info != null) { info[0] = 0; info[1] = 0; }
            return 0;
        }
        Acc a = new Acc(tr);
        int phase = 0;
        long[] pawns = {b.pieces[make(WHITE, PAWN)], b.pieces[make(BLACK, PAWN)]};
        long allPawns = pawns[WHITE] | pawns[BLACK];
        long[] pawnAtt = {((pawns[WHITE] & ~FILE_A) << 7) | ((pawns[WHITE] & ~FILE_H) << 9),
                ((pawns[BLACK] & ~FILE_A) >>> 9) | ((pawns[BLACK] & ~FILE_H) >>> 7)};
        long[] attacked = {pawnAtt[WHITE], pawnAtt[BLACK]};
        long[][] attBy = new long[2][6];
        attBy[WHITE][PAWN] = pawnAtt[WHITE];
        attBy[BLACK][PAWN] = pawnAtt[BLACK];
        int[] kingAttack = new int[2];
        int[] kingSq = {b.kingSquare(WHITE), b.kingSquare(BLACK)};
        int[] matMg = new int[2];
        long[] passers = new long[2];

        for (int c = 0; c < 2; c++) {
            int them = c ^ 1;
            long own = b.occ[c];
            long mobArea = ~own & ~pawnAtt[them];
            long kingZone = KING_ATT[kingSq[them]] | bit(kingSq[them]);
            long myPawns = pawns[c], theirPawns = pawns[them];
            for (int t = 0; t < 6; t++) {
                long bb = b.pieces[make(c, t)];
                while (bb != 0) {
                    int sq = lsb(bb);
                    bb &= bb - 1;
                    a.add(c, EvalParams.MATERIAL + t, 1);
                    a.add(c, EvalParams.PST + t * 64 + pstIndex(c, sq), 1);
                    matMg[c] += MG[EvalParams.MATERIAL + t];
                    phase += PHASE[t];
                    int f = file(sq);
                    int rr = c == WHITE ? rank(sq) : 7 - rank(sq);
                    long att;
                    switch (t) {
                        case KNIGHT -> {
                            att = KNIGHT_ATT[sq];
                            a.add(c, EvalParams.MOB_KNIGHT + count(att & mobArea), 1);
                            if (outpost(c, sq, f, rr, pawnAtt, theirPawns)) a.add(c, EvalParams.OUTPOST_KNIGHT, 1);
                        }
                        case BISHOP -> {
                            att = bishopAttacks(sq, b.all);
                            a.add(c, EvalParams.MOB_BISHOP + count(att & mobArea), 1);
                            if (outpost(c, sq, f, rr, pawnAtt, theirPawns)) a.add(c, EvalParams.OUTPOST_BISHOP, 1);
                            long color = (LIGHT_SQUARES & bit(sq)) != 0 ? LIGHT_SQUARES : ~LIGHT_SQUARES;
                            a.add(c, EvalParams.BISHOP_PAWNS, count(myPawns & color));
                        }
                        case ROOK -> {
                            att = rookAttacks(sq, b.all);
                            a.add(c, EvalParams.MOB_ROOK + count(att & mobArea), 1);
                            long fm = FILE_MASK[f];
                            if ((fm & allPawns) == 0) a.add(c, EvalParams.ROOK_OPEN, 1);
                            else if ((fm & myPawns) == 0) a.add(c, EvalParams.ROOK_SEMI, 1);
                            if (rr == 6) a.add(c, EvalParams.ROOK_7TH, 1);
                        }
                        case QUEEN -> {
                            att = queenAttacks(sq, b.all);
                            a.add(c, EvalParams.MOB_QUEEN + count(att & mobArea), 1);
                        }
                        case PAWN -> {
                            att = PAWN_ATTACKS[c][sq];
                            if ((ADJ_FILES[f] & myPawns) == 0) a.add(c, EvalParams.ISOLATED, 1);
                            if ((PASSED_MASK[c][sq] & FILE_MASK[f] & myPawns) != 0) a.add(c, EvalParams.DOUBLED, 1);
                            if ((PASSED_MASK[c][sq] & theirPawns) == 0 && (PASSED_MASK[c][sq] & FILE_MASK[f] & myPawns) == 0) {
                                passers[c] |= bit(sq);
                                a.add(c, EvalParams.PASSED + rr, 1);
                                int stop = sq + (c == WHITE ? 8 : -8);
                                if (stop >= 0 && stop < 64) {
                                    if (b.mailbox[stop] == -1) a.add(c, EvalParams.PASSED_FREE + rr, 1);
                                    else if ((b.occ[them] & bit(stop)) != 0) a.add(c, EvalParams.PASSED_BLOCKED + rr, 1);
                                    a.add(c, EvalParams.PASSED_KING_THEM + rr, dist(kingSq[them], stop));
                                    a.add(c, EvalParams.PASSED_KING_US + rr, dist(kingSq[c], stop));
                                }
                                long behind = PASSED_MASK[them][sq] & FILE_MASK[f];
                                if ((rookAttacks(sq, b.all) & behind & b.pieces[make(c, ROOK)]) != 0)
                                    a.add(c, EvalParams.ROOK_BEHIND_PASSER, 1);
                            }
                            if ((PAWN_ATTACKS[them][sq] & myPawns) != 0) a.add(c, EvalParams.PROTECTED, 1);
                        }
                        default -> {
                            att = KING_ATT[sq];
                            a.add(c, EvalParams.SHIELD + Math.min(count(SHIELD[c][sq] & myPawns), 3), 1);
                            long fm = FILE_MASK[f];
                            if ((fm & myPawns) == 0) a.add(c, (fm & theirPawns) == 0 ? EvalParams.KING_OPEN_FILE : EvalParams.KING_SEMI_FILE, 1);
                        }
                    }
                    attacked[c] |= att;
                    if (t != PAWN) attBy[c][t] |= att;
                    if (t != KING && t != PAWN && (att & kingZone) != 0)
                        kingAttack[c] += count(att & kingZone) * (t == QUEEN ? 5 : t == ROOK ? 3 : 2);
                }
            }
            if (count(b.pieces[make(c, BISHOP)]) >= 2) a.add(c, EvalParams.BISHOP_PAIR, 1);
            a.add(c, EvalParams.SPACE, count(SPACE_MASK[c] & ~pawnAtt[them] & ~myPawns));
        }
        for (int c = 0; c < 2; c++) {
            int them = c ^ 1;
            a.add(c, EvalParams.KING_ATTACK + Math.min(kingAttack[c], EvalParams.KING_ATTACK_SIZE - 1), 1);
            // Drohungen
            long minorAtt = attBy[c][KNIGHT] | attBy[c][BISHOP];
            for (int t = KNIGHT; t <= QUEEN; t++) {
                long victims = b.pieces[make(them, t)];
                if (victims == 0) continue;
                a.add(c, EvalParams.THREAT_BY_PAWN + t, count(pawnAtt[c] & victims));
                a.add(c, EvalParams.THREAT_BY_MINOR + t, count(minorAtt & victims));
                a.add(c, EvalParams.THREAT_BY_ROOK + t, count(attBy[c][ROOK] & victims));
            }
            a.add(c, EvalParams.THREAT_BY_MINOR + PAWN, count(minorAtt & pawns[them] & ~attacked[them]));
            long pieces = b.occ[them] & ~pawns[them] & ~b.pieces[make(them, KING)];
            a.add(c, EvalParams.HANGING, count(attacked[c] & ~attacked[them] & pieces));
            // sichere Schachgebote
            int ks = kingSq[them];
            long safe = ~b.occ[c] & ~attacked[them];
            long rookChecks = rookAttacks(ks, b.all), bishopChecks = bishopAttacks(ks, b.all);
            if ((attBy[c][KNIGHT] & KNIGHT_ATT[ks] & safe) != 0) a.add(c, EvalParams.SAFE_CHECK + KNIGHT, 1);
            if ((attBy[c][BISHOP] & bishopChecks & safe) != 0) a.add(c, EvalParams.SAFE_CHECK + BISHOP, 1);
            if ((attBy[c][ROOK] & rookChecks & safe) != 0) a.add(c, EvalParams.SAFE_CHECK + ROOK, 1);
            if ((attBy[c][QUEEN] & (rookChecks | bishopChecks) & safe) != 0) a.add(c, EvalParams.SAFE_CHECK + QUEEN, 1);
        }
        a.add(b.side, EvalParams.TEMPO, 1);

        phase = Math.min(phase, 24);
        int mgScore = a.mg[WHITE] - a.mg[BLACK];
        int egScore = a.eg[WHITE] - a.eg[BLACK];
        int score = (mgScore * phase + egScore * (24 - phase)) / 24;
        boolean linear = true;

        // Mop-up: gegnerischen Einzelkönig an den Rand treiben
        for (int c = 0; c < 2; c++) {
            int them = c ^ 1;
            if (b.occ[them] == b.pieces[make(them, KING)] && matMg[c] - matMg[them] > 300) {
                int bonus = 10 * centerDist(kingSq[them]) + 4 * (14 - dist2(kingSq[c], kingSq[them]));
                score += c == WHITE ? bonus : -bonus;
                linear = false;
            }
        }
        // Remistendenz: ohne Bauern und kleinem Materialvorteil skalieren
        if (score > 0 && pawns[WHITE] == 0 && matMg[WHITE] - matMg[BLACK] < 400) { score /= 4; linear = false; }
        if (score < 0 && pawns[BLACK] == 0 && matMg[BLACK] - matMg[WHITE] < 400) { score /= 4; linear = false; }
        if (info != null) { info[0] = phase; info[1] = linear ? 1 : 0; }
        return score;
    }

    /** Vorposten: relative Reihe 4–6, von eigenem Bauern gedeckt, von gegnerischen Bauern nicht mehr angreifbar. */
    private static boolean outpost(int c, int sq, int f, int rr, long[] pawnAtt, long theirPawns) {
        return rr >= 3 && rr <= 5 && (pawnAtt[c] & bit(sq)) != 0 && (PASSED_MASK[c][sq] & ADJ_FILES[f] & theirPawns) == 0;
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
