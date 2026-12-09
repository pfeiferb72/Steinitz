package at.steinitz.rl;

import at.steinitz.core.Board;
import at.steinitz.core.GameStatus;
import at.steinitz.core.Move;
import at.steinitz.egtb.Tablebase;
import at.steinitz.eval.Evaluator;
import at.steinitz.eval.Network;
import at.steinitz.io.Game;
import at.steinitz.search.Search;
import at.steinitz.search.SearchLimits;
import at.steinitz.tools.Openings;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Selbstspiel: die Engine (klassisch + aktuelles Netz) spielt gegen sich selbst. Zur Exploration werden nach
 * einer Eröffnung einige Zufallszüge gespielt. Gesammelt werden (Stellung, Suchbewertung, Ausgang).
 * Jede Partie hat einen eigenen Seed → reproduzierbar, unabhängig von der Parallelisierung.
 */
public final class SelfPlay {
    public record Result(List<Sample> samples, Game game, double whiteScore) { }

    private SelfPlay() {}

    public static Result play(Network net, long nodesPerMove, long seed, int randomPlies, Tablebase tb, int maxPlies) {
        SplittableRandom rnd = new SplittableRandom(seed);
        Evaluator ev = new Evaluator();
        ev.setNetwork(net);
        Evaluator classical = new Evaluator();
        Search s = new Search(ev, 16);
        s.setOwnBook(false);
        s.setTablebase(tb);
        Game g = new Game();
        List<int[]> openings = Openings.all();
        for (int m : openings.get(rnd.nextInt(openings.size()))) g.play(m);
        for (int i = 0; i < randomPlies; i++) {
            int[] legal = g.board().legalMoves();
            if (legal.length == 0) break;
            g.play(legal[rnd.nextInt(legal.length)]);
        }
        List<Board> positions = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        double whiteScore = 0.5;
        int adjudicate = 0;
        while (true) {
            Board b = g.board();
            GameStatus st = GameStatus.of(b);
            if (st.isOver()) {
                whiteScore = st == GameStatus.WHITE_MATES ? 1 : st == GameStatus.BLACK_MATES ? 0 : 0.5;
                break;
            }
            if (g.length() >= maxPlies) break;
            if (tb != null && b.castling == 0 && b.pieceCount() <= tb.maxPieces()) {
                int w = tb.probeWdl(b);
                if (w != Tablebase.FAIL) {
                    whiteScore = w > 1 ? (b.side == 0 ? 1 : 0) : w < -1 ? (b.side == 0 ? 0 : 1) : 0.5;
                    break;
                }
            }
            Search.SearchResult r = s.search(b, SearchLimits.nodes(nodesPerMove));
            if (r.bestMove() == Move.NONE) break;
            int white = b.side == 0 ? r.score() : -r.score();
            if (!b.inCheck() && Math.abs(r.score()) < Search.TB_BOUND) {
                positions.add(b);
                scores.add(white);
            }
            // Aufgabe-Adjudikation bei klarem Vorteil (spart Rechenzeit)
            if (Math.abs(r.score()) >= 1500) {
                if (++adjudicate >= 6) {
                    whiteScore = white > 0 ? 1 : 0;
                    break;
                }
            } else adjudicate = 0;
            g.play(r.bestMove());
        }
        g.setResult(whiteScore == 1 ? "1-0" : whiteScore == 0 ? "0-1" : "1/2-1/2");
        List<Sample> samples = new ArrayList<>(positions.size());
        for (int i = 0; i < positions.size(); i++)
            samples.add(Sample.of(positions.get(i), classical, scores.get(i), (float) whiteScore));
        return new Result(samples, g, whiteScore);
    }
}
