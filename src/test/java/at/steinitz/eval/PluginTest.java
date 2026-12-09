package at.steinitz.eval;

import at.steinitz.core.Board;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** K-03: Plugins werden per ServiceLoader gefunden und fließen in die Bewertung ein. */
class PluginTest {
    /** Beispiel-Plugin (registriert in src/test/resources/META-INF/services). */
    public static final class TempoBonus implements EvalPlugin {
        @Override public String name() { return "Test-Tempobonus"; }
        @Override public int evaluateWhite(Board b) { return 7; }
    }

    @Test
    void pluginIsLoadedAndApplied() {
        assertTrue(Evaluator.plugins().stream().anyMatch(p -> p.name().equals("Test-Tempobonus")));
        Evaluator e = new Evaluator();
        Board b = new Board("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3");
        assertEquals(e.classicalWhite(b) + 7, e.evaluateWhite(b));
    }
}
