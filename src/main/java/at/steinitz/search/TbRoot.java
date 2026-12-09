package at.steinitz.search;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.Piece;
import at.steinitz.egtb.Tablebase;

import java.util.ArrayList;
import java.util.List;

/**
 * Tabellenperfekte Wurzelzug-Auswahl per DTZ (Distance to Zeroing) unter Beachtung der 50-Züge-Regel.
 * Gewinn: kleinster DTZ (schnellster Weg zum nächsten Schlag/Bauernzug), Verlust: größter DTZ (zähester Widerstand).
 */
final class TbRoot {
    private TbRoot() {}

    /** wdl: 2 Gewinn, 1 Gewinn jenseits 50 Züge, 0 Remis, -1 "blessed loss", -2 Verlust. */
    record Result(int best, int wdl, int dtz, int[] preserving) { }

    static Result rank(Board pos, int[] moves, Tablebase tb) {
        int n = moves.length;
        int[] cls = new int[n];
        int[] dtz = new int[n];
        Board b = pos.copy();
        for (int i = 0; i < n; i++) {
            int m = moves[i];
            boolean zeroing = b.isCapture(m) || Piece.type(b.pieceAt(Move.from(m))) == Piece.PAWN;
            b.makeMove(m);
            int our;
            if (b.legalMoves().length == 0) {
                our = b.inCheck() ? 1 : 0;
            } else {
                int opp = tb.probeDtz(b);
                if (opp == Tablebase.FAIL) return null;
                if (opp < 0) our = zeroing ? 1 : -opp + 1;
                else if (opp > 0) our = zeroing ? -1 : -opp - 1;
                else our = 0;
            }
            b.unmakeMove();
            dtz[i] = our;
            if (our > 0) cls[i] = pos.halfmove * (zeroing ? 0 : 1) + our <= 100 ? 2 : 1;
            else if (our < 0) cls[i] = pos.halfmove - our <= 100 ? -2 : -1;
            else cls[i] = 0;
        }
        int bestCls = Integer.MIN_VALUE;
        for (int c : cls) bestCls = Math.max(bestCls, c);
        int bestIdx = -1;
        List<Integer> keep = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (cls[i] != bestCls) continue;
            keep.add(moves[i]);
            if (bestIdx < 0) { bestIdx = i; continue; }
            boolean better = bestCls > 0 ? dtz[i] < dtz[bestIdx] : bestCls < 0 && dtz[i] < dtz[bestIdx];
            if (better) bestIdx = i;
        }
        return new Result(moves[bestIdx], bestCls, dtz[bestIdx], keep.stream().mapToInt(Integer::intValue).toArray());
    }
}
