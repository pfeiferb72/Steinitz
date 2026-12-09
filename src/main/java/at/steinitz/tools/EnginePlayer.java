package at.steinitz.tools;

import at.steinitz.book.PolyglotBook;
import at.steinitz.eval.Evaluator;
import at.steinitz.eval.Network;
import at.steinitz.io.Game;
import at.steinitz.search.Search;
import at.steinitz.search.SearchLimits;

/** Interne Steinitz-Engine als Spieler (eigene Suche, eigene Hash-Tabelle). */
public final class EnginePlayer implements Player {
    private final String name;
    private final Search search;
    private final SearchLimits fixedLimits;

    /**
     * @param fixedLimits feste Limits (Tiefe/Knoten/Zugzeit); {@code null} = Uhr aus dem Match verwenden
     */
    public EnginePlayer(String name, Network net, int hashMb, int threads, SearchLimits fixedLimits) {
        this.name = name;
        Evaluator e = new Evaluator();
        e.setNetwork(net);
        this.search = new Search(e, hashMb);
        this.search.setThreads(threads);
        this.search.setOwnBook(false);
        this.fixedLimits = fixedLimits;
    }

    public Search search() { return search; }

    public EnginePlayer withBook(PolyglotBook b) {
        search.setBook(b);
        search.setOwnBook(b != null);
        return this;
    }

    public EnginePlayer withElo(int elo) {
        search.setLimitStrength(true);
        search.setElo(elo);
        return this;
    }

    @Override public String name() { return name; }

    @Override public void newGame() { search.newGame(); }

    @Override
    public MoveResult think(Game game, long wtime, long btime, long winc, long binc) {
        SearchLimits l;
        if (fixedLimits != null) {
            l = fixedLimits;
        } else {
            l = new SearchLimits();
            l.wtime = wtime;
            l.btime = btime;
            l.winc = winc;
            l.binc = binc;
        }
        Search.SearchResult r = search.search(game.board(), l);
        return new MoveResult(r.bestMove(), r.score());
    }
}
