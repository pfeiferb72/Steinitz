package at.steinitz.egtb;

import at.steinitz.core.Board;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Syzygy-Korrektheit: WDL/DTZ-Stichproben gegen Referenzwerte (python-chess, identische Tabellen).
 * Kleine 3-Steiner-Tabellen liegen unter src/test/resources/syzygy; weitere Tabellen können über
 * die Umgebungsvariable STEINITZ_SYZYGY eingebunden werden.
 */
class SyzygyTest {
    static final String[][] CASES = {
            {"8/8/7k/8/6K1/Q7/8/8 b - - 0 1", "-2", "-8"}, {"4K3/8/8/8/8/8/Q7/1k6 b - - 0 1", "0", "0"},
            {"4K3/8/8/1Q6/5k2/8/8/8 w - - 0 1", "2", "11"}, {"4K3/2Q5/8/8/8/3k4/8/8 w - - 0 1", "2", "15"},
            {"8/1Q6/8/8/8/3K4/8/1k6 b - - 0 1", "-2", "-4"}, {"8/8/8/8/8/4Q3/K7/5k2 w - - 0 1", "2", "11"},
            {"4k3/8/8/2Q5/8/8/8/3K4 b - - 0 1", "-2", "-16"}, {"K7/8/6k1/8/8/1Q6/8/8 w - - 0 1", "2", "15"},
            {"8/1K2k3/4Q3/8/8/8/8/8 b - - 0 1", "0", "0"}, {"8/8/8/3K4/6Q1/8/8/4k3 w - - 0 1", "2", "7"},
            {"8/8/8/8/8/8/1K3R2/4k3 b - - 0 1", "0", "0"}, {"2k5/R7/8/8/8/1K6/8/8 b - - 0 1", "-2", "-18"},
            {"8/1K6/8/2k5/8/8/5R2/8 w - - 0 1", "2", "23"}, {"8/8/3R4/6K1/8/8/8/1k6 b - - 0 1", "-2", "-24"},
            {"6k1/8/5K2/3R4/8/8/8/8 w - - 0 1", "2", "3"}, {"8/8/R6k/8/8/7K/8/8 b - - 0 1", "-2", "-26"},
            {"k7/8/2K5/8/4R3/8/8/8 b - - 0 1", "-2", "-4"}, {"8/8/3k4/3P4/8/7K/8/8 b - - 0 1", "0", "0"},
            {"8/8/4P3/8/8/k7/2K5/8 w - - 0 1", "2", "1"}, {"8/4kP2/8/5K2/8/8/8/8 w - - 0 1", "0", "0"},
            {"8/7K/8/8/4P3/8/8/4k3 b - - 0 1", "-2", "-2"}, {"8/8/8/4K3/7k/8/7P/8 w - - 0 1", "0", "0"},
            {"8/7P/8/8/1K6/8/8/6k1 w - - 0 1", "2", "1"}, {"5k2/8/8/8/8/8/P7/6K1 b - - 0 1", "0", "0"},
            {"8/6P1/2K5/8/8/8/7k/8 w - - 0 1", "2", "1"},
    };

    static Path tables() {
        String env = System.getenv("STEINITZ_SYZYGY");
        if (env != null && !env.isBlank()) return Path.of(env);
        for (String c : new String[]{"src/test/resources/syzygy", "target/test-classes/syzygy"}) {
            if (Files.isDirectory(Path.of(c))) return Path.of(c);
        }
        return Path.of("src/test/resources/syzygy");
    }

    @Test
    void wdlAndDtzMatchReference() throws IOException {
        Syzygy s = Syzygy.open(tables().toString());
        assertTrue(s.maxPieces() >= 3);
        for (String[] c : CASES) {
            Board b = new Board(c[0]);
            assertEquals(Integer.parseInt(c[1]), s.probeWdl(b), "WDL " + c[0]);
            assertEquals(Integer.parseInt(c[2]), s.probeDtz(b), "DTZ " + c[0]);
        }
        assertTrue(s.errors().isEmpty());
    }

    @Test
    void missingTablesFailGracefully() throws IOException {
        Syzygy s = Syzygy.open(tables().toString());
        Board many = new Board("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1");
        assertEquals(Tablebase.FAIL, s.probeWdl(many), "Rochaderechte → keine Abfrage");
        Board kbnk = new Board("8/8/8/8/8/2k5/8/KBN5 w - - 0 1");
        if (s.maxPieces() < 4) assertEquals(Tablebase.FAIL, s.probeWdl(kbnk));
        assertThrows(IOException.class, () -> Syzygy.open("/gibt/es/nicht"));
    }

    @Test
    void corruptTableDoesNotCrash() throws IOException {
        Path dir = Files.createTempDirectory("syz");
        Files.write(dir.resolve("KQvK.rtbw"), new byte[80]); // falscher Header
        Syzygy s = Syzygy.open(dir.toString());
        assertEquals(Tablebase.FAIL, s.probeWdl(new Board("8/8/8/8/8/2k5/8/KQ6 w - - 0 1")));
        assertFalse(s.errors().isEmpty());
    }
}
