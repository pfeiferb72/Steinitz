package at.steinitz.core;

/** Perft: zählt Blattknoten des legalen Zugbaums (Korrektheits- und Geschwindigkeitstest des Zuggenerators). */
public final class Perft {
    private Perft() {}

    public static long perft(Board b, int depth) {
        int[][] bufs = new int[depth + 1][256];
        return perft(b, depth, bufs);
    }

    private static long perft(Board b, int depth, int[][] bufs) {
        int[] buf = bufs[depth];
        int n = b.generateLegal(buf);
        if (depth <= 1) return depth == 1 ? n : 1;
        long total = 0;
        for (int i = 0; i < n; i++) {
            b.makeMove(buf[i]);
            total += perft(b, depth - 1, bufs);
            b.unmakeMove();
        }
        return total;
    }

    /** Divide-Ausgabe (pro Wurzelzug), hilfreich für Fehlersuche. */
    public static String divide(Board b, int depth) {
        StringBuilder sb = new StringBuilder();
        long total = 0;
        for (int m : b.legalMoves()) {
            b.makeMove(m);
            long c = depth > 1 ? perft(b, depth - 1) : 1;
            b.unmakeMove();
            total += c;
            sb.append(Move.uci(m)).append(": ").append(c).append('\n');
        }
        return sb.append("Total: ").append(total).toString();
    }
}
