package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.San;
import at.steinitz.egtb.Syzygy;
import at.steinitz.io.Game;
import at.steinitz.io.Pgn;
import at.steinitz.search.Search;
import at.steinitz.search.SearchLimits;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Automatische Partieanalyse (Blunder-Erkennung, Pflichtenheft S-07): bewertet jede Stellung vor und nach
 * dem gespielten Zug und klassifiziert den Bewertungsverlust (Ungenauigkeit / Fehler / grober Fehler).
 */
public final class Analysis {
    public enum Kind { OK, INACCURACY, MISTAKE, BLUNDER }

    public record MoveNote(int ply, String san, String bestSan, int evalBefore, int evalAfter, int loss, Kind kind) {
        public String symbol() {
            return switch (kind) { case BLUNDER -> "??"; case MISTAKE -> "?"; case INACCURACY -> "?!"; default -> ""; };
        }
    }

    public static final int INACCURACY = 50, MISTAKE = 100, BLUNDER = 200;

    private final Search search;
    private final SearchLimits limits;

    public Analysis(Search search, SearchLimits limits) {
        this.search = search;
        this.limits = limits;
    }

    private static int clamp(int cp) { return Math.max(-1000, Math.min(1000, cp)); }

    /** Analysiert alle Züge der Partie. Bewertungen in cp aus Sicht von Weiß. */
    public List<MoveNote> analyze(Game g, java.util.function.IntConsumer progress) {
        List<MoveNote> notes = new ArrayList<>();
        Board b = new Board(g.startFen());
        search.newGame();
        Search.SearchResult before = search.search(b, limits);
        for (int i = 0; i < g.length(); i++) {
            int m = g.moves().get(i);
            int side = b.side;
            String san = San.toSan(b, m);
            String bestSan = before.bestMove() != Move.NONE ? San.toSan(b, before.bestMove()) : "-";
            int scoreBefore = before.score(); // Sicht des Ziehenden
            b.makeMove(m);
            Search.SearchResult after = search.search(b, limits);
            int scoreAfter = -after.score(); // Sicht des Ziehenden
            if (after.bestMove() == Move.NONE) scoreAfter = b.inCheck() ? Search.MATE : 0;
            int loss = m == before.bestMove() ? 0 : Math.max(0, clamp(scoreBefore) - clamp(scoreAfter));
            Kind k = loss >= BLUNDER ? Kind.BLUNDER : loss >= MISTAKE ? Kind.MISTAKE : loss >= INACCURACY ? Kind.INACCURACY : Kind.OK;
            int wBefore = side == 0 ? scoreBefore : -scoreBefore;
            int wAfter = side == 0 ? scoreAfter : -scoreAfter;
            notes.add(new MoveNote(i, san, bestSan, wBefore, wAfter, loss, k));
            before = after;
            if (progress != null) progress.accept(i + 1);
        }
        return notes;
    }

    public static String report(Game g, List<MoveNote> notes) {
        StringBuilder sb = new StringBuilder();
        sb.append("## ").append(g.tags.getOrDefault("White", "?")).append(" – ").append(g.tags.getOrDefault("Black", "?"))
                .append(" (").append(g.result()).append(")\n\n");
        long[] loss = new long[2];
        int[] cnt = new int[2];
        int[][] kinds = new int[2][4];
        Board b = new Board(g.startFen());
        int startSide = b.side;
        for (MoveNote n : notes) {
            int side = (startSide + n.ply()) & 1;
            loss[side] += Math.min(n.loss(), 1000);
            cnt[side]++;
            kinds[side][n.kind().ordinal()]++;
        }
        sb.append("| Seite | Ø Verlust (ACPL) | Ungenauigkeiten | Fehler | Grobe Fehler |\n|---|---|---|---|---|\n");
        String[] sideName = {"Weiß", "Schwarz"};
        for (int s = 0; s < 2; s++)
            sb.append(String.format(Locale.ROOT, "| %s | %.0f | %d | %d | %d |%n", sideName[s],
                    cnt[s] == 0 ? 0.0 : loss[s] / (double) cnt[s], kinds[s][1], kinds[s][2], kinds[s][3]));
        sb.append("\n| Zug | Gespielt | Bewertung vorher → nachher (Weiß) | Verlust | Besser war |\n|---|---|---|---|---|\n");
        for (MoveNote n : notes) {
            if (n.kind() == Kind.OK) continue;
            int moveNo = b.fullmove + (startSide + n.ply()) / 2;
            String num = moveNo + (((startSide + n.ply()) & 1) == 0 ? "." : "...");
            sb.append(String.format(Locale.ROOT, "| %s | %s%s | %+.2f → %+.2f | %d | %s |%n", num, n.san(), n.symbol(),
                    n.evalBefore() / 100.0, n.evalAfter() / 100.0, n.loss(), n.bestSan()));
        }
        return sb.append('\n').toString();
    }

    /** CLI: --analyze partie.pgn [--depth 12 | --movetime ms] [--threads N] [--syzygy pfad] [--out bericht.md] */
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("Verwendung: --analyze partie.pgn [--depth 12|--movetime 500] [--threads 2] [--syzygy pfad] [--out bericht.md]");
            return;
        }
        Path pgn = Path.of(args[0]);
        SearchLimits lim = SearchLimits.depth(10);
        Path out = null;
        Search s = new Search(new at.steinitz.eval.Evaluator(), 128);
        s.setOwnBook(false);
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--depth" -> lim = SearchLimits.depth(Integer.parseInt(args[++i]));
                case "--movetime" -> lim = SearchLimits.movetime(Long.parseLong(args[++i]));
                case "--threads" -> s.setThreads(Integer.parseInt(args[++i]));
                case "--syzygy" -> s.setTablebase(Syzygy.open(args[++i]));
                case "--out" -> out = Path.of(args[++i]);
                default -> throw new IllegalArgumentException("Unbekanntes Argument: " + args[i]);
            }
        }
        Analysis a = new Analysis(s, lim);
        StringBuilder sb = new StringBuilder("# Steinitz Partieanalyse – ").append(pgn.getFileName()).append("\n\n");
        for (Game g : Pgn.load(pgn)) {
            System.err.println("Analysiere " + g.tags.get("White") + " – " + g.tags.get("Black") + " (" + g.length() + " Halbzüge)");
            sb.append(report(g, a.analyze(g, null)));
        }
        if (out != null) {
            Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
            System.err.println("Bericht geschrieben: " + out);
        } else {
            System.out.println(sb);
        }
    }
}
