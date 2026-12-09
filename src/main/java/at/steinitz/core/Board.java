package at.steinitz.core;

import static at.steinitz.core.Bits.*;
import static at.steinitz.core.Piece.*;

import java.util.Arrays;

/**
 * Brettrepräsentation mit Bitboards + Mailbox, Make/Unmake, legaler Zuggenerator,
 * Polyglot-kompatibles Zobrist-Hashing und Remis-Erkennung.
 * Nicht thread-sicher: jeder Such-Thread arbeitet auf einer eigenen Kopie ({@link #copy()}).
 */
public final class Board {
    public static final String START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    public static final int WK_CASTLE = 1, WQ_CASTLE = 2, BK_CASTLE = 4, BQ_CASTLE = 8;

    public final long[] pieces = new long[12];
    public final long[] occ = new long[2];
    public long all;
    public final int[] mailbox = new int[64];
    public int side;
    public int castling;
    public int epSquare = -1;
    public int halfmove;
    public int fullmove = 1;
    public long hash;

    // Undo-Stapel
    private int ply;
    private long[] hHash = new long[512];
    private int[] hCastle = new int[512];
    private int[] hEp = new int[512];
    private int[] hHalf = new int[512];
    private int[] hCaptured = new int[512];
    private int[] hMove = new int[512];

    private static final int[] CASTLE_MASK = new int[64];

    static {
        Arrays.fill(CASTLE_MASK, 15);
        CASTLE_MASK[0] = 15 & ~WQ_CASTLE;
        CASTLE_MASK[7] = 15 & ~WK_CASTLE;
        CASTLE_MASK[4] = 15 & ~(WK_CASTLE | WQ_CASTLE);
        CASTLE_MASK[56] = 15 & ~BQ_CASTLE;
        CASTLE_MASK[63] = 15 & ~BK_CASTLE;
        CASTLE_MASK[60] = 15 & ~(BK_CASTLE | BQ_CASTLE);
    }

    public Board() { setFen(START_FEN); }

    public Board(String fen) { setFen(fen); }

    // ------------------------------------------------------------------ Zobrist (Polyglot)

    public static long pieceKey(int piece, int sq) {
        int kind = 2 * type(piece) + (color(piece) == WHITE ? 1 : 0);
        return PolyglotRandom.R[64 * kind + sq];
    }

    private static long castleKey(int rights) {
        long k = 0;
        if ((rights & WK_CASTLE) != 0) k ^= PolyglotRandom.R[768];
        if ((rights & WQ_CASTLE) != 0) k ^= PolyglotRandom.R[769];
        if ((rights & BK_CASTLE) != 0) k ^= PolyglotRandom.R[770];
        if ((rights & BQ_CASTLE) != 0) k ^= PolyglotRandom.R[771];
        return k;
    }

    private static final long SIDE_KEY = PolyglotRandom.R[780];

    /** EP-Schlüssel nur, wenn ein Bauer der Partei am Zug das EP-Feld schlagen kann (Polyglot-Regel). */
    private long epKey() {
        if (epSquare < 0) return 0;
        if ((PAWN_ATTACKS[side ^ 1][epSquare] & pieces[make(side, PAWN)]) == 0) return 0;
        return PolyglotRandom.R[772 + file(epSquare)];
    }

    public long computeHash() {
        long h = 0;
        for (int sq = 0; sq < 64; sq++) if (mailbox[sq] != NONE) h ^= pieceKey(mailbox[sq], sq);
        h ^= castleKey(castling);
        h ^= epKey();
        if (side == WHITE) h ^= SIDE_KEY;
        return h;
    }

    // ------------------------------------------------------------------ FEN

    public void setFen(String fen) {
        String[] p = fen.trim().split("\\s+");
        if (p.length < 4) throw new IllegalArgumentException("Ungültige FEN: " + fen);
        Arrays.fill(pieces, 0);
        Arrays.fill(occ, 0);
        Arrays.fill(mailbox, NONE);
        all = 0;
        int r = 7, f = 0;
        for (char c : p[0].toCharArray()) {
            if (c == '/') { r--; f = 0; continue; }
            if (Character.isDigit(c)) { f += c - '0'; continue; }
            int pc = Piece.fromFenChar(c);
            if (pc == NONE || r < 0 || f > 7) throw new IllegalArgumentException("Ungültige FEN: " + fen);
            put(pc, r * 8 + f);
            f++;
        }
        if (Long.bitCount(pieces[make(WHITE, KING)]) != 1 || Long.bitCount(pieces[make(BLACK, KING)]) != 1)
            throw new IllegalArgumentException("FEN braucht genau einen König pro Seite: " + fen);
        side = p[1].equals("w") ? WHITE : BLACK;
        castling = 0;
        for (char c : p[2].toCharArray()) {
            switch (c) {
                case 'K' -> castling |= WK_CASTLE;
                case 'Q' -> castling |= WQ_CASTLE;
                case 'k' -> castling |= BK_CASTLE;
                case 'q' -> castling |= BQ_CASTLE;
                default -> { }
            }
        }
        // Rochaderechte nur behalten, wenn König/Turm tatsächlich stehen
        if (mailbox[4] != make(WHITE, KING)) castling &= ~(WK_CASTLE | WQ_CASTLE);
        if (mailbox[60] != make(BLACK, KING)) castling &= ~(BK_CASTLE | BQ_CASTLE);
        if (mailbox[7] != make(WHITE, ROOK)) castling &= ~WK_CASTLE;
        if (mailbox[0] != make(WHITE, ROOK)) castling &= ~WQ_CASTLE;
        if (mailbox[63] != make(BLACK, ROOK)) castling &= ~BK_CASTLE;
        if (mailbox[56] != make(BLACK, ROOK)) castling &= ~BQ_CASTLE;
        epSquare = p[3].equals("-") ? -1 : parseSquare(p[3]);
        halfmove = p.length > 4 ? Integer.parseInt(p[4]) : 0;
        fullmove = p.length > 5 ? Math.max(1, Integer.parseInt(p[5])) : 1;
        ply = 0;
        hash = computeHash();
    }

    public String fen() {
        StringBuilder sb = new StringBuilder();
        for (int r = 7; r >= 0; r--) {
            int empty = 0;
            for (int f = 0; f < 8; f++) {
                int pc = mailbox[r * 8 + f];
                if (pc == NONE) { empty++; continue; }
                if (empty > 0) { sb.append(empty); empty = 0; }
                sb.append(Piece.fenChar(pc));
            }
            if (empty > 0) sb.append(empty);
            if (r > 0) sb.append('/');
        }
        sb.append(side == WHITE ? " w " : " b ");
        String c = ((castling & WK_CASTLE) != 0 ? "K" : "") + ((castling & WQ_CASTLE) != 0 ? "Q" : "")
                + ((castling & BK_CASTLE) != 0 ? "k" : "") + ((castling & BQ_CASTLE) != 0 ? "q" : "");
        sb.append(c.isEmpty() ? "-" : c).append(' ');
        sb.append(epSquare < 0 ? "-" : squareName(epSquare));
        sb.append(' ').append(halfmove).append(' ').append(fullmove);
        return sb.toString();
    }

    public Board copy() {
        Board b = new Board(fen());
        // Historie für Wiederholungserkennung übernehmen
        b.ply = ply;
        b.hHash = hHash.clone();
        b.hCastle = hCastle.clone();
        b.hEp = hEp.clone();
        b.hHalf = hHalf.clone();
        b.hCaptured = hCaptured.clone();
        b.hMove = hMove.clone();
        return b;
    }

    // ------------------------------------------------------------------ Figuren setzen

    private void put(int pc, int sq) {
        long b = bit(sq);
        pieces[pc] |= b;
        occ[color(pc)] |= b;
        all |= b;
        mailbox[sq] = pc;
    }

    private void remove(int sq) {
        int pc = mailbox[sq];
        long b = ~bit(sq);
        pieces[pc] &= b;
        occ[color(pc)] &= b;
        all &= b;
        mailbox[sq] = NONE;
    }

    private void movePiece(int from, int to) {
        int pc = mailbox[from];
        long ft = bit(from) | bit(to);
        pieces[pc] ^= ft;
        occ[color(pc)] ^= ft;
        all ^= ft;
        mailbox[from] = NONE;
        mailbox[to] = pc;
    }

    // ------------------------------------------------------------------ Angriffe

    public int kingSquare(int color) { return lsb(pieces[make(color, KING)]); }

    public long attackersTo(int sq, long occupancy) {
        return (PAWN_ATTACKS[BLACK][sq] & pieces[make(WHITE, PAWN)])
                | (PAWN_ATTACKS[WHITE][sq] & pieces[make(BLACK, PAWN)])
                | (KNIGHT_ATT[sq] & (pieces[make(WHITE, KNIGHT)] | pieces[make(BLACK, KNIGHT)]))
                | (KING_ATT[sq] & (pieces[make(WHITE, KING)] | pieces[make(BLACK, KING)]))
                | (bishopAttacks(sq, occupancy) & (pieces[make(WHITE, BISHOP)] | pieces[make(BLACK, BISHOP)]
                | pieces[make(WHITE, QUEEN)] | pieces[make(BLACK, QUEEN)]))
                | (rookAttacks(sq, occupancy) & (pieces[make(WHITE, ROOK)] | pieces[make(BLACK, ROOK)]
                | pieces[make(WHITE, QUEEN)] | pieces[make(BLACK, QUEEN)]));
    }

    public boolean isAttacked(int sq, int byColor, long occupancy) {
        int o = byColor * 6;
        if ((PAWN_ATTACKS[byColor ^ 1][sq] & pieces[o + PAWN]) != 0) return true;
        if ((KNIGHT_ATT[sq] & pieces[o + KNIGHT]) != 0) return true;
        if ((KING_ATT[sq] & pieces[o + KING]) != 0) return true;
        long q = pieces[o + QUEEN];
        if ((bishopAttacks(sq, occupancy) & (pieces[o + BISHOP] | q)) != 0) return true;
        return (rookAttacks(sq, occupancy) & (pieces[o + ROOK] | q)) != 0;
    }

    public long checkers() {
        return attackersTo(kingSquare(side), all) & occ[side ^ 1];
    }

    public boolean inCheck() {
        return isAttacked(kingSquare(side), side ^ 1, all);
    }

    /** Gefesselte eigene Figuren der Partei am Zug. */
    public long pinned() {
        int ksq = kingSquare(side);
        int them = side ^ 1;
        long snipers = (rookAttacks(ksq, 0) & (pieces[make(them, ROOK)] | pieces[make(them, QUEEN)]))
                | (bishopAttacks(ksq, 0) & (pieces[make(them, BISHOP)] | pieces[make(them, QUEEN)]));
        long pinned = 0;
        while (snipers != 0) {
            int s = lsb(snipers);
            snipers &= snipers - 1;
            long between = BETWEEN[ksq][s] & all;
            if (Long.bitCount(between) == 1 && (between & occ[side]) != 0) pinned |= between;
        }
        return pinned;
    }

    // ------------------------------------------------------------------ Make / Unmake

    private void ensureCapacity() {
        if (ply + 1 >= hHash.length) {
            int n = hHash.length * 2;
            hHash = Arrays.copyOf(hHash, n);
            hCastle = Arrays.copyOf(hCastle, n);
            hEp = Arrays.copyOf(hEp, n);
            hHalf = Arrays.copyOf(hHalf, n);
            hCaptured = Arrays.copyOf(hCaptured, n);
            hMove = Arrays.copyOf(hMove, n);
        }
    }

    public void makeMove(int m) {
        ensureCapacity();
        hHash[ply] = hash;
        hCastle[ply] = castling;
        hEp[ply] = epSquare;
        hHalf[ply] = halfmove;
        hMove[ply] = m;

        int from = Move.from(m), to = Move.to(m), flag = Move.flag(m);
        int pc = mailbox[from];
        int us = side, them = us ^ 1;
        int captured = NONE;

        long h = hash ^ epKey() ^ castleKey(castling);
        halfmove++;

        if (flag == Move.EN_PASSANT) {
            int capSq = to + (us == WHITE ? -8 : 8);
            captured = mailbox[capSq];
            h ^= pieceKey(captured, capSq);
            remove(capSq);
        } else if (mailbox[to] != NONE) {
            captured = mailbox[to];
            h ^= pieceKey(captured, to);
            remove(to);
        }
        if (captured != NONE || type(pc) == PAWN) halfmove = 0;

        h ^= pieceKey(pc, from) ^ pieceKey(pc, to);
        movePiece(from, to);

        if (flag == Move.CASTLE) {
            int rf, rt;
            if (to > from) { rf = from + 3; rt = from + 1; } else { rf = from - 4; rt = from - 1; }
            int rook = mailbox[rf];
            h ^= pieceKey(rook, rf) ^ pieceKey(rook, rt);
            movePiece(rf, rt);
        }
        int promo = Move.promo(m);
        if (promo != 0) {
            int np = make(us, promo);
            h ^= pieceKey(pc, to) ^ pieceKey(np, to);
            remove(to);
            put(np, to);
        }

        castling &= CASTLE_MASK[from] & CASTLE_MASK[to];
        epSquare = flag == Move.DOUBLE_PUSH ? (from + to) / 2 : -1;
        if (us == BLACK) fullmove++;
        side = them;
        h ^= SIDE_KEY;
        h ^= castleKey(castling);
        h ^= epKey();
        hash = h;
        hCaptured[ply] = captured;
        ply++;
    }

    public void unmakeMove() {
        ply--;
        int m = hMove[ply];
        int from = Move.from(m), to = Move.to(m), flag = Move.flag(m);
        side ^= 1;
        int us = side;
        if (us == BLACK) fullmove--;
        if (Move.promo(m) != 0) {
            remove(to);
            put(make(us, PAWN), to);
        }
        movePiece(to, from);
        if (flag == Move.CASTLE) {
            int rf, rt;
            if (to > from) { rf = from + 3; rt = from + 1; } else { rf = from - 4; rt = from - 1; }
            movePiece(rt, rf);
        }
        int captured = hCaptured[ply];
        if (captured != NONE) {
            int capSq = flag == Move.EN_PASSANT ? to + (us == WHITE ? -8 : 8) : to;
            put(captured, capSq);
        }
        castling = hCastle[ply];
        epSquare = hEp[ply];
        halfmove = hHalf[ply];
        hash = hHash[ply];
    }

    public void makeNullMove() {
        ensureCapacity();
        hHash[ply] = hash;
        hCastle[ply] = castling;
        hEp[ply] = epSquare;
        hHalf[ply] = halfmove;
        hMove[ply] = Move.NONE;
        hCaptured[ply] = NONE;
        long h = hash ^ epKey();
        epSquare = -1;
        side ^= 1;
        h ^= SIDE_KEY;
        hash = h;
        halfmove++;
        ply++;
    }

    public void unmakeNullMove() {
        ply--;
        side ^= 1;
        epSquare = hEp[ply];
        halfmove = hHalf[ply];
        hash = hHash[ply];
    }

    /** Anzahl ausgeführter Züge im Undo-Stapel. */
    public int historyPly() { return ply; }

    public int lastMove() { return ply > 0 ? hMove[ply - 1] : Move.NONE; }

    public int capturedAt(int idx) { return hCaptured[idx]; }

    /** Zobrist-Schlüssel der Stellung vor Halbzug {@code idx} der Historie (0 = Ausgangsstellung). */
    public long hashAt(int idx) { return hHash[idx]; }

    public int moveAt(int idx) { return hMove[idx]; }

    // ------------------------------------------------------------------ Remis

    /** Wiederholung seit der letzten irreversiblen Aktion; count = benötigte frühere Vorkommen. */
    public boolean isRepetition(int count) {
        int found = 0;
        int limit = Math.min(halfmove, ply);
        for (int i = 4; i <= limit; i += 2) {
            if (hHash[ply - i] == hash && ++found >= count) return true;
        }
        return false;
    }

    public boolean isFiftyMoveDraw() { return halfmove >= 100; }

    /** Tote Stellung (ungenügendes Material): K-K, K+L-K, K+S-K, K+L-K+L mit gleichfarbigen Läufern. */
    public boolean isInsufficientMaterial() {
        long heavy = pieces[make(WHITE, PAWN)] | pieces[make(BLACK, PAWN)] | pieces[make(WHITE, ROOK)]
                | pieces[make(BLACK, ROOK)] | pieces[make(WHITE, QUEEN)] | pieces[make(BLACK, QUEEN)];
        if (heavy != 0) return false;
        long knights = pieces[make(WHITE, KNIGHT)] | pieces[make(BLACK, KNIGHT)];
        long bishops = pieces[make(WHITE, BISHOP)] | pieces[make(BLACK, BISHOP)];
        int minors = count(knights) + count(bishops);
        if (minors <= 1) return true;
        if (knights == 0) {
            return (bishops & LIGHT_SQUARES) == 0 || (bishops & ~LIGHT_SQUARES) == 0;
        }
        return false;
    }

    // ------------------------------------------------------------------ Zuggenerator

    /** Erzeugt alle legalen Züge. Gibt die Anzahl zurück. */
    public int generateLegal(int[] out) { return generate(out, false); }

    /** Erzeugt legale Schlagzüge und Umwandlungen (für die Ruhesuche). */
    public int generateCaptures(int[] out) { return generate(out, true); }

    public int[] legalMoves() {
        int[] buf = new int[256];
        int n = generateLegal(buf);
        return Arrays.copyOf(buf, n);
    }

    private int generate(int[] out, boolean capturesOnly) {
        int us = side, them = us ^ 1;
        int ksq = kingSquare(us);
        long checkers = attackersTo(ksq, all) & occ[them];
        long pinned = pinned();
        long ownOcc = occ[us], enemy = occ[them];
        int n = 0;

        // Königszüge
        long kTargets = KING_ATT[ksq] & ~ownOcc;
        if (capturesOnly) kTargets &= enemy;
        long occNoK = all ^ bit(ksq);
        while (kTargets != 0) {
            int to = lsb(kTargets);
            kTargets &= kTargets - 1;
            if (!isAttacked(to, them, occNoK)) out[n++] = Move.of(ksq, to);
        }
        if (Long.bitCount(checkers) > 1) return n;

        long targetMask;
        if (checkers != 0) {
            int c = lsb(checkers);
            targetMask = checkers | BETWEEN[ksq][c];
        } else {
            targetMask = ~0L;
        }
        long moveMask = capturesOnly ? (enemy & targetMask) : (~ownOcc & targetMask);

        // Rochade
        if (!capturesOnly && checkers == 0) {
            if (us == WHITE) {
                if ((castling & WK_CASTLE) != 0 && (all & 0x60L) == 0
                        && !isAttacked(5, them, all) && !isAttacked(6, them, all)) out[n++] = Move.of(4, 6, 0, Move.CASTLE);
                if ((castling & WQ_CASTLE) != 0 && (all & 0x0EL) == 0
                        && !isAttacked(3, them, all) && !isAttacked(2, them, all)) out[n++] = Move.of(4, 2, 0, Move.CASTLE);
            } else {
                if ((castling & BK_CASTLE) != 0 && (all & 0x6000000000000000L) == 0
                        && !isAttacked(61, them, all) && !isAttacked(62, them, all)) out[n++] = Move.of(60, 62, 0, Move.CASTLE);
                if ((castling & BQ_CASTLE) != 0 && (all & 0x0E00000000000000L) == 0
                        && !isAttacked(59, them, all) && !isAttacked(58, them, all)) out[n++] = Move.of(60, 58, 0, Move.CASTLE);
            }
        }

        int o = us * 6;
        // Springer (gefesselte Springer können nie ziehen)
        long bb = pieces[o + KNIGHT] & ~pinned;
        while (bb != 0) {
            int from = lsb(bb);
            bb &= bb - 1;
            long t = KNIGHT_ATT[from] & moveMask;
            while (t != 0) { int to = lsb(t); t &= t - 1; out[n++] = Move.of(from, to); }
        }
        // Läufer/Damen diagonal, Türme/Damen gerade
        bb = pieces[o + BISHOP] | pieces[o + QUEEN];
        while (bb != 0) {
            int from = lsb(bb);
            bb &= bb - 1;
            long t = bishopAttacks(from, all) & moveMask;
            if ((pinned & bit(from)) != 0) t &= LINE[ksq][from];
            while (t != 0) { int to = lsb(t); t &= t - 1; out[n++] = Move.of(from, to); }
        }
        bb = pieces[o + ROOK] | pieces[o + QUEEN];
        while (bb != 0) {
            int from = lsb(bb);
            bb &= bb - 1;
            long t = rookAttacks(from, all) & moveMask;
            if ((pinned & bit(from)) != 0) t &= LINE[ksq][from];
            while (t != 0) { int to = lsb(t); t &= t - 1; out[n++] = Move.of(from, to); }
        }

        // Bauern
        long pawns = pieces[o + PAWN];
        int up = us == WHITE ? 8 : -8;
        long promoRank = us == WHITE ? RANK_8 : RANK_1;
        long empty = ~all;
        while (pawns != 0) {
            int from = lsb(pawns);
            pawns &= pawns - 1;
            long pinMask = (pinned & bit(from)) != 0 ? LINE[ksq][from] : ~0L;
            // Schläge
            long caps = PAWN_ATTACKS[us][from] & enemy & targetMask & pinMask;
            while (caps != 0) {
                int to = lsb(caps);
                caps &= caps - 1;
                if ((bit(to) & promoRank) != 0) n = addPromos(out, n, from, to, capturesOnly);
                else out[n++] = Move.of(from, to);
            }
            // Vorstöße
            int to = from + up;
            if (to >= 0 && to < 64 && (empty & bit(to)) != 0) {
                boolean promo = (bit(to) & promoRank) != 0;
                if ((bit(to) & targetMask & pinMask) != 0) {
                    if (promo) n = addPromos(out, n, from, to, capturesOnly);
                    else if (!capturesOnly) out[n++] = Move.of(from, to);
                }
                if (!capturesOnly) {
                    boolean startRank = us == WHITE ? rank(from) == 1 : rank(from) == 6;
                    int to2 = to + up;
                    if (startRank && (empty & bit(to2)) != 0 && (bit(to2) & targetMask & pinMask) != 0)
                        out[n++] = Move.of(from, to2, 0, Move.DOUBLE_PUSH);
                }
            }
            // En passant
            if (epSquare >= 0 && (PAWN_ATTACKS[us][from] & bit(epSquare)) != 0) {
                int capSq = epSquare - up;
                long occAfter = (all ^ bit(from) ^ bit(capSq)) | bit(epSquare);
                long theirRQ = pieces[make(them, ROOK)] | pieces[make(them, QUEEN)];
                long theirBQ = pieces[make(them, BISHOP)] | pieces[make(them, QUEEN)];
                boolean exposed = (rookAttacks(ksq, occAfter) & theirRQ) != 0
                        || (bishopAttacks(ksq, occAfter) & theirBQ) != 0;
                boolean resolvesCheck = checkers == 0 || (checkers & bit(capSq)) != 0
                        || (targetMask & bit(epSquare)) != 0;
                long knightsPawnsCheck = checkers & ~bit(capSq)
                        & (pieces[make(them, KNIGHT)] | pieces[make(them, PAWN)]);
                if (!exposed && resolvesCheck && knightsPawnsCheck == 0)
                    out[n++] = Move.of(from, epSquare, 0, Move.EN_PASSANT);
            }
        }
        return n;
    }

    private static int addPromos(int[] out, int n, int from, int to, boolean capturesOnly) {
        out[n++] = Move.of(from, to, QUEEN, 0);
        if (!capturesOnly) {
            out[n++] = Move.of(from, to, KNIGHT, 0);
            out[n++] = Move.of(from, to, ROOK, 0);
            out[n++] = Move.of(from, to, BISHOP, 0);
        }
        return n;
    }

    /** Prüft, ob ein (z. B. aus der TT stammender) Zug in dieser Stellung legal ist. */
    public boolean isLegal(int m) {
        if (m == Move.NONE) return false;
        int[] buf = new int[256];
        int n = generateLegal(buf);
        for (int i = 0; i < n; i++) if (buf[i] == m) return true;
        return false;
    }

    /** Findet einen legalen Zug zu einer UCI-Zeichenkette (oder {@link Move#NONE}). */
    public int parseUci(String uci) {
        int[] buf = new int[256];
        int n = generateLegal(buf);
        for (int i = 0; i < n; i++) if (Move.uci(buf[i]).equals(uci)) return buf[i];
        return Move.NONE;
    }

    public boolean isCapture(int m) {
        return mailbox[Move.to(m)] != NONE || Move.flag(m) == Move.EN_PASSANT;
    }

    public int pieceAt(int sq) { return mailbox[sq]; }

    /** Material ohne Könige, für Endspieldatenbank-Prüfung. */
    public int pieceCount() { return Long.bitCount(all); }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int r = 7; r >= 0; r--) {
            for (int f = 0; f < 8; f++) {
                int pc = mailbox[r * 8 + f];
                sb.append(pc == NONE ? '.' : Piece.fenChar(pc)).append(' ');
            }
            sb.append('\n');
        }
        return sb.append(fen()).toString();
    }
}
