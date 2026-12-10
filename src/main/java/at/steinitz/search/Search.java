package at.steinitz.search;

import at.steinitz.book.PolyglotBook;
import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.egtb.Tablebase;
import at.steinitz.eval.Evaluator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Such-Steuerung: verwaltet Optionen, Transpositionstabelle, Lazy-SMP-Worker, Zeitmanagement,
 * Eröffnungsbuch, Endspieldatenbank und Spielstärke-Begrenzung.
 * Eine Instanz führt höchstens eine Suche gleichzeitig aus.
 */
public final class Search {
    public static final int MAX_PLY = 128;
    public static final int INF = 32500;
    public static final int MATE = 32000;
    public static final int MATE_BOUND = MATE - MAX_PLY;
    public static final int TB_WIN = 30000;
    public static final int TB_BOUND = TB_WIN - MAX_PLY;
    public static final int MAX_THREADS = 256;
    public static final int MIN_ELO = 900, MAX_ELO = 2600;

    final Evaluator eval;
    final TranspositionTable tt;

    // Optionen
    private int threads = 1;
    private int multiPv = 1;
    private volatile PolyglotBook book;
    private boolean ownBook = true;
    volatile Tablebase tablebase;
    int tbProbeDepth = 1;
    private boolean limitStrength;
    private int elo = MAX_ELO;
    private long moveOverhead = 30;
    private final Random random = new Random();

    // Laufzeitzustand
    volatile boolean abort;
    private volatile boolean stopRequested;
    private volatile boolean waitForStop;
    private long startNanos;
    private long softMs = Long.MAX_VALUE, hardMs = Long.MAX_VALUE;
    long nodeLimit = -1;
    private Thread controller;
    private Worker[] workers = new Worker[0];
    private SearchResult lastResult;
    int effectiveMultiPv = 1;

    public Search() { this(new Evaluator(), 256); }

    public Search(Evaluator eval, int hashMb) {
        this.eval = eval;
        this.tt = new TranspositionTable(hashMb);
    }

    // ------------------------------------------------------------------ Optionen

    public Evaluator evaluator() { return eval; }
    public void setHashMb(int mb) { tt.resize(mb); }
    public void clearHash() { tt.clear(); }
    public void setThreads(int n) { threads = Math.max(1, Math.min(MAX_THREADS, n)); }
    public int threads() { return threads; }
    public void setMultiPv(int n) { multiPv = Math.max(1, Math.min(256, n)); }
    public void setBook(PolyglotBook b) { book = b; }
    public PolyglotBook book() { return book; }
    public void setOwnBook(boolean v) { ownBook = v; }
    public void setTablebase(Tablebase t) { tablebase = t; }
    public Tablebase tablebase() { return tablebase; }
    public void setTbProbeDepth(int d) { tbProbeDepth = Math.max(0, d); }
    public void setLimitStrength(boolean v) { limitStrength = v; }
    public void setElo(int e) { elo = Math.max(MIN_ELO, Math.min(MAX_ELO, e)); skillOverride = Double.NaN; }
    private double skillOverride = Double.NaN;

    private double skill() { return Double.isNaN(skillOverride) ? skillForElo(elo) : skillOverride; }
    public void setMoveOverhead(long ms) { moveOverhead = Math.max(0, ms); }
    public void setSeed(long seed) { random.setSeed(seed); }

    public void newGame() {
        tt.clear();
        workers = new Worker[0];
    }

    // ------------------------------------------------------------------ Steuerung

    /** Startet die Suche asynchron. Ergebnis über {@link SearchListener#onBestMove}. */
    public synchronized void start(Board root, SearchLimits limits, SearchListener listener) {
        stopAndWait();
        abort = false;
        stopRequested = false;
        waitForStop = limits.infinite || limits.ponder;
        Board pos = root.copy();
        SearchListener l = listener != null ? listener : new SearchListener() { };
        controller = new Thread(() -> run(pos, limits, l), "steinitz-search");
        controller.setDaemon(true);
        controller.start();
    }

    /** Synchrone Suche (für Selbstspiel, Turnier, Analyse). */
    public SearchResult search(Board root, SearchLimits limits) {
        start(root, limits, null);
        waitDone();
        return lastResult;
    }

    public void stop() {
        stopRequested = true;
        abort = true;
    }

    /** Pondertreffer: Suche läuft mit normaler Zeitkontrolle weiter. */
    public void ponderhit() {
        waitForStop = false;
        if (elapsedMs() >= softMs) abort = true;
    }

    public void waitDone() {
        Thread c = controller;
        if (c != null) {
            try { c.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    public boolean isRunning() {
        Thread c = controller;
        return c != null && c.isAlive();
    }

    public void stopAndWait() {
        if (isRunning()) {
            stop();
            waitDone();
        }
    }

    public SearchResult lastResult() { return lastResult; }

    long elapsedMs() { return (System.nanoTime() - startNanos) / 1_000_000; }

    /** Wird vom Haupt-Worker regelmäßig aufgerufen. */
    void checkLimits() {
        if (waitForStop) return;
        if (elapsedMs() >= hardMs) abort = true;
        if (nodeLimit > 0 && totalNodes() >= nodeLimit) abort = true;
    }

    long totalNodes() {
        long n = 0;
        for (Worker w : workers) if (w != null) n += w.nodes;
        return n;
    }

    long totalTbHits() {
        long n = 0;
        for (Worker w : workers) if (w != null) n += w.tbHits;
        return n;
    }

    // ------------------------------------------------------------------ Ablauf

    private void run(Board pos, SearchLimits limits, SearchListener l) {
        startNanos = System.nanoTime();
        try {
            runInternal(pos, limits, l);
        } catch (RuntimeException e) {
            l.onString("Interner Fehler in der Suche: " + e);
            int[] legal = pos.legalMoves();
            l.onBestMove(legal.length > 0 ? legal[0] : Move.NONE, Move.NONE);
        }
    }

    private void runInternal(Board pos, SearchLimits limits, SearchListener l) {
        int[] legal = pos.legalMoves();
        List<Integer> rootList = new ArrayList<>();
        for (int m : legal) {
            if (limits.searchMoves.isEmpty() || limits.searchMoves.contains(Move.uci(m))) rootList.add(m);
        }
        if (rootList.isEmpty()) {
            lastResult = new SearchResult(Move.NONE, Move.NONE, pos.inCheck() ? -MATE : 0, 0, 0, new int[0]);
            waitUntilStopped();
            l.onBestMove(Move.NONE, Move.NONE);
            return;
        }

        // Eröffnungsbuch
        PolyglotBook bk = book;
        if (ownBook && bk != null && !limits.infinite && limits.searchMoves.isEmpty()) {
            int bm = bk.pick(pos, random);
            if (bm != Move.NONE) {
                Board after = pos.copy();
                after.makeMove(bm);
                at.steinitz.io.Eco.Entry eco = at.steinitz.io.Eco.classify(after);
                l.onString("Buchzug " + Move.uci(bm) + (eco != null ? " (" + eco.eco() + " " + eco.name() + ")" : ""));
                lastResult = new SearchResult(bm, Move.NONE, 0, 0, 0, new int[]{bm});
                waitUntilStopped();
                l.onBestMove(bm, Move.NONE);
                return;
            }
        }

        // Endspieldatenbank an der Wurzel
        Tablebase tbase = tablebase;
        int[] rootMoves = rootList.stream().mapToInt(Integer::intValue).toArray();
        if (tbase != null && pos.castling == 0 && pos.pieceCount() <= tbase.maxPieces()) {
            TbRoot.Result r = TbRoot.rank(pos, rootMoves, tbase);
            if (r != null) {
                l.onString("Endspieldatenbank: WDL " + r.wdl() + ", DTZ " + r.dtz());
                if (!limits.infinite && !limits.ponder) {
                    int score = r.wdl() > 1 ? TB_WIN - 1 : r.wdl() < -1 ? -TB_WIN + 1 : 0;
                    SearchInfo info = new SearchInfo();
                    info.depth = 1; info.seldepth = 1; info.score = score; info.tbhits = 1;
                    info.pv = new int[]{r.best()};
                    l.onInfo(info);
                    lastResult = new SearchResult(r.best(), Move.NONE, score, 1, 1, info.pv);
                    l.onBestMove(r.best(), Move.NONE);
                    return;
                }
                rootMoves = r.preserving();
            }
        }

        // Zeitmanagement
        setupTime(pos, limits, rootMoves.length);
        int maxDepth = limits.depth > 0 ? Math.min(limits.depth, MAX_PLY - 1) : MAX_PLY - 1;
        nodeLimit = limits.nodes > 0 ? limits.nodes : -1;
        effectiveMultiPv = Math.min(multiPv, rootMoves.length);

        boolean weaken = limitStrength && elo < MAX_ELO && !limits.infinite;
        if (weaken) {
            double sk = skill();
            // Knotenbudget wächst exponentiell mit der Stufe; ganz oben normale Suche (beste Variante)
            double posSk = Math.max(0, sk);
            long cap = (long) (50 * Math.pow(2, posSk * 14));
            nodeLimit = nodeLimit > 0 ? Math.min(nodeLimit, cap) : cap;
            if (sk >= TOP_SKILL) {
                effectiveMultiPv = 1;
            } else {
                effectiveMultiPv = Math.min(sk < 0 ? 6 : sk >= 0.8 ? 2 : 4, rootMoves.length);
                if (sk < 0.8) maxDepth = Math.min(maxDepth, 1 + (int) Math.round(posSk * 12));
            }
        }

        tt.newSearch();
        int n = threads;
        if (workers.length != n) {
            workers = new Worker[n];
            for (int i = 0; i < n; i++) workers[i] = new Worker(this, i);
        }
        for (Worker w : workers) w.prepare(pos, rootMoves, maxDepth, limits.mate);

        Thread[] helpers = new Thread[n - 1];
        for (int i = 1; i < n; i++) {
            Worker w = workers[i];
            helpers[i - 1] = new Thread(w::iterate, "steinitz-helper-" + i);
            helpers[i - 1].setDaemon(true);
            helpers[i - 1].start();
        }
        Worker main = workers[0];
        main.listener = l;
        main.iterate();
        waitUntilStopped();
        abort = true;
        for (Thread h : helpers) {
            try { h.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }

        RootMove[] rms = main.rootMoves;
        RootMove bestRm = rms[0];
        // Lazy-SMP: tiefere Helfer-Ergebnisse berücksichtigen (Abstimmung nach Tiefe)
        if (!weaken && n > 1 && effectiveMultiPv == 1) {
            int bestDepth = main.completedDepth;
            for (int i = 1; i < n; i++) {
                Worker w = workers[i];
                RootMove r = w.rootMoves[0];
                if (w.completedDepth > bestDepth && r.score > -INF && r.pv.length > 0 && r.score >= bestRm.score) {
                    bestDepth = w.completedDepth;
                    bestRm = r;
                }
            }
        }
        int best = bestRm.move;
        if (weaken && skill() < TOP_SKILL) best = pickWeakened(rms);
        int ponder = Move.NONE;
        int[] pv = bestRm.move == best ? bestRm.pv : new int[]{best};
        if (pv.length > 1) ponder = pv[1];
        else ponder = ponderFromTt(pos, best);
        main.reportFinal();
        lastResult = new SearchResult(best, ponder, bestRm.score, main.completedDepth, totalNodes(), pv);
        l.onBestMove(best, ponder);
    }

    private void waitUntilStopped() {
        while (waitForStop && !stopRequested) {
            try { Thread.sleep(2); } catch (InterruptedException e) { return; }
        }
    }

    private int ponderFromTt(Board pos, int best) {
        Board b = pos.copy();
        b.makeMove(best);
        long d = tt.probe(b.hash);
        if (d != 0) {
            int m = TranspositionTable.move(d);
            if (b.isLegal(m)) return m;
        }
        return Move.NONE;
    }

    /**
     * Kalibrierung: interne Stärkestufe (0–1) → gemessene Elo (Partien gegen Stockfish 11 mit UCI_Elo,
     * CCRL-ähnliche Skala, siehe docs/Testbericht.md). Zwischenwerte werden linear interpoliert.
     */
    static final double TOP_SKILL = 0.9;
    static final double[] SKILL = {-1.0, -0.5, -0.25, 0.0, 0.15, 0.3, 0.5, 0.7, 0.8, 0.9, 1.0};
    static final double[] SKILL_ELO = {MIN_ELO, 950, 1000, 1270, 1320, 1450, 1770, 2120, 2400, 2550, MAX_ELO};

    /** Interne Stärkestufe für eine gewünschte Elo-Zahl. */
    public static double skillForElo(int elo) {
        if (elo <= SKILL_ELO[0]) return SKILL[0];
        for (int i = 1; i < SKILL.length; i++)
            if (elo <= SKILL_ELO[i])
                return SKILL[i - 1] + (SKILL[i] - SKILL[i - 1]) * (elo - SKILL_ELO[i - 1]) / (SKILL_ELO[i] - SKILL_ELO[i - 1]);
        return 1.0;
    }

    /** Nur für Kalibrierung: interne Stufe direkt setzen (−1 … 1). */
    public void setSkill(double skill) {
        elo = MIN_ELO;
        skillOverride = skill;
    }

    /** Bewusst schwächere Zugwahl: gewichtete Zufallsauswahl aus den MultiPV-Kandidaten. */
    private int pickWeakened(RootMove[] rms) {
        int k = Math.min(effectiveMultiPv, rms.length);
        int bestScore = rms[0].score;
        double sk = skill();
        // Stufen unter 0: minimale Suche, zusätzlich mehr Zufall (Anfängerbereich)
        double temp = sk >= 0 ? 6 + (1 - sk) * 90 : 96 - sk * 200;      // Centipawn-Temperatur
        double margin = sk >= 0 ? 30 + (1 - sk) * 300 : 330 - sk * 600; // max. erlaubter Verlust
        double[] w = new double[k];
        double sum = 0;
        for (int i = 0; i < k; i++) {
            if (rms[i].score <= -INF || bestScore - rms[i].score > margin) continue;
            w[i] = Math.exp((rms[i].score - bestScore) / temp);
            sum += w[i];
        }
        if (sum <= 0) return rms[0].move;
        double r = random.nextDouble() * sum;
        for (int i = 0; i < k; i++) {
            r -= w[i];
            if (r <= 0 && w[i] > 0) return rms[i].move;
        }
        return rms[0].move;
    }

    private void setupTime(Board pos, SearchLimits lim, int legalCount) {
        softMs = hardMs = Long.MAX_VALUE;
        if (lim.infinite) return;
        if (lim.movetime > 0) {
            softMs = hardMs = Math.max(1, lim.movetime - moveOverhead);
            return;
        }
        if (!lim.hasTimeControl()) return;
        long time = pos.side == 0 ? lim.wtime : lim.btime;
        long inc = pos.side == 0 ? lim.winc : lim.binc;
        if (time < 0) return;
        long avail = Math.max(1, time - moveOverhead);
        int mtg = lim.movestogo > 0 ? Math.min(lim.movestogo, 40) : 30;
        long soft = avail / mtg + inc * 3 / 4;
        long hard = Math.min(avail * 2 / 5, soft * 4);
        if (lim.movestogo == 1) hard = Math.max(1, avail - 10);
        soft = Math.min(soft, hard);
        if (legalCount == 1) { soft = Math.min(soft, 50); hard = Math.min(hard, 100); }
        softMs = Math.max(1, soft);
        hardMs = Math.max(1, hard);
    }

    /** Vom Haupt-Worker nach jeder Iteration: soll die nächste Iteration noch begonnen werden? */
    boolean shouldStopAfterIteration(int bestMoveChanges, int scoreDrop) {
        if (waitForStop || softMs == Long.MAX_VALUE) return false;
        double factor = 1.0 + Math.min(1.5, bestMoveChanges * 0.3) + (scoreDrop > 30 ? 0.5 : 0);
        return elapsedMs() >= softMs * Math.min(factor, 2.5) * 0.6;
    }

    int hashfull() { return tt.hashfull(); }

    /** Ergebnis einer abgeschlossenen Suche. */
    public record SearchResult(int bestMove, int ponderMove, int score, int depth, long nodes, int[] pv) {
        public String scoreString() {
            if (Math.abs(score) >= MATE_BOUND) {
                int mateIn = (MATE - Math.abs(score) + 1) / 2;
                return (score > 0 ? "#" : "#-") + mateIn;
            }
            return String.format(java.util.Locale.ROOT, "%+.2f", score / 100.0);
        }

        @Override public String toString() {
            return Move.uci(bestMove) + " " + scoreString() + " d" + depth + " n" + nodes + " pv " + Arrays.toString(pv);
        }
    }
}
