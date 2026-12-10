package at.steinitz.search;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Suchkomponenten: Mattfindung, TT, MultiPV, Determinismus, Lazy-SMP-Stresstest, Stop-Reaktion. */
class SearchTest {

    private static Search engine(int threads) {
        Search s = new Search(new at.steinitz.eval.Evaluator(), 16);
        s.setThreads(threads);
        s.setOwnBook(false);
        return s;
    }

    @Test
    void findsMates() {
        Search s = engine(1);
        String[][] cases = {
                {"6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", "d1d8"},
                {"2rr3k/pp3pp1/1nnqbN1p/3pN3/2pP4/2P3Q1/PPB4P/R4RK1 w - - 0 1", "g3g6"},
                {"1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - 0 1", "d6d1"},
        };
        for (String[] c : cases) {
            s.newGame();
            Search.SearchResult r = s.search(new Board(c[0]), SearchLimits.depth(12));
            assertEquals(c[1], Move.uci(r.bestMove()), c[0]);
            assertTrue(r.score() >= Search.MATE_BOUND, "Mattwert erwartet");
        }
    }

    @Test
    void ttPackingRoundTrip() {
        TranspositionTable tt = new TranspositionTable(1);
        int m = Move.of(12, 28, 0, Move.DOUBLE_PUSH);
        tt.store(0x1234567890ABCDEFL, m, -31234, 17, TranspositionTable.BOUND_LOWER, -321);
        long d = tt.probe(0x1234567890ABCDEFL);
        assertNotEquals(0, d);
        assertEquals(m, TranspositionTable.move(d));
        assertEquals(-31234, TranspositionTable.score(d));
        assertEquals(17, TranspositionTable.depth(d));
        assertEquals(TranspositionTable.BOUND_LOWER, TranspositionTable.bound(d));
        assertEquals(-321, TranspositionTable.eval(d));
        assertEquals(0, tt.probe(0x1234567890ABCDEEL));
    }

    @Test
    void deterministicSingleThread() {
        Search a = engine(1), b = engine(1);
        Board pos = new Board("r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4");
        Search.SearchResult r1 = a.search(pos, SearchLimits.depth(9));
        Search.SearchResult r2 = b.search(pos, SearchLimits.depth(9));
        assertEquals(r1.bestMove(), r2.bestMove());
        assertEquals(r1.nodes(), r2.nodes());
        assertEquals(r1.score(), r2.score());
    }

    @Test
    void multiPvReportsDistinctLines() {
        Search s = engine(1);
        s.setMultiPv(3);
        AtomicInteger lines = new AtomicInteger();
        java.util.Set<Integer> first = java.util.concurrent.ConcurrentHashMap.newKeySet();
        s.start(new Board(), SearchLimits.depth(6), new SearchListener() {
            @Override public void onInfo(SearchInfo info) {
                if (info.depth == 6) { lines.incrementAndGet(); first.add(info.pv[0]); }
            }
        });
        s.waitDone();
        assertTrue(lines.get() >= 3);
        assertEquals(3, first.size());
    }

    @Test
    void lazySmpStressNoDeadlock() throws Exception {
        Search s = engine(8);
        for (int i = 0; i < 20; i++) {
            s.start(new Board(), SearchLimits.movetime(20 + i), null);
            if (i % 3 == 0) s.stop();
            s.waitDone();
            assertFalse(s.isRunning());
            assertNotNull(s.lastResult());
            assertNotEquals(Move.NONE, s.lastResult().bestMove());
        }
    }

    @Test
    void stopIsResponsive() throws Exception {
        Search s = engine(2);
        s.start(new Board(), SearchLimits.infinite(), null);
        Thread.sleep(200);
        long t = System.nanoTime();
        s.stop();
        s.waitDone();
        assertTrue((System.nanoTime() - t) / 1_000_000 < 500, "Stop dauert zu lange");
        assertTrue(new Board().isLegal(s.lastResult().bestMove()));
    }

    @Test
    void movetimeRespected() {
        Search s = engine(1);
        long t = System.nanoTime();
        s.search(new Board(), SearchLimits.movetime(300));
        long ms = (System.nanoTime() - t) / 1_000_000;
        assertTrue(ms < 600, "Zeit überschritten: " + ms);
    }

    @Test
    void limitStrengthStillLegal() {
        Search s = engine(1);
        s.setLimitStrength(true);
        s.setElo(900);
        Board b = new Board();
        for (int i = 0; i < 10; i++) {
            Search.SearchResult r = s.search(b, SearchLimits.movetime(50));
            assertTrue(b.isLegal(r.bestMove()));
            b.makeMove(r.bestMove());
        }
    }

    @Test
    void strengthCalibrationMonotonic() {
        double prev = -2;
        for (int elo = Search.MIN_ELO; elo <= Search.MAX_ELO; elo += 25) {
            double sk = Search.skillForElo(elo);
            assertTrue(sk >= prev, "Stufe fällt bei Elo " + elo);
            prev = sk;
        }
        assertEquals(-1.0, Search.skillForElo(Search.MIN_ELO), 1e-9);
        assertEquals(1.0, Search.skillForElo(Search.MAX_ELO), 1e-9);
        // gemessene Stützstellen: 1450 ↔ 0,3 und 1770 ↔ 0,5
        assertEquals(0.3, Search.skillForElo(1450), 1e-9);
        assertEquals(0.5, Search.skillForElo(1770), 1e-9);
    }

    @Test
    void tunedEvalIsSymmetric() {
        at.steinitz.eval.Evaluator e = new at.steinitz.eval.Evaluator();
        String[] fens = {"r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4",
                "2r3k1/pp3ppp/4p3/3pP3/3P4/P4N2/1P3PPP/2R3K1 w - - 0 1"};
        for (String fen : fens) {
            Board b = new Board(fen);
            Board m = new Board(mirror(fen));
            assertEquals(e.classicalWhite(b), -e.classicalWhite(m), fen); // ohne Plugins (Test-Plugin ist asymmetrisch)
        }
    }

    /** Farbvertauschte Stellung (Brett gespiegelt, Seite am Zug getauscht). */
    private static String mirror(String fen) {
        String[] p = fen.split(" ");
        String[] ranks = p[0].split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = ranks.length - 1; i >= 0; i--) {
            for (char c : ranks[i].toCharArray()) sb.append(Character.isLetter(c) ? (Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c)) : c);
            if (i > 0) sb.append('/');
        }
        String side = p[1].equals("w") ? "b" : "w";
        String castle = p[2].equals("-") ? "-" : new StringBuilder(swapCase(p[2])).toString();
        return sb + " " + side + " " + castle + " - " + p[4] + " " + p[5];
    }

    private static String swapCase(String s) {
        StringBuilder r = new StringBuilder();
        for (char c : s.toCharArray()) r.append(Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c));
        return r.toString();
    }

    @Test
    void seeBasics() {
        Board b = new Board("1k1r4/1pp4p/p7/4p3/8/P5P1/1PP4P/2K1R3 w - - 0 1");
        assertEquals(100, See.see(b, b.parseUci("e1e5")));
        Board c = new Board("1k1r3q/1ppn3p/p4b2/4p3/8/P2N2P1/1PP1R1BP/2K1Q3 w - - 0 1");
        assertTrue(See.see(c, c.parseUci("d3e5")) < 0);
    }
}
