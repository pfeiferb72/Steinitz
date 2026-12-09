package at.steinitz.search;

import at.steinitz.core.Move;

/** Momentaufnahme einer Iteration (eine PV-Zeile). */
public final class SearchInfo {
    public int depth, seldepth, multipv = 1;
    public int score;          // Centipawns aus Sicht der Partei am Zug
    public boolean mate;       // score ist dann "mate N" (Züge, negativ = wird mattgesetzt)
    public int mateIn;
    public int bound;          // 0 exakt, 1 upperbound, 2 lowerbound
    public long nodes, nps, timeMs, tbhits;
    public int hashfull;
    public int[] pv = new int[0];

    public String toUci() {
        StringBuilder sb = new StringBuilder("info depth ").append(depth).append(" seldepth ").append(seldepth)
                .append(" multipv ").append(multipv).append(" score ");
        sb.append(mate ? "mate " + mateIn : "cp " + score);
        if (bound == 1) sb.append(" upperbound");
        else if (bound == 2) sb.append(" lowerbound");
        sb.append(" nodes ").append(nodes).append(" nps ").append(nps).append(" hashfull ").append(hashfull)
                .append(" tbhits ").append(tbhits).append(" time ").append(timeMs).append(" pv");
        for (int m : pv) sb.append(' ').append(Move.uci(m));
        return sb.toString();
    }

    public String scoreString() {
        if (mate) return (mateIn > 0 ? "#" : "#-") + Math.abs(mateIn);
        return String.format(java.util.Locale.ROOT, "%+.2f", score / 100.0);
    }
}
