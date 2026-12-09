package at.steinitz.uci;

import at.steinitz.core.Board;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** UCI-Parsing und Protokollablauf (ohne Prozessgrenze). */
class UciSessionTest {

    /** Führt Befehle aus; das Eingabeende wird erst gemeldet, wenn eine laufende Suche "bestmove" geliefert hat. */
    private static String run(String commands) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(bos, true, StandardCharsets.UTF_8);
        long gos = commands.lines().filter(l -> l.startsWith("go")).count();
        BufferedReader in = new BufferedReader(new StringReader(commands)) {
            @Override public String readLine() throws java.io.IOException {
                String l = super.readLine();
                if (l != null) return l;
                long deadline = System.currentTimeMillis() + 20_000;
                while (System.currentTimeMillis() < deadline) {
                    long done;
                    synchronized (out) { done = bos.toString(StandardCharsets.UTF_8).lines().filter(x -> x.startsWith("bestmove")).count(); }
                    if (done >= gos) break;
                    try { Thread.sleep(5); } catch (InterruptedException e) { break; }
                }
                return null;
            }
        };
        new UciSession(in, out).run();
        return bos.toString(StandardCharsets.UTF_8);
    }

    @Test
    void handshakeAndOptions() throws Exception {
        String o = run("uci\nisready\nquit\n");
        assertTrue(o.contains("id name Steinitz"));
        for (String opt : new String[]{"Hash", "Threads", "MultiPV", "OwnBook", "SyzygyPath", "EvalFile", "UCI_LimitStrength", "UCI_Elo", "Ponder"})
            assertTrue(o.contains("option name " + opt + " "), opt);
        assertTrue(o.indexOf("uciok") < o.indexOf("readyok"));
    }

    @Test
    void positionAndGoDepth() throws Exception {
        String o = run("position startpos moves e2e4 e7e5 g1f3\ngo depth 6\nisready\n");
        String best = o.lines().filter(l -> l.startsWith("bestmove")).findFirst().orElseThrow();
        Board b = new Board();
        for (String m : new String[]{"e2e4", "e7e5", "g1f3"}) b.makeMove(b.parseUci(m));
        assertNotEquals(0, b.parseUci(best.split(" ")[1]), "bestmove muss legal sein: " + best);
        assertTrue(o.contains("info depth 6"));
        assertTrue(o.contains(" pv "));
    }

    @Test
    void fenPositionAndMate() throws Exception {
        String o = run("position fen 6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1\ngo mate 1\nisready\n");
        assertTrue(o.contains("score mate 1"));
        assertTrue(o.contains("bestmove d1d8"));
    }

    @Test
    void infiniteRequiresStop() throws Exception {
        String o = run("position startpos\ngo infinite\nisready\nstop\nquit\n");
        assertTrue(o.contains("readyok"));
        assertEquals(1, o.lines().filter(l -> l.startsWith("bestmove")).count());
    }

    @Test
    void errorsAreReportedNotFatal() throws Exception {
        String o = run("setoption name BookFile value /nicht/da.bin\nsetoption name SyzygyPath value /nicht/da\n"
                + "setoption name EvalFile value /nicht/da.snn\nposition startpos moves e2e5\nfoo\nisready\n");
        assertTrue(o.contains("ohne Buch"));
        assertTrue(o.contains("ohne Endspieldatenbank"));
        assertTrue(o.contains("klassische Bewertung"));
        assertTrue(o.contains("Illegaler Zug"));
        assertTrue(o.contains("Unbekannter Befehl"));
        assertTrue(o.contains("readyok"));
    }

    @Test
    void ponderAndPonderhit() throws Exception {
        String o = run("setoption name Ponder value true\nposition startpos\ngo ponder wtime 2000 btime 2000\nponderhit\nisready\n");
        assertTrue(o.lines().anyMatch(l -> l.startsWith("bestmove")));
    }

    @Test
    void tcpServerLoopbackOnly() {
        UciTcpServer s = new UciTcpServer(0, "0.0.0.0", null);
        assertThrows(java.io.IOException.class, s::serve, "LAN-Bindung ohne Passwort muss abgelehnt werden");
    }
}
