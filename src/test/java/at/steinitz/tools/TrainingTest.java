package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.core.GameStatus;
import at.steinitz.core.Piece;
import at.steinitz.core.San;
import at.steinitz.egtb.Syzygy;
import at.steinitz.io.Eco;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Eröffnungs- und Endspieltraining: Prüflogik und Stellungserzeugung. */
class TrainingTest {

    private static Eco.Line line(String name) {
        for (Eco.Line l : Eco.lines()) if (l.name().equals(name)) return l;
        throw new AssertionError("Linie fehlt: " + name);
    }

    @Test
    void allEmbeddedLinesAreLegal() {
        assertTrue(Eco.lines().size() > 3000, "Eröffnungsliste geladen");
        for (Eco.Line l : Eco.lines()) assertTrue(OpeningDrill.valid(l), l.eco() + " " + l.name());
    }

    @Test
    void drillChecksMovesAndCountsMistakes() {
        Eco.Line qg = line("Queen's Gambit");
        OpeningDrill d = new OpeningDrill(qg, Piece.WHITE);
        Board b = new Board();
        assertEquals(OpeningDrill.Verdict.WRONG, d.check(0, San.parse(b, "e4")));
        assertEquals(1, d.mistakes());
        int d4 = San.parse(b, "d4");
        assertEquals(OpeningDrill.Verdict.CORRECT, d.check(0, d4));
        b.makeMove(d4);
        assertEquals(OpeningDrill.Verdict.NOT_USERS_TURN, d.check(1, San.parse(b, "d5")));
        assertEquals(d.expected(1), San.parse(b, "d5"));
        assertEquals(2, d.userMoves());
        assertTrue(d.finished(qg.moves().length));
        assertEquals(OpeningDrill.Verdict.FINISHED, d.check(qg.moves().length, d4));
        assertTrue(d.summary("de").contains("1 Fehler"));
    }

    @Test
    void randomLineRespectsFilter() {
        Eco.Line l = OpeningDrill.random(new Random(7), 6, "Sicilian");
        assertNotNull(l);
        assertTrue(l.name().contains("Sicilian") && l.moves().length >= 6);
    }

    @Test
    void basicMatePositionWithoutTablebase() {
        EndgameTrainer.Exercise kq = EndgameTrainer.EXERCISES.get(0);
        assertEquals("KQvK", kq.id());
        assertTrue(EndgameTrainer.available(kq, null));
        String fen = EndgameTrainer.generate(kq, new Random(1), null);
        assertNotNull(fen);
        Board b = new Board(fen);
        assertEquals(Piece.WHITE, b.side);
        assertEquals(GameStatus.ONGOING, GameStatus.of(b));
        assertEquals(3, b.pieceCount());
    }

    @Test
    void tablebaseExercisesNeedTables() {
        for (EndgameTrainer.Exercise e : EndgameTrainer.EXERCISES)
            if (e.needsTb()) {
                assertFalse(EndgameTrainer.available(e, null), e.id());
                assertNull(EndgameTrainer.generate(e, new Random(1), null));
            }
    }

    @Test
    void pawnEndgamesWithTablebase() throws Exception {
        Path dir = Path.of("src/test/resources/syzygy");
        if (!Files.exists(dir.resolve("KPvK.rtbw"))) dir = Path.of("target/test-classes/syzygy");
        Syzygy tb = Syzygy.open(dir.toString());
        for (EndgameTrainer.Exercise e : EndgameTrainer.EXERCISES) {
            if (!e.id().equals("KPvK-W") && !e.id().equals("KvKP-D")) continue;
            assertTrue(EndgameTrainer.available(e, tb), e.id());
            String fen = EndgameTrainer.generate(e, new Random(3), tb);
            assertNotNull(fen, e.id());
            Board b = new Board(fen);
            int wdl = tb.probeWdl(b);
            assertEquals(e.goal() == EndgameTrainer.Goal.WIN ? 2 : 0, wdl, e.id() + " " + fen);
            // jeder legale Zug wird bewertet
            for (int m : b.legalMoves()) {
                b.makeMove(m);
                int w = EndgameTrainer.whiteWdlAfterMove(b, tb);
                b.unmakeMove();
                assertTrue(w >= -2 && w <= 2, "WDL nach Zug");
            }
        }
    }
}
