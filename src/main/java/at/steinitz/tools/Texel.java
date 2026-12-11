package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.core.GameStatus;
import at.steinitz.core.Move;
import at.steinitz.eval.EvalParams;
import at.steinitz.eval.Evaluator;
import at.steinitz.search.Search;
import at.steinitz.search.SearchLimits;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Texel-Tuning der klassischen Bewertung (Entwicklerwerkzeug).
 * <pre>
 *   gen   OUT.epd SPIELE KNOTEN [THREADS]       Stellungen aus schnellen Selbstpartien sammeln (FEN;Ergebnis)
 *   label IN.epd OUT.epd UCI-ENGINE TIEFE [N]   Stellungen von einer Referenz-Engine bewerten lassen (FEN;Ergebnis;cp)
 *   tune  DATEN.epd EvalWeights.java [LAMBDA] [EPOCHEN]
 * </pre>
 * Zielwert je Stellung: {@code λ·σ(cp_ref) + (1−λ)·Ergebnis}; minimiert wird der mittlere quadratische Fehler zwischen
 * {@code σ(K·Bewertung)} und dem Ziel (Adam, volle Charge, leichte L2-Bindung an die Ausgangswerte).
 */
public final class Texel {
    private Texel() {}

    public static void main(String[] a) throws Exception {
        switch (a[0]) {
            case "gen" -> generate(Path.of(a[1]), Integer.parseInt(a[2]), Long.parseLong(a[3]), a.length > 4 ? Integer.parseInt(a[4]) : 1);
            case "label" -> label(Path.of(a[1]), Path.of(a[2]), a[3], Integer.parseInt(a[4]), a.length > 5 ? Integer.parseInt(a[5]) : 1);
            case "tune" -> tune(Path.of(a[1]), Path.of(a[2]), a.length > 3 ? Double.parseDouble(a[3]) : 0.75, a.length > 4 ? Integer.parseInt(a[4]) : 3000);
            default -> System.err.println("gen | label | tune");
        }
    }

    // ------------------------------------------------------------------ Stellungen sammeln

    static void generate(Path out, int games, long nodes, int threads) throws Exception {
        List<int[]> openings = Openings.all();
        AtomicInteger next = new AtomicInteger(), positions = new AtomicInteger();
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            List<Thread> ts = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int seed = t;
                Thread th = new Thread(() -> {
                    Search s = new Search(new Evaluator(), 16);
                    s.setOwnBook(false);
                    Search weak = new Search(new Evaluator(), 4);
                    weak.setOwnBook(false);
                    weak.setLimitStrength(true);
                    Random rnd = new Random(1000L * seed + System.nanoTime());
                    int g;
                    while ((g = next.getAndIncrement()) < games) {
                        List<String> fens = new ArrayList<>();
                        double result = playOne(s, weak, rnd, openings.get(rnd.nextInt(openings.size())), nodes, fens);
                        synchronized (w) {
                            try {
                                for (String f : fens) w.write(f + ";" + result + "\n");
                            } catch (IOException e) {
                                throw new RuntimeException(e);
                            }
                            positions.addAndGet(fens.size());
                        }
                        if ((g + 1) % 100 == 0) System.out.println((g + 1) + " Partien, " + positions.get() + " Stellungen");
                    }
                });
                th.start();
                ts.add(th);
            }
            for (Thread th : ts) th.join();
        }
    }

    private static double playOne(Search s, Search weak, Random rnd, int[] opening, long nodes, List<String> fens) {
        Board b = new Board();
        s.newGame();
        for (int m : opening) b.makeMove(m);
        int randomPlies = 4 + rnd.nextInt(8);
        int resign = 0;
        for (int ply = 0; ply < 400; ply++) {
            GameStatus st = GameStatus.of(b);
            if (st.isOver()) return st == GameStatus.WHITE_MATES ? 1 : st == GameStatus.BLACK_MATES ? 0 : 0.5;
            if (b.isRepetition(2) || b.isFiftyMoveDraw()) return 0.5;
            int move;
            int score;
            if (ply < randomPlies) {
                weak.setElo(1800 + rnd.nextInt(800));
                Search.SearchResult r = weak.search(b, SearchLimits.nodes(2000));
                move = r.bestMove();
                score = 0;
            } else {
                Search.SearchResult r = s.search(b, SearchLimits.nodes(nodes));
                move = r.bestMove();
                score = r.score();
                if (!b.inCheck() && !b.isCapture(move) && Move.promo(move) == 0 && Math.abs(score) < 3000 && ply >= randomPlies + 2)
                    fens.add(b.fen());
                int white = b.side == 0 ? score : -score;
                if (Math.abs(white) > 1500) {
                    if (++resign >= 6) return white > 0 ? 1 : 0;
                } else resign = 0;
            }
            if (move == Move.NONE) return 0.5;
            b.makeMove(move);
        }
        return 0.5;
    }

    // ------------------------------------------------------------------ Referenzbewertung

    static void label(Path in, Path out, String engine, int depth, int procs) throws Exception {
        List<String> lines = Files.readAllLines(in);
        String[] res = new String[lines.size()];
        AtomicInteger next = new AtomicInteger(), done = new AtomicInteger();
        List<Thread> ts = new ArrayList<>();
        for (int p = 0; p < procs; p++) {
            Thread th = new Thread(() -> {
                try {
                    Process pr = new ProcessBuilder(engine).redirectErrorStream(true).start();
                    BufferedWriter w = new BufferedWriter(new OutputStreamWriter(pr.getOutputStream()));
                    BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream()));
                    w.write("uci\nsetoption name Threads value 1\nsetoption name Hash value 16\nisready\n");
                    w.flush();
                    for (String l; (l = r.readLine()) != null; ) if (l.equals("readyok")) break;
                    int i;
                    while ((i = next.getAndIncrement()) < lines.size()) {
                        String fen = lines.get(i).split(";")[0];
                        w.write("position fen " + fen + "\ngo depth " + depth + "\n");
                        w.flush();
                        int cp = 0;
                        for (String l; (l = r.readLine()) != null; ) {
                            if (l.startsWith("info") && l.contains(" score ")) {
                                String[] tk = l.split(" ");
                                for (int k = 0; k < tk.length - 2; k++)
                                    if (tk[k].equals("score")) {
                                        int v = Integer.parseInt(tk[k + 2]);
                                        cp = tk[k + 1].equals("mate") ? (v > 0 ? 3000 : -3000) : v;
                                    }
                            }
                            if (l.startsWith("bestmove")) break;
                        }
                        boolean whiteToMove = fen.split(" ")[1].equals("w");
                        res[i] = lines.get(i) + ";" + (whiteToMove ? cp : -cp);
                        int d = done.incrementAndGet();
                        if (d % 20000 == 0) System.out.println(d + " bewertet");
                    }
                    w.write("quit\n");
                    w.flush();
                    pr.waitFor();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            th.start();
            ts.add(th);
        }
        for (Thread th : ts) th.join();
        try (BufferedWriter w = Files.newBufferedWriter(out)) {
            for (String s : res) if (s != null) w.write(s + "\n");
        }
    }

    // ------------------------------------------------------------------ Tuning

    private record Entry(int[] idx, float[] coef, float phase, float target) { }

    static void tune(Path data, Path out, double lambda, int epochs) throws Exception {
        List<Entry> es = new ArrayList<>(), valid = new ArrayList<>();
        int lineNo = 0;
        for (String line : Files.readAllLines(data)) {
            String[] p = line.split(";");
            if (p.length < 2) continue;
            Board b = new Board(p[0]);
            Evaluator.Trace t = Evaluator.trace(b);
            if (!t.linear()) continue;
            double result = Double.parseDouble(p[1]);
            double target = p.length > 2 ? lambda * sigmoid(Integer.parseInt(p[2]), 1) + (1 - lambda) * result : result;
            int nz = 0;
            for (double v : t.coef()) if (v != 0) nz++;
            int[] idx = new int[nz];
            float[] cf = new float[nz];
            int k = 0;
            for (int i = 0; i < t.coef().length; i++)
                if (t.coef()[i] != 0) { idx[k] = i; cf[k++] = (float) t.coef()[i]; }
            (lineNo++ % 10 == 0 ? valid : es).add(new Entry(idx, cf, t.phase(), (float) target));
        }
        System.out.println(es.size() + " Stellungen, " + EvalParams.COUNT + " Parameter");
        int n = EvalParams.COUNT;
        double[] mg = new double[n], eg = new double[n], mg0 = new double[n], eg0 = new double[n];
        int[][] init = Evaluator.weights();
        for (int i = 0; i < n; i++) { mg[i] = mg0[i] = init[0][i]; eg[i] = eg0[i] = init[1][i]; }
        double k = fitK(es, mg, eg);
        System.out.printf("K = %.3f, Fehler vorher = %.6f%n", k, error(es, mg, eg, k));
        // Adam
        double lr = Double.parseDouble(System.getProperty("texel.lr", "1.0")), b1 = 0.9, b2 = 0.999,
                reg = Double.parseDouble(System.getProperty("texel.reg", "2e-8"));
        double[] m1 = new double[2 * n], v1 = new double[2 * n];
        boolean[] fixed = new boolean[n], fixedMg = new boolean[n];
        fixed[EvalParams.MATERIAL + 5] = true; // König
        // Königstabelle im Mittelspiel bleibt handgesetzt: Die Trainingsdaten kennen keine Rochaderechte, getunt
        // würde e1 fast so gut wie g1 bewertet und die Engine rochiert ungern.
        if (!Boolean.getBoolean("texel.tuneKingMg"))
            for (int i = 0; i < 64; i++) {
                int idx = EvalParams.PST + 5 * 64 + i;
                mg[idx] = mg0[idx] = KING_MG[i];
                fixedMg[idx] = true;
            }
        // Glättung benachbarter Tabelleneinträge (Mobilität, Freibauern, Königsangriff, Bauernschild)
        double smooth = Double.parseDouble(System.getProperty("texel.smooth", "1e-7"));
        int[][] tables = {{EvalParams.MOB_KNIGHT, 9}, {EvalParams.MOB_BISHOP, 14}, {EvalParams.MOB_ROOK, 15},
                {EvalParams.MOB_QUEEN, 28}, {EvalParams.PASSED + 1, 6}, {EvalParams.PASSED_FREE + 1, 6},
                {EvalParams.PASSED_KING_THEM + 1, 6}, {EvalParams.PASSED_KING_US + 1, 6}, {EvalParams.PASSED_BLOCKED + 1, 6},
                {EvalParams.KING_ATTACK, EvalParams.KING_ATTACK_SIZE}, {EvalParams.SHIELD, 4}};
        for (int ep = 1; ep <= epochs; ep++) {
            double[] gm = new double[n], ge = new double[n];
            gradient(es, mg, eg, k, gm, ge);
            for (int[] t : tables)
                for (int i = t[0]; i < t[0] + t[1] - 1; i++) {
                    double dm = 2 * smooth * (mg[i] - mg[i + 1]), de = 2 * smooth * (eg[i] - eg[i + 1]);
                    gm[i] += dm; gm[i + 1] -= dm; ge[i] += de; ge[i + 1] -= de;
                }
            for (int i = 0; i < n; i++) {
                if (fixed[i]) continue;
                if (fixedMg[i]) gm[i] = 0;
                gm[i] += reg * (mg[i] - mg0[i]);
                ge[i] += reg * (eg[i] - eg0[i]);
                for (int s = 0; s < 2; s++) {
                    int j = 2 * i + s;
                    double g = s == 0 ? gm[i] : ge[i];
                    m1[j] = b1 * m1[j] + (1 - b1) * g;
                    v1[j] = b2 * v1[j] + (1 - b2) * g * g;
                    double mh = m1[j] / (1 - Math.pow(b1, ep)), vh = v1[j] / (1 - Math.pow(b2, ep));
                    double d = lr * mh / (Math.sqrt(vh) + 1e-12);
                    if (s == 0) mg[i] -= d; else eg[i] -= d;
                }
            }
            if (ep % 250 == 0) System.out.printf("Epoche %d: Fehler %.6f%n", ep, error(es, mg, eg, k));
        }
        System.out.printf("Validierung: vorher %.6f, nachher %.6f%n", error(valid, init0(mg0), init0(eg0), k), error(valid, mg, eg, k));
        writeWeights(out, mg, eg);
        System.out.println("geschrieben: " + out);
    }

    private static double[] init0(double[] v) { return v; }

    /** Handgesetzte Königstabelle (Mittelspiel, Sicht Weiß, a8 … h1): Rochadefelder deutlich besser als die Mitte. */
    static final int[] KING_MG = {
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -10, -20, -20, -20, -20, -20, -20, -10,
             20,  20,   0,   0,   0,   0,  20,  20,
             20,  30,  10,   0,   0,  10,  30,  20};

    private static double sigmoid(double s, double k) { return 1 / (1 + Math.pow(10, -k * s / 400)); }

    private static double eval(Entry e, double[] mg, double[] eg) {
        double m = 0, g = 0;
        for (int j = 0; j < e.idx.length; j++) { m += mg[e.idx[j]] * e.coef[j]; g += eg[e.idx[j]] * e.coef[j]; }
        return (m * e.phase + g * (24 - e.phase)) / 24;
    }

    private static double error(List<Entry> es, double[] mg, double[] eg, double k) {
        double sum = 0;
        for (Entry e : es) {
            double d = sigmoid(eval(e, mg, eg), k) - e.target;
            sum += d * d;
        }
        return sum / es.size();
    }

    private static double fitK(List<Entry> es, double[] mg, double[] eg) {
        double lo = 0.2, hi = 3;
        for (int it = 0; it < 40; it++) {
            double m1 = lo + (hi - lo) / 3, m2 = hi - (hi - lo) / 3;
            if (error(es, mg, eg, m1) < error(es, mg, eg, m2)) hi = m2; else lo = m1;
        }
        return (lo + hi) / 2;
    }

    private static void gradient(List<Entry> es, double[] mg, double[] eg, double k, double[] gm, double[] ge) {
        double c = Math.log(10) * k / 400;
        int threads = Runtime.getRuntime().availableProcessors();
        double[][] pm = new double[threads][gm.length], pe = new double[threads][ge.length];
        Thread[] ts = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            int tt = t;
            ts[t] = new Thread(() -> {
                for (int i = tt; i < es.size(); i += threads) {
                    Entry e = es.get(i);
                    double s = sigmoid(eval(e, mg, eg), k);
                    double g = 2 * (s - e.target) * s * (1 - s) * c / es.size();
                    double gmw = g * e.phase / 24, gew = g * (24 - e.phase) / 24;
                    for (int j = 0; j < e.idx.length; j++) {
                        pm[tt][e.idx[j]] += gmw * e.coef[j];
                        pe[tt][e.idx[j]] += gew * e.coef[j];
                    }
                }
            });
            ts[t].start();
        }
        for (Thread th : ts) {
            try { th.join(); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
        }
        for (int t = 0; t < threads; t++)
            for (int i = 0; i < gm.length; i++) { gm[i] += pm[t][i]; ge[i] += pe[t][i]; }
    }

    private static void writeWeights(Path out, double[] mg, double[] eg) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("package at.steinitz.eval;\n\n/** Gewichte der klassischen Bewertung (Mittelspiel/Endspiel), erzeugt von at.steinitz.tools.Texel. */\n");
        sb.append("final class EvalWeights {\n    private EvalWeights() {}\n\n");
        sb.append("    static final int[] MG = ").append(arr(mg)).append(";\n\n");
        sb.append("    static final int[] EG = ").append(arr(eg)).append(";\n}\n");
        Files.writeString(out, sb.toString());
    }

    private static String arr(double[] v) {
        StringBuilder s = new StringBuilder("{");
        for (int i = 0; i < v.length; i++) {
            if (i % 16 == 0) s.append("\n            ");
            s.append(Math.round(v[i]));
            if (i < v.length - 1) s.append(", ");
        }
        return s.append("}").toString();
    }
}
