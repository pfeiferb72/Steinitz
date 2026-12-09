package at.steinitz.io;

import at.steinitz.core.Board;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** PGN-Import/-Export und Partieverwaltung (Undo/Redo). */
class PgnTest {
    static final String PGN = """
            [Event "Test"]
            [Site "Wien"]
            [Date "1886.01.11"]
            [Round "1"]
            [White "Steinitz"]
            [Black "Zukertort"]
            [Result "1-0"]

            1. e4 {Königsbauer} e5 2. Nf3 (2. f4 exf4) Nc6 3. Bb5 a6 $1 4. Ba4 Nf6 5. O-O
            Be7 1-0

            [Event "Zweite"]
            [FEN "8/8/8/8/8/2k5/8/KQ6 w - - 0 1"]
            [SetUp "1"]
            [Result "*"]

            1. Qb2+ Kd3 *
            """;

    @Test
    void parseMultipleGamesWithCommentsAndVariations() {
        List<Game> games = Pgn.parse(PGN);
        assertEquals(2, games.size());
        Game g = games.get(0);
        assertEquals(10, g.length());
        assertEquals("Königsbauer", g.comment(0));
        assertEquals("1-0", g.result());
        assertEquals("Steinitz", g.tags.get("White"));
        Game h = games.get(1);
        assertEquals("8/8/8/8/8/2k5/8/KQ6 w - - 0 1", h.startFen());
        assertEquals(2, h.length());
    }

    @Test
    void roundTrip() {
        Game g = Pgn.parse(PGN).get(0);
        String out = Pgn.write(g);
        Game back = Pgn.parse(out).get(0);
        assertEquals(g.moves(), back.moves());
        assertEquals(g.tags.get("Black"), back.tags.get("Black"));
        assertTrue(out.lines().allMatch(l -> l.length() <= 80));
    }

    @Test
    void illegalMoveIsReported() {
        assertThrows(Pgn.PgnException.class, () -> Pgn.parse("1. e4 e5 2. Ke3 *"));
    }

    @Test
    void undoRedoAndBranching() {
        Game g = new Game();
        Board b = g.board();
        g.play(b.parseUci("e2e4"));
        g.play(g.board().parseUci("e7e5"));
        assertTrue(g.undo());
        assertEquals(1, g.cursor());
        assertTrue(g.redo());
        g.undo();
        g.play(g.board().parseUci("c7c5"));
        assertEquals(2, g.length(), "neue Variante ersetzt Folgezüge");
        assertEquals("c5", g.sanMoves().get(1));
    }

    @Test
    void checkmateSetsResult() {
        Game g = new Game();
        for (String m : new String[]{"f2f3", "e7e5", "g2g4", "d8h4"}) g.play(g.board().parseUci(m));
        assertEquals("0-1", g.result());
    }
}
