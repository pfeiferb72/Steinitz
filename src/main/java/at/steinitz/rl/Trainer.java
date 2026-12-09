package at.steinitz.rl;

import at.steinitz.core.Board;
import at.steinitz.egtb.Syzygy;
import at.steinitz.egtb.Tablebase;
import at.steinitz.eval.Evaluator;
import at.steinitz.eval.Network;
import at.steinitz.io.Game;
import at.steinitz.io.Pgn;
import at.steinitz.search.SearchLimits;
import at.steinitz.tools.EloStats;
import at.steinitz.tools.EnginePlayer;
import at.steinitz.tools.Match;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reinforcement-Learning-Pipeline (Pflichtenheft M-10, S-05, 4.6):
 * Generation für Generation: Selbstspiel → Training (Ausgang + Bootstrapping über Suchbewertung) →
 * A/B-Gating per Match gegen den aktuellen Champion → Übernahme oder Verwerfen. Alle Ergebnisse werden
 * persistiert (Netze, Partien, Metriken), Fortschritt wird protokolliert und an Listener (GUI/Web) gemeldet.
 */
public final class Trainer {

    public static final class Config {
        public Path outDir = Path.of("training");
        public int generations = 5;
        public int gamesPerGeneration = 64;
        public long nodesPerMove = 3000;
        public int randomPlies = 4;
        public int maxPlies = 300;
        public int epochs = 4;
        public float learningRate = 1e-3f;
        public float lambda = 0.5f;
        public int batchSize = 256;
        public int hidden = 64;
        public int gateGames = 64;
        public long gateNodes = 3000;
        public double gateElo = 0.0;
        public int concurrency = Math.max(1, Runtime.getRuntime().availableProcessors());
        public long seed = 2026;
        public int replayGenerations = 3;
        public Path initNet;
        public Path pgnCorpus;
        public Tablebase tablebase;
        public int dashboardPort = -1;
    }

    public record Metrics(int generation, int games, int samples, double trainLoss, double validLoss,
                          double eloDelta, double eloError, boolean accepted, double cumulativeElo, long millis) { }

    public interface Listener {
        default void log(String line) { }
        default void metrics(Metrics m) { }
    }

    private final Config cfg;
    private final Listener listener;
    private final List<Metrics> history = Collections.synchronizedList(new ArrayList<>());
    private final AtomicBoolean cancelled = new AtomicBoolean();

    public Trainer(Config cfg, Listener listener) {
        this.cfg = cfg;
        this.listener = listener != null ? listener : new Listener() { };
    }

    public List<Metrics> history() { return history; }
    public void cancel() { cancelled.set(true); }

    private void log(String s) {
        String line = String.format(Locale.ROOT, "[%tT] %s", System.currentTimeMillis(), s);
        listener.log(line);
        try {
            Files.writeString(cfg.outDir.resolve("training.log"), line + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }

    /** Führt das Training aus und liefert den Pfad des besten Netzes. */
    public Path run() throws Exception {
        Files.createDirectories(cfg.outDir);
        MetricsServer server = null;
        if (cfg.dashboardPort >= 0) {
            server = new MetricsServer(cfg.dashboardPort, history);
            log("Trainings-Dashboard: http://127.0.0.1:" + server.port() + "/");
        }
        try {
            return runInternal();
        } finally {
            if (server != null) server.close();
        }
    }

    private Path runInternal() throws Exception {
        Network champion = cfg.initNet != null ? Network.load(cfg.initNet.toFile()) : Network.random(cfg.hidden, cfg.seed);
        Path best = cfg.outDir.resolve("best.snn");
        champion.save(best.toFile());
        log("Start: Netz " + champion.hidden + " Neuronen, Seed " + cfg.seed + ", " + cfg.concurrency + " Threads");

        List<List<Sample>> replay = new ArrayList<>();
        if (cfg.pgnCorpus != null) {
            List<Sample> corpus = samplesFromPgn(cfg.pgnCorpus);
            log("Referenzkorpus: " + corpus.size() + " Stellungen aus " + cfg.pgnCorpus);
            replay.add(corpus);
        }
        double cumulative = 0;
        ExecutorService pool = Executors.newFixedThreadPool(cfg.concurrency);
        try {
            for (int gen = 1; gen <= cfg.generations && !cancelled.get(); gen++) {
                long t0 = System.currentTimeMillis();
                // 1) Selbstspiel
                final Network playNet = champion.copy();
                final int g0 = gen;
                List<Future<SelfPlay.Result>> fs = new ArrayList<>();
                for (int i = 0; i < cfg.gamesPerGeneration; i++) {
                    final long seed = cfg.seed * 1_000_003L + g0 * 10_007L + i;
                    fs.add(pool.submit(() -> SelfPlay.play(playNet, cfg.nodesPerMove, seed, cfg.randomPlies, cfg.tablebase, cfg.maxPlies)));
                }
                List<Sample> genSamples = new ArrayList<>();
                int w = 0, d = 0, l = 0;
                Path pgn = cfg.outDir.resolve(String.format("selfplay-gen%03d.pgn", gen));
                Files.deleteIfExists(pgn);
                for (Future<SelfPlay.Result> f : fs) {
                    if (cancelled.get()) break;
                    SelfPlay.Result r = f.get();
                    genSamples.addAll(r.samples());
                    if (r.whiteScore() == 1) w++; else if (r.whiteScore() == 0) l++; else d++;
                    Pgn.append(pgn, r.game());
                }
                if (cancelled.get()) break;
                log(String.format(Locale.ROOT, "Gen %d: Selbstspiel %d Partien (+%d =%d -%d aus Weiß-Sicht), %d Stellungen",
                        gen, cfg.gamesPerGeneration, w, d, l, genSamples.size()));
                replay.add(genSamples);
                while (replay.size() > cfg.replayGenerations + (cfg.pgnCorpus != null ? 1 : 0)) replay.remove(cfg.pgnCorpus != null ? 1 : 0);

                // 2) Training (Train/Validierung 90/10, deterministisch gemischt)
                List<Sample> all = new ArrayList<>();
                for (List<Sample> r : replay) all.addAll(r);
                SplittableRandom rnd = new SplittableRandom(cfg.seed + gen);
                Collections.shuffle(all, new java.util.Random(cfg.seed + gen));
                int split = Math.max(1, all.size() / 10);
                List<Sample> valid = all.subList(0, split), train = all.subList(split, all.size());
                Network cand = champion.copy();
                NetTrainer nt = new NetTrainer(cand, cfg.learningRate);
                double before = nt.loss(valid, cfg.lambda);
                double trainLoss = 0;
                for (int e = 0; e < cfg.epochs; e++) trainLoss = nt.epoch(train, cfg.lambda, cfg.batchSize, rnd);
                double validLoss = nt.loss(valid, cfg.lambda);
                log(String.format(Locale.ROOT, "Gen %d: Training %d Beispiele, Train-Loss %.5f, Valid-Loss %.5f (vorher %.5f)",
                        gen, train.size(), trainLoss, validLoss, before));
                Path candPath = cfg.outDir.resolve(String.format("gen%03d.snn", gen));
                cand.save(candPath.toFile());

                // 3) A/B-Gating
                EloStats st = gate(cand, champion, cfg.gateGames, cfg.gateNodes, cfg.concurrency);
                boolean accept = st.elo() > cfg.gateElo;
                if (accept) {
                    champion = cand;
                    champion.save(best.toFile());
                    cumulative += st.elo();
                }
                log(String.format(Locale.ROOT, "Gen %d: Gating %s → %s", gen, st, accept ? "ÜBERNOMMEN" : "verworfen"));
                Metrics m = new Metrics(gen, cfg.gamesPerGeneration, genSamples.size(), trainLoss, validLoss,
                        st.elo(), st.errorMargin95(), accept, cumulative, System.currentTimeMillis() - t0);
                history.add(m);
                listener.metrics(m);
                writeMetrics();
            }
        } finally {
            pool.shutdownNow();
        }
        log("Fertig. Bestes Netz: " + best.toAbsolutePath() + " (UCI: setoption name EvalFile value " + best.toAbsolutePath() + ")");
        return best;
    }

    /** A/B-Match Kandidat gegen Champion. */
    public static EloStats gate(Network cand, Network champ, int games, long nodes, int concurrency) throws Exception {
        Match.Config mc = new Match.Config();
        mc.games = games;
        mc.concurrency = concurrency;
        mc.useClock = false;
        mc.event = "Steinitz RL-Gating";
        return Match.run(() -> new EnginePlayer("Kandidat", cand, 16, 1, SearchLimits.nodes(nodes)),
                () -> new EnginePlayer("Champion", champ, 16, 1, SearchLimits.nodes(nodes)), mc, null);
    }

    private void writeMetrics() throws IOException {
        StringBuilder csv = new StringBuilder("generation,games,samples,train_loss,valid_loss,elo_delta,elo_error95,accepted,cumulative_elo,ms\n");
        StringBuilder md = new StringBuilder("# Steinitz RL-Trainingsbericht\n\n| Gen | Partien | Stellungen | Train-Loss | Valid-Loss | Elo-Δ (±95 %) | Übernommen | Elo kumuliert |\n|---|---|---|---|---|---|---|---|\n");
        synchronized (history) {
            for (Metrics m : history) {
                csv.append(String.format(Locale.ROOT, "%d,%d,%d,%.6f,%.6f,%.1f,%.1f,%b,%.1f,%d%n", m.generation(), m.games(),
                        m.samples(), m.trainLoss(), m.validLoss(), m.eloDelta(), m.eloError(), m.accepted(), m.cumulativeElo(), m.millis()));
                md.append(String.format(Locale.ROOT, "| %d | %d | %d | %.5f | %.5f | %+.1f ± %.1f | %s | %+.1f |%n", m.generation(),
                        m.games(), m.samples(), m.trainLoss(), m.validLoss(), m.eloDelta(), m.eloError(), m.accepted() ? "ja" : "nein",
                        m.cumulativeElo()));
            }
        }
        Files.writeString(cfg.outDir.resolve("metrics.csv"), csv, StandardCharsets.UTF_8);
        Files.writeString(cfg.outDir.resolve("report.md"), md, StandardCharsets.UTF_8);
    }

    /** Trainingsbeispiele aus einem PGN-Korpus (Ziel = Partieausgang; Suchbewertung = klassische Bewertung). */
    public static List<Sample> samplesFromPgn(Path pgn) throws IOException {
        Evaluator ev = new Evaluator();
        List<Sample> res = new ArrayList<>();
        for (Game g : Pgn.load(pgn)) {
            float outcome = switch (g.result()) { case "1-0" -> 1f; case "0-1" -> 0f; case "1/2-1/2" -> 0.5f; default -> -1f; };
            if (outcome < 0) continue;
            Board b = new Board(g.startFen());
            for (int i = 0; i < g.length(); i++) {
                if (i >= 8 && !b.inCheck()) res.add(Sample.of(b, ev, ev.classicalWhite(b), outcome));
                b.makeMove(g.moves().get(i));
            }
        }
        return res;
    }

    // ------------------------------------------------------------------ CLI

    public static void main(String[] args) throws Exception {
        Config c = new Config();
        Path validateA = null, validateB = null;
        int validateGames = 1000;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--out" -> c.outDir = Path.of(args[++i]);
                case "--generations" -> c.generations = Integer.parseInt(args[++i]);
                case "--games" -> { c.gamesPerGeneration = Integer.parseInt(args[++i]); validateGames = c.gamesPerGeneration; }
                case "--nodes" -> c.nodesPerMove = Long.parseLong(args[++i]);
                case "--epochs" -> c.epochs = Integer.parseInt(args[++i]);
                case "--lr" -> c.learningRate = Float.parseFloat(args[++i]);
                case "--lambda" -> c.lambda = Float.parseFloat(args[++i]);
                case "--hidden" -> c.hidden = Integer.parseInt(args[++i]);
                case "--gate-games" -> c.gateGames = Integer.parseInt(args[++i]);
                case "--gate-nodes" -> c.gateNodes = Long.parseLong(args[++i]);
                case "--gate-elo" -> c.gateElo = Double.parseDouble(args[++i]);
                case "--concurrency" -> c.concurrency = Integer.parseInt(args[++i]);
                case "--seed" -> c.seed = Long.parseLong(args[++i]);
                case "--init" -> c.initNet = Path.of(args[++i]);
                case "--pgn" -> c.pgnCorpus = Path.of(args[++i]);
                case "--syzygy" -> c.tablebase = Syzygy.open(args[++i]);
                case "--dashboard" -> c.dashboardPort = Integer.parseInt(args[++i]);
                case "--validate" -> { validateA = Path.of(args[++i]); validateB = Path.of(args[++i]); }
                case "--help" -> { help(); return; }
                default -> throw new IllegalArgumentException("Unbekanntes Argument: " + args[i] + " (siehe --help)");
            }
        }
        if (validateA != null) {
            Network a = Network.load(validateA.toFile());
            Network b = "classical".equals(validateB.toString()) ? null : Network.load(validateB.toFile());
            System.out.println("Validierungsmatch " + validateA + " vs " + validateB + ", " + validateGames + " Partien ...");
            EloStats st = gate(a, b, validateGames, c.gateNodes, c.concurrency);
            System.out.println(st);
            System.out.println(st.eloLower95() > 0 ? "Stärkegewinn mit 95 % Konfidenz nachgewiesen."
                    : "Kein signifikanter Stärkegewinn (95 %).");
            return;
        }
        Trainer t = new Trainer(c, new Listener() {
            @Override public void log(String line) { System.out.println(line); }
        });
        t.run();
    }

    private static void help() {
        System.out.println("""
                Steinitz Reinforcement Learning
                  --out DIR            Ausgabeverzeichnis (Standard: training)
                  --generations N      Anzahl Generationen (5)
                  --games N            Selbstspielpartien je Generation (64)
                  --nodes N            Knoten je Zug im Selbstspiel (3000)
                  --epochs N --lr F --lambda F (0..1, Anteil Partieausgang vs. Suchbewertung) --hidden N
                  --gate-games N --gate-nodes N --gate-elo E   A/B-Gating (Übernahme wenn Elo-Δ > E)
                  --concurrency N --seed S --init netz.snn --pgn korpus.pgn --syzygy pfad
                  --dashboard PORT     Weboberfläche mit Trainingsmetriken (nur 127.0.0.1)
                  --validate A.snn B.snn [--games 1000]   Stärkevergleich mit 95-%-Konfidenz (B = 'classical' für ohne Netz)
                """);
    }

}
