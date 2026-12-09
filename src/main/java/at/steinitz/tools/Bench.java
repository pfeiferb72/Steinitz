package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.search.Search;
import at.steinitz.search.SearchLimits;

import java.io.PrintStream;
import java.util.Locale;

/**
 * Benchmark-Suite: 12 feste Teststellungen (Pflichtenheft 6.4). Misst Knoten, NPS und Zeit bis Tiefe.
 * {@link #smpScaling} vergleicht 1/2/4/8 Threads (Time-to-Depth-Speedup) und erzeugt einen Bericht.
 */
public final class Bench {
    private Bench() {}

    public static final String[] POSITIONS = {
            Board.START_FEN,
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1",
            "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1",
            "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8",
            "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10",
            "r1bq1rk1/pp2bppp/2n1pn2/3p4/2PP4/2N1PN2/PP1BBPPP/R2QK2R w KQ - 0 9",
            "2r2rk1/pp1bqpp1/2nppn1p/2p3N1/1bP5/1PN3P1/PBQPPPBP/3R1RK1 w - - 0 1",
            "r1bqk2r/ppp2ppp/2n5/3np3/2B5/2NP1N2/PPP2PPP/R1BQK2R w KQkq - 0 7",
            "8/8/1p2k1p1/3p3p/1p1P1P1P/1P2PK2/8/8 w - - 0 1",
            "6k1/5p2/6p1/8/7p/8/6PP/6K1 b - - 0 1",
            "r2q1rk1/1b1nbppp/p2ppn2/1p6/3NP3/1BN1BP2/PPPQ2PP/2KR3R w - - 0 12",
    };

    public record Result(long nodes, long ms, long nps) { }

    public static Result run(int depth, int threads, PrintStream log) {
        Search s = new Search(new at.steinitz.eval.Evaluator(), 64);
        s.setThreads(threads);
        s.setOwnBook(false);
        long nodes = 0;
        long start = System.nanoTime();
        for (String fen : POSITIONS) {
            s.newGame();
            Search.SearchResult r = s.search(new Board(fen), SearchLimits.depth(depth));
            nodes += r.nodes();
            if (log != null) log.println("  " + r + "   [" + fen + "]");
        }
        long ms = Math.max(1, (System.nanoTime() - start) / 1_000_000);
        return new Result(nodes, ms, nodes * 1000 / ms);
    }

    /** SMP-Skalierung: Zeit bis zur festen Tiefe je Thread-Anzahl; liefert Markdown-Bericht. */
    public static String smpScaling(int depth, int[] threadCounts, PrintStream log) {
        StringBuilder sb = new StringBuilder();
        int cores = Runtime.getRuntime().availableProcessors();
        sb.append("# SMP-Skalierung (Lazy SMP)\n\n");
        sb.append(String.format(Locale.ROOT, "Prozessorkerne verfügbar: %d, Java %s, Tiefe %d, %d Stellungen%n%n",
                cores, System.getProperty("java.version"), depth, POSITIONS.length));
        sb.append("| Threads | Zeit (ms) | Knoten | NPS | Speedup (Zeit) | NPS-Faktor |\n|---|---|---|---|---|---|\n");
        long baseMs = 0, baseNps = 0;
        run(Math.min(depth, 8), 1, null); // JIT-Aufwärmlauf, damit der 1-Thread-Wert nicht benachteiligt wird
        for (int t : threadCounts) {
            Result r = run(depth, t, null);
            if (baseMs == 0) { baseMs = r.ms; baseNps = r.nps; }
            String row = String.format(Locale.ROOT, "| %d | %d | %d | %d | %.2f | %.2f |%n", t, r.ms, r.nodes, r.nps,
                    baseMs / (double) r.ms, r.nps / (double) baseNps);
            sb.append(row);
            if (log != null) log.print(row);
        }
        sb.append("\nHinweis: Speedup > Kernzahl ist nicht möglich; Messungen auf Maschinen mit weniger Kernen als Threads sind nur eingeschränkt aussagekräftig.\n");
        return sb.toString();
    }
}
