package at.steinitz.rl;

import at.steinitz.core.Board;
import at.steinitz.core.GameStatus;
import at.steinitz.core.Move;
import at.steinitz.egtb.Tablebase;
import at.steinitz.eval.Evaluator;
import at.steinitz.eval.Network;
import at.steinitz.io.Game;
import at.steinitz.search.Search;
import at.steinitz.search.SearchInfo;
import at.steinitz.search.SearchLimits;
import at.steinitz.search.SearchListener;
import at.steinitz.tools.Openings;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Selbstspiel: die Engine (klassisch + aktuelles Netz) spielt gegen sich selbst.
 * <p>Exploration ohne Zufallsfehler: nach einer Eröffnung aus {@link Openings} wählt die Engine in den ersten
 * {@code explorePlies} Halbzügen zufällig unter den Zügen, deren Bewertung höchstens {@code exploreMargin}
 * Centipawns unter dem besten liegt (MultiPV). So entstehen vielfältige, aber ausgeglichene Partien.
 * <p>Gesammelt werden nur ruhige Stellungen (kein Schach, bester Zug kein Schlag/keine Umwandlung), weil eine
 * statische Bewertung in taktischen Stellungen nicht sinnvoll lernbar ist. Jede Partie hat einen eigenen Seed
 * und ist damit reproduzierbar, unabhängig von der Parallelisierung.
 */
public final class SelfPlay {
    public record Result(List<Sample> samples, Game game, double whiteScore) { }

    /** Einstellungen des Selbstspiels. */
    public record Options(long nodesPerMove, int explorePlies, int exploreMargin, int randomPlies, int maxPlies,
                          int skipPlies, Tablebase tablebase) {
        public static Options defaults(long nodes) { return new Options(nodes, 10, 25, 0, 300, 8, null); }
    }

    private SelfPlay() {}

    /** Kompatibilitäts-Variante (feste Exploration). */
    public static Result play(Network net, long nodesPerMove, long seed, int randomPlies, Tablebase tb, int maxPlies) {
        return play(net, seed, new Options(nodesPerMove, 10, 25, randomPlies, maxPlies, 8, tb));
    }

    public static Result play(Network net, long seed, Options o) {
        SplittableRandom rnd = new SplittableRandom(seed);
        Evaluator ev = new Evaluator();
        ev.setNetwork(net);
        Evaluator classical = new Evaluator();
        Search s = new Search(ev, 16);
        s.setOwnBook(false);
        s.setTablebase(o.tablebase());
        Game g = new Game();
        List<int[]> openings = Openings.all();
        for (int m : openings.get(rnd.nextInt(openings.size()))) g.play(m);
        for (int i = 0; i < o.randomPlies(); i++) {
            int[] legal = g.board().legalMoves();
            if (legal.length == 0) break;
            g.play(legal[rnd.nextInt(legal.length)]);
        }
        int startPly = g.length();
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
            if (g.length() >= o.maxPlies()) break;
            Tablebase tb = o.tablebase();
            if (tb != null && b.castling == 0 && b.pieceCount() <= tb.maxPieces()) {
                int w = tb.probeWdl(b);
                if (w != Tablebase.FAIL) {
                    whiteScore = w > 1 ? (b.side == 0 ? 1 : 0) : w < -1 ? (b.side == 0 ? 0 : 1) : 0.5;
                    break;
                }
            }
            boolean explore = g.length() - startPly < o.explorePlies();
            int move;
            int score;
            if (explore) {
                int[] pick = exploreMove(s, b, o, rnd);
                move = pick[0];
                score = pick[1];
            } else {
                s.setMultiPv(1);
                Search.SearchResult r = s.search(b, SearchLimits.nodes(o.nodesPerMove()));
                move = r.bestMove();
                score = r.score();
            }
            if (move == Move.NONE) break;
            int white = b.side == 0 ? score : -score;
            boolean quiet = !b.inCheck() && !b.isCapture(move) && !Move.isPromo(move);
            if (quiet && g.length() >= o.skipPlies() && Math.abs(score) < 2000) {
                positions.add(b);
                scores.add(white);
            }
            // Aufgabe-Adjudikation erst bei sehr klarem Vorteil
            if (Math.abs(score) >= 2000) {
                if (++adjudicate >= 8) {
                    whiteScore = white > 0 ? 1 : 0;
                    break;
                }
            } else adjudicate = 0;
            g.play(move);
        }
        g.setResult(whiteScore == 1 ? "1-0" : whiteScore == 0 ? "0-1" : "1/2-1/2");
        List<Sample> samples = new ArrayList<>(positions.size());
        for (int i = 0; i < positions.size(); i++)
            samples.add(Sample.of(positions.get(i), classical, scores.get(i), (float) whiteScore));
        return new Result(samples, g, whiteScore);
    }

    /** Wählt zufällig unter den fast besten Zügen (MultiPV 4). Rückgabe {zug, bewertung}. */
    private static int[] exploreMove(Search s, Board b, Options o, SplittableRandom rnd) {
        s.setMultiPv(4);
        List<SearchInfo> last = new ArrayList<>();
        final int[] depth = {0};
        s.start(b, SearchLimits.nodes(o.nodesPerMove()), new SearchListener() {
            @Override public void onInfo(SearchInfo info) {
                synchronized (last) {
                    if (info.depth > depth[0]) { depth[0] = info.depth; last.clear(); }
                    if (info.depth == depth[0] && info.pv.length > 0) last.add(info);
                }
            }
        });
        s.waitDone();
        s.setMultiPv(1);
        Search.SearchResult r = s.lastResult();
        List<int[]> cands = new ArrayList<>();
        synchronized (last) {
            int best = Integer.MIN_VALUE;
            for (SearchInfo i : last) best = Math.max(best, i.score);
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            for (SearchInfo i : last)
                if (best - i.score <= o.exploreMargin() && !i.mate && seen.add(i.pv[0])) cands.add(new int[]{i.pv[0], i.score});
        }
        if (cands.isEmpty() || r == null) return new int[]{r == null ? Move.NONE : r.bestMove(), r == null ? 0 : r.score()};
        return cands.get(rnd.nextInt(cands.size()));
    }
}
