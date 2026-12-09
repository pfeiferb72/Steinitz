package at.steinitz.tools;

import at.steinitz.io.Game;
import at.steinitz.io.Pgn;
import at.steinitz.search.Search;
import at.steinitz.search.SearchLimits;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Elo-Statistik, Turnier-Elo-Schätzung, Match-Ablauf und Blunder-Erkennung. */
class ToolsTest {

    @Test
    void eloStats() {
        EloStats even = new EloStats(30, 40, 30);
        assertEquals(0.0, even.elo(), 1e-9);
        EloStats plus = new EloStats(60, 20, 20);
        assertTrue(plus.elo() > 100 && plus.elo() < 160);
        assertTrue(plus.eloLower95() > 0);
        assertTrue(plus.los() > 0.99);
        assertEquals(1, new EloStats(600, 200, 200).sprt(0, 10, 0.05, 0.05));
    }

    @Test
    void fitEloOrdersPlayers() {
        double[][] pts = {{0, 8, 9}, {2, 0, 7}, {1, 3, 0}};
        int[][] g = {{0, 10, 10}, {10, 0, 10}, {10, 10, 0}};
        double[] r = Tournament.fitElo(pts, g);
        assertTrue(r[0] > r[1] && r[1] > r[2]);
    }

    @Test
    void matchPlaysAllGames() throws Exception {
        Match.Config c = new Match.Config();
        c.games = 4;
        c.useClock = false;
        c.maxPlies = 40;
        EloStats st = Match.run(() -> new EnginePlayer("A", null, 8, 1, SearchLimits.nodes(300)),
                () -> new EnginePlayer("B", null, 8, 1, SearchLimits.nodes(300)), c, null);
        assertEquals(4, st.games());
    }

    @Test
    void detectsBlunder() {
        // 3. Qd7+?? Bxd7 – Weiß verliert die Dame ohne Gegenwert
        Game g = Pgn.parse("1. e4 e5 2. Qg4 d5 3. Qd7+ *").get(0);
        Search s = new Search(new at.steinitz.eval.Evaluator(), 16);
        s.setOwnBook(false);
        List<Analysis.MoveNote> notes = new Analysis(s, SearchLimits.depth(7)).analyze(g, null);
        assertEquals(5, notes.size());
        Analysis.MoveNote last = notes.get(4);
        assertEquals(Analysis.Kind.BLUNDER, last.kind(), "Qd7+ verliert die Dame: " + last);
        assertTrue(Analysis.report(g, notes).contains("Qd7+??"));
    }
}
