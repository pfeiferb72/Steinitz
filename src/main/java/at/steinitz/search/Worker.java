package at.steinitz.search;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.egtb.Tablebase;

import java.util.Arrays;
import java.util.Comparator;

import static at.steinitz.core.Piece.*;
import static at.steinitz.search.Search.*;
import static at.steinitz.search.TranspositionTable.*;

/**
 * Such-Thread (Lazy SMP): eigene Brettkopie, Killer-/History-Tabellen; gemeinsame Transpositionstabelle.
 * Negamax mit PVS, Aspiration Windows, Nullzug, LMR, LMP, Futility/RFP, Razoring, IIR, Schach-Erweiterung,
 * Ruhesuche mit SEE, Endspieldatenbank-Abfrage.
 */
final class Worker {
    private static final int[][] LMR = new int[64][64];

    static {
        for (int d = 1; d < 64; d++)
            for (int m = 1; m < 64; m++)
                LMR[d][m] = (int) (0.75 + Math.log(d) * Math.log(m) / 2.25);
    }

    final Search s;
    final int id;
    Board board;
    long nodes;
    long tbHits;
    int selDepth;
    RootMove[] rootMoves = new RootMove[0];
    int completedDepth;
    int pvIdx;
    int maxDepth;
    int mateLimit;
    int rootDepth;
    SearchListener listener;

    private final int[][] killers = new int[MAX_PLY + 2][2];
    private final int[][] history = new int[12][64];
    private final int[][] counterMoves = new int[12][64];
    private final int[][] pvTable = new int[MAX_PLY + 2][MAX_PLY + 2];
    private final int[] pvLen = new int[MAX_PLY + 2];
    private final int[][] moveBuf = new int[MAX_PLY + 2][256];
    private final int[][] scoreBuf = new int[MAX_PLY + 2][256];
    private final int[][] quietBuf = new int[MAX_PLY + 2][256];
    private final int[] evalStack = new int[MAX_PLY + 2];
    // Fortsetzungs-History: [vorige Figur*64+Zielfeld][Figur*64+Zielfeld]
    private final short[][] contHist = new short[12 * 64][12 * 64];
    private final int[] stackPiece = new int[MAX_PLY + 4];
    private final int[] stackTo = new int[MAX_PLY + 4];
    private final int[] excluded = new int[MAX_PLY + 2];

    Worker(Search s, int id) {
        this.s = s;
        this.id = id;
    }

    void prepare(Board pos, int[] moves, int maxDepth, int mateLimit) {
        board = pos.copy();
        nodes = 0;
        tbHits = 0;
        selDepth = 0;
        completedDepth = 0;
        this.maxDepth = maxDepth;
        this.mateLimit = mateLimit;
        rootMoves = new RootMove[moves.length];
        for (int i = 0; i < moves.length; i++) rootMoves[i] = new RootMove(moves[i]);
        for (int[] k : killers) Arrays.fill(k, 0);
        for (int[] h : history) for (int i = 0; i < 64; i++) h[i] /= 2;
        for (short[] h : contHist) for (int i = 0; i < h.length; i++) h[i] /= 2;
        Arrays.fill(excluded, Move.NONE);
        Arrays.fill(stackPiece, NONE);
        listener = null;
    }

    // ------------------------------------------------------------------ Iterative Deepening

    void iterate() {
        int bestMoveChanges = 0;
        int lastBest = Move.NONE;
        int lastScore = 0;
        int startDepth = id == 0 ? 1 : 1 + (id & 1);
        for (int depth = startDepth; depth <= maxDepth; depth++) {
            // Lazy-SMP-Diversifizierung: Helfer überspringen gelegentlich Tiefen
            if (id > 0 && depth > 2 && ((depth + id) % 4 == 0)) continue;
            rootDepth = depth;
            for (RootMove rm : rootMoves) rm.prevScore = rm.score;
            for (pvIdx = 0; pvIdx < s.effectiveMultiPv && pvIdx < rootMoves.length; pvIdx++) {
                selDepth = 0;
                int prev = rootMoves[pvIdx].prevScore;
                int alpha = -INF, beta = INF, delta = 20;
                if (depth >= 5 && prev > -INF) {
                    alpha = Math.max(prev - delta, -INF);
                    beta = Math.min(prev + delta, INF);
                }
                while (true) {
                    int score = rootSearch(depth, alpha, beta);
                    sortRoot();
                    if (aborted()) break;
                    if (score <= alpha) {
                        beta = (alpha + beta) / 2;
                        alpha = Math.max(score - delta, -INF);
                        if (id == 0 && s.elapsedMs() > 2000) report(depth, 1);
                    } else if (score >= beta) {
                        beta = Math.min(score + delta, INF);
                        if (id == 0 && s.elapsedMs() > 2000) report(depth, 2);
                    } else {
                        break;
                    }
                    delta += delta / 2 + 5;
                }
                sortRoot();
                if (aborted()) break;
            }
            if (aborted()) break;
            // MultiPV: alle angezeigten Zeilen abschließend nach Bewertung ordnen
            int shown = Math.min(s.effectiveMultiPv, rootMoves.length);
            if (shown > 1) Arrays.sort(rootMoves, 0, shown, Comparator.comparingInt((RootMove r) -> -r.score));
            completedDepth = depth;
            if (id == 0) {
                report(depth, 0);
                int best = rootMoves[0].move;
                if (best != lastBest && lastBest != Move.NONE) bestMoveChanges++;
                else bestMoveChanges = Math.max(0, bestMoveChanges - 1);
                int drop = lastScore - rootMoves[0].score;
                lastBest = best;
                lastScore = rootMoves[0].score;
                if (mateLimit > 0 && Math.abs(rootMoves[0].score) >= MATE_BOUND
                        && (MATE - Math.abs(rootMoves[0].score) + 1) / 2 <= mateLimit) break;
                if (s.shouldStopAfterIteration(bestMoveChanges, drop)) break;
                if (s.nodeLimit > 0 && s.totalNodes() >= s.nodeLimit) break;
            }
        }
    }

    private void sortRoot() {
        Arrays.sort(rootMoves, pvIdx, rootMoves.length,
                Comparator.comparingInt((RootMove r) -> -r.score).thenComparingInt(r -> -r.prevScore));
    }

    private int rootSearch(int depth, int alpha, int beta) {
        for (int i = pvIdx; i < rootMoves.length; i++) rootMoves[i].score = -INF;
        int bestScore = -INF;
        int ply = 0;
        pvLen[0] = 0;
        boolean inCheck = board.inCheck();
        evalStack[0] = inCheck ? -INF : s.eval.evaluate(board);
        for (int i = pvIdx; i < rootMoves.length; i++) {
            RootMove rm = rootMoves[i];
            int m = rm.move;
            boolean quiet = !board.isCapture(m) && !Move.isPromo(m);
            stackPiece[0] = board.mailbox[Move.from(m)];
            stackTo[0] = Move.to(m);
            board.makeMove(m);
            nodes++;
            boolean givesCheck = board.inCheck();
            int newDepth = depth - 1 + (givesCheck ? 1 : 0);
            int score;
            if (i == pvIdx) {
                score = -search(-beta, -alpha, newDepth, ply + 1, true, false);
            } else {
                int r = (depth >= 3 && quiet && i > pvIdx + 3 && !givesCheck) ? 1 : 0;
                score = -search(-alpha - 1, -alpha, newDepth - r, ply + 1, false, true);
                if (score > alpha && r > 0)
                    score = -search(-alpha - 1, -alpha, newDepth, ply + 1, false, true);
                if (score > alpha && score < beta)
                    score = -search(-beta, -alpha, newDepth, ply + 1, true, false);
            }
            board.unmakeMove();
            if (aborted()) return bestScore;
            if (i == pvIdx || score > alpha) {
                rm.score = score;
                rm.selDepth = selDepth;
                int len = pvLen[1];
                int[] pv = new int[Math.max(1, len - 1 + 1)];
                pv[0] = m;
                int k = 1;
                for (int j = 1; j < len && k < pv.length; j++) pv[k++] = pvTable[1][j];
                rm.pv = Arrays.copyOf(pv, k);
            }
            if (score > bestScore) {
                bestScore = score;
                if (score > alpha) {
                    alpha = score;
                    if (score >= beta) break;
                }
            }
        }
        return bestScore;
    }

    // ------------------------------------------------------------------ Hauptsuche

    private int search(int alpha, int beta, int depth, int ply, boolean pvNode, boolean cutNode) {
        if (depth <= 0) return qsearch(alpha, beta, ply, pvNode);
        pvLen[ply] = ply;
        nodes++;
        if (id == 0 && (nodes & 1023) == 0) s.checkLimits();
        if (aborted()) return 0;
        if (ply > selDepth) selDepth = ply;

        if (board.halfmove >= 100 || board.isRepetition(1) || board.isInsufficientMaterial()) return drawScore();
        if (ply >= MAX_PLY - 1) return s.eval.evaluate(board);

        // Matt-Distanz-Pruning
        alpha = Math.max(alpha, -MATE + ply);
        beta = Math.min(beta, MATE - ply - 1);
        if (alpha >= beta) return alpha;

        boolean inCheck = board.inCheck();
        long hash = board.hash;
        int excludedMove = excluded[ply];
        boolean singularSearch = excludedMove != Move.NONE;
        long tte = singularSearch ? 0 : s.tt.probe(hash);
        int ttMove = tte != 0 ? TranspositionTable.move(tte) : Move.NONE;
        int ttScore = tte != 0 ? fromTt(TranspositionTable.score(tte), ply) : 0;
        if (tte != 0 && !pvNode && TranspositionTable.depth(tte) >= depth && board.halfmove < 90) {
            int bnd = bound(tte);
            if (bnd == BOUND_EXACT || (bnd == BOUND_LOWER && ttScore >= beta) || (bnd == BOUND_UPPER && ttScore <= alpha))
                return ttScore;
        }

        // Endspieldatenbank (WDL)
        Tablebase tb = s.tablebase;
        if (tb != null && !singularSearch && board.castling == 0 && board.halfmove == 0 && depth >= s.tbProbeDepth
                && board.pieceCount() <= tb.maxPieces()) {
            int wdl = tb.probeWdl(board);
            if (wdl != Tablebase.FAIL) {
                tbHits++;
                int score = wdl > 1 ? TB_WIN - ply : wdl < -1 ? -TB_WIN + ply : wdl;
                int bnd = wdl > 1 ? BOUND_LOWER : wdl < -1 ? BOUND_UPPER : BOUND_EXACT;
                if (bnd == BOUND_EXACT || (bnd == BOUND_LOWER && score >= beta) || (bnd == BOUND_UPPER && score <= alpha)) {
                    s.tt.store(hash, Move.NONE, toTt(score, ply), Math.min(MAX_PLY, depth + 6), bnd, 0);
                    return score;
                }
            }
        }

        int staticEval;
        if (inCheck) {
            staticEval = -INF;
        } else {
            staticEval = tte != 0 && TranspositionTable.eval(tte) != -4096 ? TranspositionTable.eval(tte) : s.eval.evaluate(board);
        }
        evalStack[ply] = staticEval;
        int evalAdj = staticEval;
        if (!inCheck && tte != 0) {
            int bnd = bound(tte);
            if ((bnd == BOUND_LOWER && ttScore > evalAdj) || (bnd == BOUND_UPPER && ttScore < evalAdj) || bnd == BOUND_EXACT)
                if (Math.abs(ttScore) < TB_BOUND) evalAdj = ttScore;
        }
        boolean mateThreat = false;
        boolean improving = !inCheck && ply >= 2 && evalStack[ply - 2] != -INF && staticEval > evalStack[ply - 2];

        if (!inCheck && !pvNode && !singularSearch) {
            // Reverse Futility Pruning
            if (depth <= 6 && evalAdj - 90 * (depth - (improving ? 1 : 0)) >= beta && Math.abs(beta) < TB_BOUND)
                return evalAdj;
            // Razoring
            if (depth <= 2 && evalAdj + 300 * depth < alpha) {
                int v = qsearch(alpha, alpha + 1, ply, false);
                if (v <= alpha) return v;
            }
            // Nullzug
            if (depth >= 3 && evalAdj >= beta && hasNonPawn(board.side) && board.lastMove() != Move.NONE
                    && beta > -TB_BOUND) {
                int r = 3 + depth / 4 + Math.min(3, (evalAdj - beta) / 200);
                stackPiece[ply] = NONE;
                board.makeNullMove();
                int v = -search(-beta, -beta + 1, depth - r, ply + 1, false, !cutNode);
                board.unmakeNullMove();
                if (aborted()) return 0;
                if (v >= beta) return v >= TB_BOUND ? beta : v;
                if (v <= -MATE_BOUND) mateThreat = true; // Gegner droht Matt → nicht reduzieren
            }
        }

        // Internal Iterative Reduction
        if (ttMove == Move.NONE && depth >= 4 && (pvNode || cutNode)) depth--;

        // Singuläre Erweiterung: ist der Hash-Zug deutlich besser als alle anderen, wird er tiefer gerechnet
        int singularExt = 0;
        if (depth >= 8 && ply > 0 && !singularSearch && ttMove != Move.NONE && tte != 0
                && (bound(tte) == BOUND_LOWER || bound(tte) == BOUND_EXACT)
                && TranspositionTable.depth(tte) >= depth - 3 && Math.abs(ttScore) < TB_BOUND && board.isLegal(ttMove)) {
            int singularBeta = ttScore - 2 * depth;
            excluded[ply] = ttMove;
            int v = search(singularBeta - 1, singularBeta, (depth - 1) / 2, ply, false, cutNode);
            excluded[ply] = Move.NONE;
            if (aborted()) return 0;
            if (v < singularBeta) singularExt = 1;
            else if (singularBeta >= beta) return singularBeta; // Multi-Cut
            pvLen[ply] = ply;
        }

        int[] moves = moveBuf[ply];
        int[] scores = scoreBuf[ply];
        int n = board.generateLegal(moves);
        if (n == 0) return inCheck ? -MATE + ply : 0;
        scoreMoves(moves, scores, n, ttMove, ply);

        int origAlpha = alpha;
        int bestScore = -INF, bestMove = Move.NONE;
        int searched = 0, quiets = 0;
        int[] quietMoves = quietBuf[ply];
        int prevMove = board.lastMove();

        for (int i = 0; i < n; i++) {
            pickBest(moves, scores, i, n);
            int m = moves[i];
            if (m == excludedMove) continue;
            boolean capture = board.isCapture(m);
            boolean promo = Move.isPromo(m);
            boolean quiet = !capture && !promo;
            int moved = board.mailbox[Move.from(m)];
            boolean isKiller = m == killers[ply][0] || m == killers[ply][1];

            boolean prunable = false;
            if (bestScore > -TB_BOUND && hasNonPawn(board.side) && searched > 0) {
                if (quiet) {
                    if (!pvNode && depth <= 5 && searched >= (3 + depth * depth) / (improving ? 1 : 2)) prunable = true;
                    else if (!inCheck && depth <= 6 && staticEval + 100 + 100 * depth <= alpha && !isKiller) prunable = true;
                } else if (depth <= 6 && scores[i] < 0 && See.see(board, m) < -90 * depth) {
                    prunable = true;
                }
            }

            stackPiece[ply] = moved;
            stackTo[ply] = Move.to(m);
            board.makeMove(m);
            boolean givesCheck = board.inCheck();
            // Schachgebende Züge werden nie beschnitten (sonst gehen stille Mattzüge verloren)
            if (prunable && !givesCheck) {
                board.unmakeMove();
                continue;
            }
            int ext = m == ttMove && singularExt > 0 ? 1 : givesCheck && ply < 2 * rootDepth ? 1 : 0;
            int newDepth = depth - 1 + ext;
            int score;
            if (searched == 0) {
                score = -search(-beta, -alpha, newDepth, ply + 1, pvNode, !pvNode && !cutNode);
            } else {
                int r = 0;
                if (depth >= 3 && searched >= 1 + (pvNode ? 1 : 0) && (quiet || scores[i] < 0)) {
                    r = LMR[Math.min(depth, 63)][Math.min(searched + 1, 63)];
                    if (pvNode) r--;
                    if (!improving) r++;
                    if (cutNode) r++;
                    if (givesCheck || inCheck) r--;
                    if (isKiller) r--;
                    if (mateThreat) r -= 2;
                    if (quiet) r -= (history[moved][Move.to(m)] + contScore(ply, moved, Move.to(m))) / 8000;
                    r = Math.max(0, Math.min(r, newDepth - 1));
                }
                score = -search(-alpha - 1, -alpha, newDepth - r, ply + 1, false, true);
                if (score > alpha && r > 0)
                    score = -search(-alpha - 1, -alpha, newDepth, ply + 1, false, !cutNode);
                if (pvNode && score > alpha && score < beta)
                    score = -search(-beta, -alpha, newDepth, ply + 1, true, false);
            }
            board.unmakeMove();
            if (aborted()) return 0;
            searched++;

            if (score > bestScore) {
                bestScore = score;
                if (score > alpha) {
                    bestMove = m;
                    alpha = score;
                    if (pvNode) {
                        pvTable[ply][ply] = m;
                        int len = pvLen[ply + 1];
                        for (int j = ply + 1; j < len; j++) pvTable[ply][j] = pvTable[ply + 1][j];
                        pvLen[ply] = Math.max(len, ply + 1);
                    }
                    if (score >= beta) {
                        if (quiet) {
                            if (killers[ply][0] != m) {
                                killers[ply][1] = killers[ply][0];
                                killers[ply][0] = m;
                            }
                            int bonus = Math.min(1600, depth * depth * 16);
                            updateHistory(moved, Move.to(m), bonus);
                            updateCont(ply, moved, Move.to(m), bonus);
                            for (int q = 0; q < quiets; q++) {
                                int qm = quietMoves[q];
                                int qp = board.mailbox[Move.from(qm)];
                                updateHistory(qp, Move.to(qm), -bonus);
                                updateCont(ply, qp, Move.to(qm), -bonus);
                            }
                            if (prevMove != Move.NONE) {
                                int pp = board.mailbox[Move.to(prevMove)];
                                if (pp != NONE) counterMoves[pp][Move.to(prevMove)] = m;
                            }
                        }
                        break;
                    }
                }
            }
            if (quiet && quiets < 256) quietMoves[quiets++] = m;
        }
        if (searched == 0) return alpha; // alle Züge beschnitten (kommt praktisch nicht vor)

        int bnd = bestScore >= beta ? BOUND_LOWER : (bestScore > origAlpha ? BOUND_EXACT : BOUND_UPPER);
        if (!singularSearch) s.tt.store(hash, bestMove, toTt(bestScore, ply), depth, bnd, inCheck ? -4096 : staticEval);
        return bestScore;
    }

    private int qsearch(int alpha, int beta, int ply, boolean pvNode) {
        pvLen[ply] = ply;
        nodes++;
        if (id == 0 && (nodes & 1023) == 0) s.checkLimits();
        if (aborted()) return 0;
        if (ply > selDepth) selDepth = ply;
        if (board.halfmove >= 100 || board.isRepetition(1) || board.isInsufficientMaterial()) return drawScore();
        if (ply >= MAX_PLY - 1) return s.eval.evaluate(board);

        long hash = board.hash;
        long tte = s.tt.probe(hash);
        if (tte != 0 && !pvNode) {
            int ttScore = fromTt(TranspositionTable.score(tte), ply);
            int bnd = bound(tte);
            if (bnd == BOUND_EXACT || (bnd == BOUND_LOWER && ttScore >= beta) || (bnd == BOUND_UPPER && ttScore <= alpha))
                return ttScore;
        }

        boolean inCheck = board.inCheck();
        int[] moves = moveBuf[ply];
        int[] scores = scoreBuf[ply];
        int n;
        int best;
        int standPat = -INF;
        if (inCheck) {
            n = board.generateLegal(moves);
            if (n == 0) return -MATE + ply;
            best = -INF;
        } else {
            standPat = tte != 0 && TranspositionTable.eval(tte) != -4096 ? TranspositionTable.eval(tte) : s.eval.evaluate(board);
            if (standPat >= beta) return standPat;
            if (standPat > alpha) alpha = standPat;
            best = standPat;
            n = board.generateCaptures(moves);
        }
        scoreMoves(moves, scores, n, tte != 0 ? TranspositionTable.move(tte) : Move.NONE, ply);
        int origAlpha = alpha;
        int bestMove = Move.NONE;
        for (int i = 0; i < n; i++) {
            pickBest(moves, scores, i, n);
            int m = moves[i];
            boolean prunable = false;
            if (!inCheck) {
                int victim = board.mailbox[Move.to(m)];
                int gain = victim == NONE ? 100 : See.VALUE[type(victim)];
                if (!Move.isPromo(m) && standPat + gain + 200 < alpha) prunable = true;
                else if (scores[i] < 0 && See.see(board, m) < 0) prunable = true;
            }
            board.makeMove(m);
            if (prunable && !board.inCheck()) {
                board.unmakeMove();
                continue;
            }
            int score = -qsearch(-beta, -alpha, ply + 1, pvNode);
            board.unmakeMove();
            if (aborted()) return 0;
            if (score > best) {
                best = score;
                if (score > alpha) {
                    alpha = score;
                    bestMove = m;
                    if (score >= beta) break;
                }
            }
        }
        int bnd = best >= beta ? BOUND_LOWER : (best > origAlpha ? BOUND_EXACT : BOUND_UPPER);
        s.tt.store(hash, bestMove, toTt(best, ply), 0, bnd, inCheck ? -4096 : standPat);
        return best;
    }

    // ------------------------------------------------------------------ Hilfen

    /** Abbruch wird erst nach vollständiger Tiefe 1 beachtet, damit immer ein sinnvoller Zug vorliegt. */
    private boolean aborted() { return s.abort && rootDepth > 1; }

    private int drawScore() { return 0; }

    private boolean hasNonPawn(int side) {
        int o = side * 6;
        return (board.pieces[o + KNIGHT] | board.pieces[o + BISHOP] | board.pieces[o + ROOK] | board.pieces[o + QUEEN]) != 0;
    }

    private void updateHistory(int piece, int to, int bonus) {
        if (piece == NONE) return;
        int h = history[piece][to];
        history[piece][to] = h + bonus - h * Math.abs(bonus) / 16384;
    }

    private short[] contTable(int ply, int back) {
        int p = ply - back;
        if (p < 0 || stackPiece[p] == NONE) return null;
        return contHist[stackPiece[p] * 64 + stackTo[p]];
    }

    private int contScore(int ply, int piece, int to) {
        if (piece == NONE) return 0;
        int idx = piece * 64 + to, v = 0;
        short[] c1 = contTable(ply, 1), c2 = contTable(ply, 2);
        if (c1 != null) v += c1[idx];
        if (c2 != null) v += c2[idx];
        return v;
    }

    private void updateCont(int ply, int piece, int to, int bonus) {
        if (piece == NONE) return;
        int idx = piece * 64 + to;
        for (int back = 1; back <= 2; back++) {
            short[] c = contTable(ply, back);
            if (c == null) continue;
            int h = c[idx];
            c[idx] = (short) (h + bonus - h * Math.abs(bonus) / 16384);
        }
    }

    private void scoreMoves(int[] moves, int[] scores, int n, int ttMove, int ply) {
        int prev = board.lastMove();
        int counter = Move.NONE;
        if (prev != Move.NONE) {
            int pp = board.mailbox[Move.to(prev)];
            if (pp != NONE) counter = counterMoves[pp][Move.to(prev)];
        }
        for (int i = 0; i < n; i++) {
            int m = moves[i];
            int sc;
            if (m == ttMove) sc = 10_000_000;
            else if (board.isCapture(m)) {
                int victim = Move.flag(m) == Move.EN_PASSANT ? PAWN : type(board.mailbox[Move.to(m)]);
                int attacker = type(board.mailbox[Move.from(m)]);
                int mvvlva = See.VALUE[victim] * 10 - See.VALUE[attacker] / 10;
                sc = (See.VALUE[victim] >= See.VALUE[attacker] || See.see(board, m) >= 0) ? 1_000_000 + mvvlva : -1_000_000 + mvvlva;
                if (Move.isPromo(m)) sc += 50_000;
            } else if (Move.isPromo(m)) {
                sc = Move.promo(m) == QUEEN ? 950_000 : -2_000_000;
            } else if (m == killers[ply][0]) sc = 900_000;
            else if (m == killers[ply][1]) sc = 800_000;
            else if (m == counter) sc = 700_000;
            else {
                int pc = board.mailbox[Move.from(m)];
                sc = history[pc][Move.to(m)] + contScore(ply, pc, Move.to(m));
            }
            scores[i] = sc;
        }
    }

    private static void pickBest(int[] moves, int[] scores, int start, int n) {
        int bi = start;
        for (int i = start + 1; i < n; i++) if (scores[i] > scores[bi]) bi = i;
        if (bi != start) {
            int t = moves[start]; moves[start] = moves[bi]; moves[bi] = t;
            t = scores[start]; scores[start] = scores[bi]; scores[bi] = t;
        }
    }

    static int toTt(int score, int ply) {
        if (score >= TB_BOUND) return score + ply;
        if (score <= -TB_BOUND) return score - ply;
        return score;
    }

    static int fromTt(int score, int ply) {
        if (score >= TB_BOUND) return score - ply;
        if (score <= -TB_BOUND) return score + ply;
        return score;
    }

    // ------------------------------------------------------------------ Ausgabe

    private void report(int depth, int bound) {
        if (listener == null) return;
        long time = Math.max(1, s.elapsedMs());
        long totalNodes = s.totalNodes();
        int lines = Math.min(s.effectiveMultiPv, rootMoves.length);
        for (int i = 0; i < lines; i++) {
            RootMove rm = rootMoves[i];
            int score = rm.score > -INF ? rm.score : rm.prevScore;
            if (score <= -INF) continue;
            SearchInfo info = new SearchInfo();
            info.depth = depth;
            info.seldepth = Math.max(rm.selDepth, depth);
            info.multipv = i + 1;
            setScore(info, score);
            info.bound = i == 0 ? bound : 0;
            info.nodes = totalNodes;
            info.nps = totalNodes * 1000 / time;
            info.timeMs = time;
            info.hashfull = s.hashfull();
            info.tbhits = s.totalTbHits();
            info.pv = rm.pv;
            listener.onInfo(info);
        }
    }

    static void setScore(SearchInfo info, int score) {
        if (Math.abs(score) >= MATE_BOUND) {
            info.mate = true;
            int plies = MATE - Math.abs(score);
            info.mateIn = (score > 0 ? 1 : -1) * ((plies + 1) / 2);
            info.score = score;
        } else {
            info.score = score;
        }
    }

    /** Letzte Info-Zeile bei Abbruch innerhalb einer Iteration. */
    void reportFinal() {
        if (listener != null && completedDepth < rootDepth && completedDepth > 0) report(completedDepth, 0);
    }
}
