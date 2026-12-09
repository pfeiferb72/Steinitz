package at.steinitz.search;

import java.util.ArrayList;
import java.util.List;

/** Suchlimits gemäß UCI "go": Zeitkontrolle, Tiefe, Knoten, Matt-Suche, unendlich, Pondern. */
public final class SearchLimits {
    public long wtime = -1, btime = -1, winc, binc;
    public int movestogo;
    public long movetime = -1;
    public int depth = -1;
    public long nodes = -1;
    public int mate = -1;
    public boolean infinite;
    public boolean ponder;
    public List<String> searchMoves = new ArrayList<>();

    public static SearchLimits depth(int d) { SearchLimits l = new SearchLimits(); l.depth = d; return l; }
    public static SearchLimits nodes(long n) { SearchLimits l = new SearchLimits(); l.nodes = n; return l; }
    public static SearchLimits movetime(long ms) { SearchLimits l = new SearchLimits(); l.movetime = ms; return l; }
    public static SearchLimits infinite() { SearchLimits l = new SearchLimits(); l.infinite = true; return l; }

    public boolean hasTimeControl() { return wtime >= 0 || btime >= 0; }
}
