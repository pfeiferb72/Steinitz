package at.steinitz.tools;

import at.steinitz.book.PolyglotBook;
import at.steinitz.egtb.Syzygy;
import at.steinitz.eval.Network;
import at.steinitz.search.SearchLimits;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Engine-Turnier (Rundenturnier) mit Kreuztabelle und Elo-Schätzung (Maximum Likelihood, Bradley-Terry).
 * Spieler: interne Steinitz-Konfigurationen oder externe UCI-Engines.
 * <pre>
 * --tournament --engine "name=S1500,elo=1500" --engine "name=Steinitz" --engine "name=SF8,cmd=/usr/bin/stockfish,option.Threads=1"
 *              [--games 20] [--tc 10+0.1 | --depth 8 | --nodes 20000 | --movetime 100] [--concurrency 2] [--pgn out.pgn]
 *              [--book buch.bin] [--syzygy pfad]
 * </pre>
 */
public final class Tournament {
    private Tournament() {}

    public record Spec(String name, Map<String, String> kv) { }

    public static Spec parseSpec(String s) {
        Map<String, String> kv = new LinkedHashMap<>();
        for (String part : s.split(",")) {
            int eq = part.indexOf('=');
            if (eq > 0) kv.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
        }
        return new Spec(kv.getOrDefault("name", "Steinitz"), kv);
    }

    public static Match.Factory factory(Spec spec, SearchLimits fixed, String fixedGo, PolyglotBook book) {
        Map<String, String> kv = spec.kv();
        if (kv.containsKey("cmd")) {
            return () -> {
                Map<String, String> opts = new LinkedHashMap<>();
                kv.forEach((k, v) -> { if (k.startsWith("option.")) opts.put(k.substring(7), v); });
                return new UciEnginePlayer(spec.name(), Arrays.asList(kv.get("cmd").split("\\s+")), opts, fixedGo);
            };
        }
        return () -> {
            Network net = kv.containsKey("eval") ? Network.load(new File(kv.get("eval"))) : null;
            EnginePlayer p = new EnginePlayer(spec.name(), net, Integer.parseInt(kv.getOrDefault("hash", "32")),
                    Integer.parseInt(kv.getOrDefault("threads", "1")), fixed);
            if (kv.containsKey("elo")) p.withElo(Integer.parseInt(kv.get("elo")));
            if (book != null && Boolean.parseBoolean(kv.getOrDefault("book", "false"))) p.withBook(book);
            return p;
        };
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || Arrays.asList(args).contains("--help")) {
            System.out.println("Verwendung: --tournament --engine \"name=A,elo=1800\" --engine \"name=B,cmd=/pfad/engine\" "
                    + "[--games 20] [--tc 10+0.1|--depth N|--nodes N|--movetime ms] [--concurrency N] [--pgn datei] [--syzygy pfad]");
            return;
        }
        List<Spec> specs = new ArrayList<>();
        Match.Config cfg = new Match.Config();
        SearchLimits fixed = null;
        String fixedGo = "";
        PolyglotBook book = null;
        int gamesPerPair = 20;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--engine" -> specs.add(parseSpec(args[++i]));
                case "--games" -> gamesPerPair = Integer.parseInt(args[++i]);
                case "--concurrency" -> cfg.concurrency = Integer.parseInt(args[++i]);
                case "--pgn" -> cfg.pgnOut = Path.of(args[++i]);
                case "--book" -> book = PolyglotBook.open(Path.of(args[++i]));
                case "--syzygy" -> cfg.tablebase = Syzygy.open(args[++i]);
                case "--tc" -> {
                    String[] p = args[++i].split("\\+");
                    cfg.baseMs = (long) (Double.parseDouble(p[0]) * 1000);
                    cfg.incMs = p.length > 1 ? (long) (Double.parseDouble(p[1]) * 1000) : 0;
                }
                case "--depth" -> { fixed = SearchLimits.depth(Integer.parseInt(args[++i])); fixedGo = "depth " + args[i]; cfg.useClock = false; }
                case "--nodes" -> { fixed = SearchLimits.nodes(Long.parseLong(args[++i])); fixedGo = "nodes " + args[i]; cfg.useClock = false; }
                case "--movetime" -> { fixed = SearchLimits.movetime(Long.parseLong(args[++i])); fixedGo = "movetime " + args[i]; cfg.useClock = false; }
                default -> throw new IllegalArgumentException("Unbekanntes Argument: " + args[i]);
            }
        }
        if (specs.size() < 2) throw new IllegalArgumentException("Mindestens zwei --engine Angaben erforderlich");
        cfg.games = gamesPerPair;
        cfg.event = "Steinitz Turnier";
        Result r = roundRobin(specs, cfg, fixed, fixedGo, book);
        System.out.println(r.report());
    }

    public record Result(List<String> names, double[][] points, int[][] games, double[] elo) {
        public String report() {
            StringBuilder sb = new StringBuilder("# Turnierergebnis\n\n| # | Engine | Punkte | Partien | Elo (rel.) |");
            for (int j = 0; j < names.size(); j++) sb.append(' ').append(j + 1).append(" |");
            sb.append("\n|---|---|---|---|---|").append("---|".repeat(names.size())).append('\n');
            Integer[] order = new Integer[names.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            Arrays.sort(order, (a, b) -> Double.compare(elo[b], elo[a]));
            for (int k = 0; k < order.length; k++) {
                int i = order[k];
                double pts = 0;
                int g = 0;
                for (int j = 0; j < names.size(); j++) { pts += points[i][j]; g += games[i][j]; }
                sb.append(String.format(Locale.ROOT, "| %d | %s | %.1f | %d | %+.0f |", k + 1, names.get(i), pts, g, elo[i]));
                for (int j = 0; j < names.size(); j++)
                    sb.append(i == j ? " – |" : String.format(Locale.ROOT, " %.1f/%d |", points[i][j], games[i][j]));
                sb.append('\n');
            }
            return sb.toString();
        }
    }

    public static Result roundRobin(List<Spec> specs, Match.Config cfg, SearchLimits fixed, String fixedGo, PolyglotBook book)
            throws Exception {
        int n = specs.size();
        double[][] pts = new double[n][n];
        int[][] gms = new int[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                final int a = i, b = j;
                System.err.println("Paarung " + specs.get(i).name() + " – " + specs.get(j).name());
                EloStats st = Match.run(factory(specs.get(i), fixed, fixedGo, book), factory(specs.get(j), fixed, fixedGo, book), cfg,
                        o -> System.err.println("  Partie " + (o.index() + 1) + ": " + o.game().result() + " (" + o.reason() + ")"));
                pts[a][b] = st.wins() + 0.5 * st.draws();
                pts[b][a] = st.losses() + 0.5 * st.draws();
                gms[a][b] = gms[b][a] = st.games();
                System.err.println("  " + st);
            }
        }
        List<String> names = specs.stream().map(Spec::name).toList();
        return new Result(names, pts, gms, fitElo(pts, gms));
    }

    /** Elo per Maximum-Likelihood (iterativ), Mittelwert 0. */
    public static double[] fitElo(double[][] pts, int[][] gms) {
        int n = pts.length;
        double[] r = new double[n];
        for (int iter = 0; iter < 2000; iter++) {
            double maxDelta = 0;
            for (int i = 0; i < n; i++) {
                double actual = 0, expected = 0, info = 0;
                for (int j = 0; j < n; j++) {
                    if (i == j || gms[i][j] == 0) continue;
                    double e = 1 / (1 + Math.pow(10, (r[j] - r[i]) / 400));
                    // Prior: je Paarung ein virtuelles Remis (verhindert unendliche Werte bei 100 %/0 %)
                    actual += pts[i][j] + 0.5;
                    expected += (gms[i][j] + 1) * e;
                    info += (gms[i][j] + 1) * e * (1 - e);
                }
                if (info <= 0) continue;
                // Newton-Schritt (gedämpft); Werte bei 0 % / 100 % werden unten begrenzt
                double delta = (actual - expected) / info * 400 / Math.log(10) * 0.5;
                delta = Math.max(-100, Math.min(100, delta));
                r[i] += delta;
                maxDelta = Math.max(maxDelta, Math.abs(delta));
            }
            double mean = Arrays.stream(r).average().orElse(0);
            for (int i = 0; i < n; i++) r[i] -= mean;
            if (maxDelta < 0.01) break;
        }
        for (int i = 0; i < n; i++) r[i] = Math.max(-1500, Math.min(1500, r[i]));
        return r;
    }
}
