package at.steinitz.uci;

import at.steinitz.Steinitz;
import at.steinitz.book.PolyglotBook;
import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.Perft;
import at.steinitz.egtb.Syzygy;
import at.steinitz.eval.Network;
import at.steinitz.search.Search;
import at.steinitz.search.SearchInfo;
import at.steinitz.search.SearchLimits;
import at.steinitz.search.SearchListener;
import at.steinitz.tools.Bench;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * UCI-Protokoll-Adapter (Universal Chess Interface). Liest Befehle zeilenweise, schreibt Antworten
 * thread-sicher. Wird für stdin/stdout und für TCP-Verbindungen verwendet.
 */
public final class UciSession {
    private final BufferedReader in;
    private final PrintStream out;
    private final Search search;
    private Board board = new Board();
    private boolean ponderEnabled;
    private String bookFile = "";
    private String syzygyPath = "";
    private String evalFile = "";

    public UciSession(BufferedReader in, PrintStream out) {
        this(in, out, new Search());
    }

    public UciSession(BufferedReader in, PrintStream out, Search search) {
        this.in = in;
        this.out = out;
        this.search = search;
    }

    private void send(String s) {
        synchronized (out) {
            out.println(s);
            out.flush();
        }
    }

    /** Hauptschleife; kehrt bei "quit" oder Ende der Eingabe zurück. */
    public void run() throws IOException {
        String line;
        while ((line = in.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) continue;
            try {
                if (!handle(line)) break;
            } catch (RuntimeException e) {
                send("info string Fehler bei '" + line + "': " + e.getMessage());
            }
        }
        search.stopAndWait();
    }

    /** Verarbeitet einen Befehl. Rückgabe false bei "quit". */
    public boolean handle(String line) {
        String[] t = line.split("\\s+");
        switch (t[0]) {
            case "uci" -> {
                send("id name " + Steinitz.NAME + " " + Steinitz.VERSION);
                send("id author " + Steinitz.AUTHOR + ", " + Steinitz.COMPANY);
                send("option name Hash type spin default 256 min 1 max 65536");
                send("option name Threads type spin default 1 min 1 max " + Search.MAX_THREADS);
                send("option name MultiPV type spin default 1 min 1 max 256");
                send("option name Ponder type check default false");
                send("option name OwnBook type check default true");
                send("option name BookFile type string default <empty>");
                send("option name SyzygyPath type string default <empty>");
                send("option name SyzygyProbeDepth type spin default 1 min 0 max 100");
                send("option name EvalFile type string default <empty>");
                send("option name EvalFileWeight type spin default 100 min 0 max 200");
                send("option name UCI_LimitStrength type check default false");
                send("option name UCI_Elo type spin default " + Search.MAX_ELO + " min " + Search.MIN_ELO + " max " + Search.MAX_ELO);
                send("option name UCI_AnalyseMode type check default false");
                send("option name Move Overhead type spin default 30 min 0 max 5000");
                send("option name Clear Hash type button");
                for (at.steinitz.eval.EvalPlugin p : at.steinitz.eval.Evaluator.plugins())
                    send("info string Bewertungs-Plugin aktiv: " + p.name());
                send("uciok");
            }
            case "isready" -> send("readyok");
            case "setoption" -> setOption(line);
            case "ucinewgame" -> {
                search.stopAndWait();
                search.newGame();
                board = new Board();
            }
            case "position" -> position(t);
            case "go" -> go(t);
            case "stop" -> search.stop();
            case "ponderhit" -> search.ponderhit();
            case "quit" -> {
                search.stopAndWait();
                return false;
            }
            // Erweiterungen (nicht Teil von UCI, wie bei gängigen Engines)
            case "d" -> send(board.toString());
            case "eval" -> send("info string Bewertung (Weiß-Sicht): " + search.evaluator().evaluateWhite(board) + " cp");
            case "perft" -> {
                int depth = t.length > 1 ? Integer.parseInt(t[1]) : 5;
                long st = System.nanoTime();
                send(Perft.divide(board.copy(), depth));
                send("info string perft zeit " + (System.nanoTime() - st) / 1_000_000 + " ms");
            }
            case "bench" -> {
                int depth = t.length > 1 ? Integer.parseInt(t[1]) : 10;
                Bench.Result r = Bench.run(depth, search.threads(), null);
                send("info string bench nodes " + r.nodes() + " nps " + r.nps() + " time " + r.ms() + " ms");
            }
            default -> send("info string Unbekannter Befehl: " + line);
        }
        return true;
    }

    private void setOption(String line) {
        int ni = line.indexOf(" name ");
        if (ni < 0) return;
        int vi = line.indexOf(" value ");
        String name = (vi > 0 ? line.substring(ni + 6, vi) : line.substring(ni + 6)).trim();
        String value = vi > 0 ? line.substring(vi + 7).trim() : "";
        if (value.equals("<empty>")) value = "";
        search.stopAndWait();
        switch (name.toLowerCase(Locale.ROOT)) {
            case "hash" -> search.setHashMb(Integer.parseInt(value));
            case "threads" -> search.setThreads(Integer.parseInt(value));
            case "multipv" -> search.setMultiPv(Integer.parseInt(value));
            case "ponder" -> ponderEnabled = Boolean.parseBoolean(value);
            case "ownbook" -> search.setOwnBook(Boolean.parseBoolean(value));
            case "bookfile" -> {
                bookFile = value;
                if (value.isEmpty()) { search.setBook(null); return; }
                try {
                    PolyglotBook b = PolyglotBook.open(Path.of(value));
                    search.setBook(b);
                    send("info string Eröffnungsbuch geladen: " + b);
                } catch (IOException | RuntimeException e) {
                    search.setBook(null);
                    send("info string Eröffnungsbuch konnte nicht geladen werden, spiele ohne Buch: " + e.getMessage());
                }
            }
            case "syzygypath" -> {
                syzygyPath = value;
                if (value.isEmpty()) { search.setTablebase(null); return; }
                try {
                    Syzygy s = Syzygy.open(value);
                    search.setTablebase(s);
                    send("info string Syzygy geladen: " + s.tableCount() + " Tabellen, bis " + s.maxPieces() + " Steine");
                } catch (IOException | RuntimeException e) {
                    search.setTablebase(null);
                    send("info string Syzygy konnte nicht geladen werden, spiele ohne Endspieldatenbank: " + e.getMessage());
                }
            }
            case "syzygyprobedepth" -> search.setTbProbeDepth(Integer.parseInt(value));
            case "evalfile" -> {
                evalFile = value;
                if (value.isEmpty()) { search.evaluator().setNetwork(null); return; }
                try {
                    Network n = Network.load(new File(value));
                    search.evaluator().setNetwork(n);
                    search.clearHash();
                    send("info string Netz geladen: " + value + " (" + n.hidden + " Neuronen)");
                } catch (IOException | RuntimeException e) {
                    search.evaluator().setNetwork(null);
                    send("info string Netz konnte nicht geladen werden, nutze klassische Bewertung: " + e.getMessage());
                }
            }
            case "evalfileweight" -> search.evaluator().setNetworkWeight(Integer.parseInt(value));
            case "uci_limitstrength" -> search.setLimitStrength(Boolean.parseBoolean(value));
            case "uci_elo" -> search.setElo(Integer.parseInt(value));
            case "move overhead" -> search.setMoveOverhead(Long.parseLong(value));
            case "clear hash" -> search.clearHash();
            case "uci_analysemode" -> { }
            default -> send("info string Unbekannte Option: " + name);
        }
    }

    private void position(String[] t) {
        search.stopAndWait();
        int i = 1;
        Board b;
        if (t.length > 1 && t[1].equals("startpos")) {
            b = new Board();
            i = 2;
        } else if (t.length > 1 && t[1].equals("fen")) {
            StringBuilder fen = new StringBuilder();
            i = 2;
            while (i < t.length && !t[i].equals("moves")) fen.append(t[i++]).append(' ');
            b = new Board(fen.toString().trim());
        } else {
            send("info string Ungültiger position-Befehl");
            return;
        }
        if (i < t.length && t[i].equals("moves")) {
            for (i = i + 1; i < t.length; i++) {
                int m = b.parseUci(t[i]);
                if (m == Move.NONE) {
                    send("info string Illegaler Zug in position: " + t[i]);
                    break;
                }
                b.makeMove(m);
            }
        }
        board = b;
    }

    private void go(String[] t) {
        SearchLimits l = new SearchLimits();
        List<String> keywords = Arrays.asList("searchmoves", "ponder", "wtime", "btime", "winc", "binc", "movestogo",
                "depth", "nodes", "mate", "movetime", "infinite");
        for (int i = 1; i < t.length; i++) {
            switch (t[i]) {
                case "wtime" -> l.wtime = Long.parseLong(t[++i]);
                case "btime" -> l.btime = Long.parseLong(t[++i]);
                case "winc" -> l.winc = Long.parseLong(t[++i]);
                case "binc" -> l.binc = Long.parseLong(t[++i]);
                case "movestogo" -> l.movestogo = Integer.parseInt(t[++i]);
                case "depth" -> l.depth = Integer.parseInt(t[++i]);
                case "nodes" -> l.nodes = Long.parseLong(t[++i]);
                case "mate" -> l.mate = Integer.parseInt(t[++i]);
                case "movetime" -> l.movetime = Long.parseLong(t[++i]);
                case "infinite" -> l.infinite = true;
                case "ponder" -> l.ponder = true;
                case "searchmoves" -> {
                    while (i + 1 < t.length && !keywords.contains(t[i + 1])) l.searchMoves.add(t[++i]);
                }
                default -> { }
            }
        }
        search.start(board, l, new SearchListener() {
            @Override public void onInfo(SearchInfo info) { send(info.toUci()); }
            @Override public void onString(String s) { send("info string " + s); }
            @Override public void onBestMove(int best, int ponder) {
                String s = "bestmove " + Move.uci(best);
                if (ponder != Move.NONE && ponderEnabled) s += " ponder " + Move.uci(ponder);
                send(s);
            }
        });
    }

    public String bookFile() { return bookFile; }
    public String syzygyPath() { return syzygyPath; }
    public String evalFile() { return evalFile; }
}
