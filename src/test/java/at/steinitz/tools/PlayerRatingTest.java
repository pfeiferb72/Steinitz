package at.steinitz.tools;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Elo-Wertung des Spielers: Formel, K-Faktor, Persistenz, Zurücksetzen. */
class PlayerRatingTest {

    @Test
    void eloFormulaAndPersistence() throws Exception {
        Path f = Files.createTempDirectory("elo").resolve("elo.csv");
        PlayerRating r = new PlayerRating(f);
        assertEquals(PlayerRating.START, r.rating());
        assertTrue(r.provisional());
        assertEquals(0.5, PlayerRating.expected(1500, 1500), 1e-9);
        // Sieg gegen gleich starken Gegner: +K/2 = +20 (vorläufig, K = 40)
        PlayerRating.Entry e = r.record(1500, 1, "w", "Matt");
        assertEquals(1520, e.after());
        // Niederlage gegen deutlich stärkeren Gegner kostet wenig
        PlayerRating.Entry l = r.record(2400, 0, "s", "Matt");
        assertTrue(l.before() - l.after() <= 2, "Verlust gegen 2400: " + (l.before() - l.after()));
        // Persistenz
        PlayerRating again = new PlayerRating(f);
        assertEquals(r.rating(), again.rating());
        assertEquals(2, again.games());
        assertEquals(1, again.wins());
        assertEquals(1, again.losses());
        again.reset();
        assertEquals(PlayerRating.START, new PlayerRating(f).rating());
    }

    @Test
    void kFactorDropsAfterProvisionalPhase() throws Exception {
        PlayerRating r = new PlayerRating(Files.createTempDirectory("elo").resolve("elo.csv"));
        for (int i = 0; i < PlayerRating.PROVISIONAL_GAMES; i++) r.record(r.rating(), 0.5, "w", "");
        assertFalse(r.provisional());
        assertEquals(20, r.kFactor());
    }

    @Test
    void corruptFileIsTolerated() throws Exception {
        Path f = Files.createTempFile("elo", ".csv");
        Files.writeString(f, "# kopf\nkaputt\n2026-01-01 10:00;1800;1.0;w;1500;1530;ok\n");
        PlayerRating r = new PlayerRating(f);
        assertEquals(1, r.games());
        assertEquals(1530, r.rating());
    }
}
