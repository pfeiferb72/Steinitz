package at.steinitz.rl;

import at.steinitz.core.Board;
import at.steinitz.eval.Evaluator;
import at.steinitz.eval.Network;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** Reinforcement-Learning-Bausteine: Persistenz, Lernfähigkeit, Reproduzierbarkeit des Selbstspiels. */
class RlTest {

    @Test
    void networkSaveLoadRoundTrip() throws Exception {
        Network n = Network.random(32, 5);
        File f = Files.createTempFile("net", ".snn").toFile();
        n.save(f);
        Network m = Network.load(f);
        Board b = new Board("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3");
        assertEquals(n.evaluateWhite(b), m.evaluateWhite(b));
        File bad = Files.createTempFile("bad", ".snn").toFile();
        Files.write(bad.toPath(), new byte[]{1, 2, 3, 4, 5});
        assertThrows(java.io.IOException.class, () -> Network.load(bad));
    }

    @Test
    void legacyNetworksStillLoad() throws Exception {
        // Altes Format SNN1: 768 Eingaben, unbegrenzte lineare Ausgabe
        Network old = new Network(8, 768);
        old.bounded = false;
        old.outScale = 400;
        old.b2 = 0.1f;
        File f = Files.createTempFile("old", ".snn").toFile();
        old.save(f);
        Network back = Network.load(f);
        assertEquals(768, back.inputs);
        assertFalse(back.bounded);
        assertEquals(40, back.evaluateWhite(new Board()));
    }

    @Test
    void correctionIsBounded() {
        Network n = Network.random(16, 1);
        n.b2 = 50f; // extrem
        assertTrue(Math.abs(n.evaluateWhite(new Board())) <= n.outScale + 0.5);
    }

    @Test
    void trainerReducesLoss() {
        // Synthetische Aufgabe: Weiß gewinnt genau dann, wenn ein weißer Bauer auf der 7. Reihe steht.
        Evaluator ev = new Evaluator();
        SplittableRandom r = new SplittableRandom(1);
        List<Sample> data = new ArrayList<>();
        for (int i = 0; i < 600; i++) {
            boolean adv = r.nextBoolean();
            String rank = rankWithPawn(r.nextInt(8));
            String fen = adv ? "k7/" + rank + "/8/8/8/8/8/7K w - - 0 1" : "k7/8/8/8/8/8/" + rank + "/7K w - - 0 1";
            data.add(Sample.of(new Board(fen), ev, 0, adv ? 1f : 0.5f));
        }
        Network n = Network.random(16, 3);
        NetTrainer t = new NetTrainer(n, 3e-3f);
        double before = t.loss(data, 1f);
        for (int e = 0; e < 30; e++) t.epoch(data, 1f, 32, new SplittableRandom(e));
        double after = t.loss(data, 1f);
        assertTrue(after < before * 0.7, "Verlust " + before + " → " + after);
    }

    private static String rankWithPawn(int file) {
        return (file > 0 ? String.valueOf(file) : "") + "P" + (7 - file > 0 ? String.valueOf(7 - file) : "");
    }

    @Test
    void selfPlayIsReproducible() {
        Network n = Network.random(16, 9);
        SelfPlay.Result a = SelfPlay.play(n, 300, 42, 2, null, 60);
        SelfPlay.Result b = SelfPlay.play(n, 300, 42, 2, null, 60);
        assertEquals(a.game().moves(), b.game().moves());
        assertEquals(a.samples().size(), b.samples().size());
        assertFalse(a.samples().isEmpty());
    }

    @Test
    void pipelineRunsEndToEnd() throws Exception {
        Trainer.Config c = new Trainer.Config();
        c.outDir = Files.createTempDirectory("rl");
        c.generations = 1;
        c.gamesPerGeneration = 4;
        c.nodesPerMove = 200;
        c.gateGames = 4;
        c.gateNodes = 200;
        c.maxPlies = 60;
        c.hidden = 16;
        c.concurrency = 2;
        Trainer t = new Trainer(c, null);
        java.nio.file.Path best = t.run();
        assertTrue(Files.exists(best));
        assertTrue(Files.exists(c.outDir.resolve("metrics.csv")));
        assertTrue(Files.exists(c.outDir.resolve("gen001.snn")));
        assertEquals(1, t.history().size());
    }
}
