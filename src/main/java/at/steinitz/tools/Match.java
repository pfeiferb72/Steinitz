package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.core.GameStatus;
import at.steinitz.core.Move;
import at.steinitz.egtb.Tablebase;
import at.steinitz.io.Game;
import at.steinitz.io.Pgn;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Spielt ein Match zwischen zwei Spielern mit Farbwechsel pro Eröffnung, optional parallel.
 * Uhr (Basis + Inkrement) oder feste Limits je Spieler; Adjudikation per Aufgabe-/Remis-Schwelle und Endspieldatenbank.
 */
public final class Match {
    @FunctionalInterface
    public interface Factory { Player create() throws Exception; }

    public static final class Config {
        public int games = 100;
        public int concurrency = 1;
        public long baseMs = 10_000, incMs = 100;
        public boolean useClock = true;
        public int maxPlies = 400;
        public int resignScore = 1000, resignMoves = 4;
        public int drawScore = 10, drawMoves = 8, drawMinPly = 80;
        public long timeMarginMs = 200;
        public Tablebase tablebase;
        public Path pgnOut;
        public List<int[]> openings = Openings.all();
        public String event = "Steinitz Match";
    }

    /** Ergebnis einer Partie aus Sicht von Weiß: 1, 0.5, 0. */
    public record GameOutcome(int index, boolean aWhite, double whiteScore, String reason, Game game) { }

    private Match() {}

    public static EloStats run(Factory fa, Factory fb, Config cfg, Consumer<GameOutcome> onGame) throws Exception {
        AtomicInteger next = new AtomicInteger();
        int[] wdl = new int[3];
        List<Game> games = Collections.synchronizedList(new ArrayList<>());
        List<Thread> threads = new ArrayList<>();
        List<Exception> errors = Collections.synchronizedList(new ArrayList<>());
        for (int t = 0; t < Math.max(1, cfg.concurrency); t++) {
            Thread th = new Thread(() -> {
                try (Player a = fa.create(); Player b = fb.create()) {
                    int i;
                    while ((i = next.getAndIncrement()) < cfg.games) {
                        boolean aWhite = (i % 2) == 0;
                        int[] opening = cfg.openings.isEmpty() ? new int[0] : cfg.openings.get((i / 2) % cfg.openings.size());
                        GameOutcome o = playGame(i, aWhite ? a : b, aWhite ? b : a, aWhite, opening, cfg);
                        double aScore = aWhite ? o.whiteScore : 1 - o.whiteScore;
                        synchronized (wdl) {
                            if (aScore == 1) wdl[0]++;
                            else if (aScore == 0) wdl[2]++;
                            else wdl[1]++;
                        }
                        games.add(o.game);
                        if (cfg.pgnOut != null) synchronized (Match.class) { Pgn.append(cfg.pgnOut, o.game); }
                        if (onGame != null) onGame.accept(o);
                    }
                } catch (Exception e) {
                    errors.add(e);
                }
            }, "match-" + t);
            th.start();
            threads.add(th);
        }
        for (Thread th : threads) th.join();
        if (!errors.isEmpty()) throw errors.get(0);
        return new EloStats(wdl[0], wdl[1], wdl[2]);
    }

    public static GameOutcome playGame(int index, Player white, Player black, boolean aWhite, int[] opening, Config cfg)
            throws IOException {
        white.newGame();
        black.newGame();
        Game g = new Game();
        g.tags.put("Event", cfg.event);
        g.tags.put("Round", String.valueOf(index + 1));
        g.tags.put("White", white.name());
        g.tags.put("Black", black.name());
        if (cfg.useClock) g.tags.put("TimeControl", cfg.baseMs / 1000 + "+" + cfg.incMs / 1000.0);
        for (int m : opening) g.play(m);
        long[] clock = {cfg.baseMs, cfg.baseMs};
        int resignCount = 0, drawCount = 0;
        int lastScore = 0;
        String reason = null;
        double whiteScore = 0.5;
        while (true) {
            Board b = g.board();
            GameStatus st = GameStatus.of(b);
            if (st.isOver()) {
                reason = st.describeDe();
                whiteScore = st == GameStatus.WHITE_MATES ? 1 : st == GameStatus.BLACK_MATES ? 0 : 0.5;
                break;
            }
            if (g.length() >= cfg.maxPlies) { reason = "Remis durch Zuglimit"; break; }
            if (cfg.tablebase != null && b.castling == 0 && b.pieceCount() <= cfg.tablebase.maxPieces()) {
                int w = cfg.tablebase.probeWdl(b);
                if (w != Tablebase.FAIL) {
                    int stm = w > 1 ? 1 : w < -1 ? -1 : 0;
                    double s = stm == 0 ? 0.5 : (stm > 0) == (b.side == 0) ? 1 : 0;
                    whiteScore = s;
                    reason = "Endspieldatenbank-Adjudikation";
                    break;
                }
            }
            Player p = b.side == 0 ? white : black;
            long t0 = System.nanoTime();
            Player.MoveResult r = p.think(g, clock[0], clock[1], cfg.incMs, cfg.incMs);
            long used = (System.nanoTime() - t0) / 1_000_000;
            if (cfg.useClock) {
                clock[b.side] -= used;
                if (clock[b.side] < -cfg.timeMarginMs) {
                    reason = p.name() + " Zeitüberschreitung";
                    whiteScore = b.side == 0 ? 0 : 1;
                    break;
                }
                clock[b.side] = Math.max(0, clock[b.side]) + cfg.incMs;
            }
            if (r.move() == Move.NONE || !b.isLegal(r.move())) {
                reason = p.name() + " illegaler Zug";
                whiteScore = b.side == 0 ? 0 : 1;
                break;
            }
            g.play(r.move());
            if (r.score() != Integer.MIN_VALUE) {
                int sc = r.score();
                // Aufgabe: Ziehender sieht sich deutlich verloren, Gegner sah sich zuvor deutlich gewinnend
                boolean agree = Math.abs(sc) >= cfg.resignScore && Math.abs(lastScore) >= cfg.resignScore
                        && Integer.signum(sc) == -Integer.signum(lastScore);
                resignCount = agree ? resignCount + 1 : 0;
                if (resignCount >= cfg.resignMoves) {
                    boolean moverLoses = sc < 0;
                    boolean whiteLoses = moverLoses == (b.side == 0);
                    reason = (whiteLoses ? white.name() : black.name()) + " gibt auf (Adjudikation)";
                    whiteScore = whiteLoses ? 0 : 1;
                    break;
                }
                if (g.length() >= cfg.drawMinPly && Math.abs(sc) <= cfg.drawScore) drawCount++;
                else drawCount = 0;
                if (drawCount >= cfg.drawMoves) { reason = "Remis-Adjudikation"; break; }
                lastScore = sc;
            }
        }
        String res = whiteScore == 1 ? "1-0" : whiteScore == 0 ? "0-1" : "1/2-1/2";
        g.setResult(res);
        g.tags.put("Termination", reason);
        return new GameOutcome(index, aWhite, whiteScore, reason, g);
    }
}
