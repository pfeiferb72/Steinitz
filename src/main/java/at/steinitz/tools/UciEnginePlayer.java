package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.io.Game;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Externe UCI-Engine als Prozess (z. B. Stockfish 8 als Abnahme-Referenz). */
public final class UciEnginePlayer implements Player {
    private final String name;
    private final Process proc;
    private final BufferedReader in;
    private final PrintStream out;
    private final String goSuffix;

    /**
     * @param command Programmpfad und Argumente
     * @param options UCI-Optionen (z. B. Threads=1, Hash=64)
     * @param goSuffix feste Limits wie "depth 10" oder "movetime 100"; leer = Uhr aus dem Match
     */
    public UciEnginePlayer(String name, List<String> command, Map<String, String> options, String goSuffix) throws IOException {
        this.name = name;
        this.goSuffix = goSuffix == null ? "" : goSuffix.trim();
        proc = new ProcessBuilder(command).redirectErrorStream(true).start();
        in = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
        out = new PrintStream(proc.getOutputStream(), true, StandardCharsets.UTF_8);
        send("uci");
        waitFor("uciok");
        for (Map.Entry<String, String> e : options.entrySet()) send("setoption name " + e.getKey() + " value " + e.getValue());
        send("isready");
        waitFor("readyok");
    }

    private void send(String s) { out.println(s); out.flush(); }

    private String waitFor(String prefix) throws IOException {
        String line;
        while ((line = in.readLine()) != null) if (line.startsWith(prefix)) return line;
        throw new IOException("Engine " + name + " hat die Verbindung beendet");
    }

    @Override public String name() { return name; }

    @Override
    public void newGame() {
        send("ucinewgame");
        send("isready");
        try { waitFor("readyok"); } catch (IOException e) { throw new IllegalStateException(e); }
    }

    @Override
    public MoveResult think(Game game, long wtime, long btime, long winc, long binc) {
        StringBuilder pos = new StringBuilder("position fen ").append(game.startFen());
        List<Integer> mv = new ArrayList<>(game.moves().subList(0, game.cursor()));
        if (!mv.isEmpty()) {
            pos.append(" moves");
            for (int m : mv) pos.append(' ').append(Move.uci(m));
        }
        send(pos.toString());
        String go = goSuffix.isEmpty() ? String.format("go wtime %d btime %d winc %d binc %d", wtime, btime, winc, binc) : "go " + goSuffix;
        send(go);
        int score = Integer.MIN_VALUE;
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("info") && line.contains(" score ")) {
                    String[] t = line.split("\\s+");
                    for (int i = 0; i < t.length - 2; i++) {
                        if (t[i].equals("score")) {
                            int v = Integer.parseInt(t[i + 2]);
                            score = t[i + 1].equals("mate") ? (v > 0 ? 32000 - v : -32000 - v) : v;
                        }
                    }
                } else if (line.startsWith("bestmove")) {
                    String uci = line.split("\\s+")[1];
                    Board b = game.board();
                    int m = b.parseUci(uci);
                    return new MoveResult(m, score);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Engine " + name + ": " + e.getMessage(), e);
        }
        throw new IllegalStateException("Engine " + name + " hat keinen Zug geliefert");
    }

    @Override
    public void close() {
        send("quit");
        try {
            if (!proc.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) proc.destroyForcibly();
        } catch (InterruptedException e) {
            proc.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }
}
