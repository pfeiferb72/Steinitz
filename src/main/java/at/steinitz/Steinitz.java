package at.steinitz;

import at.steinitz.core.Board;
import at.steinitz.core.Perft;
import at.steinitz.tools.Analysis;
import at.steinitz.tools.Bench;
import at.steinitz.tools.Tournament;
import at.steinitz.rl.Trainer;
import at.steinitz.uci.UciSession;
import at.steinitz.uci.UciTcpServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * STEINITZ – Austrian Chess Engine. Einstiegspunkt für GUI, UCI (stdin/stdout, TCP) und Werkzeuge.
 * <pre>
 *   java -jar steinitz.jar                 GUI (falls vorhanden, sonst UCI)
 *   java -jar steinitz.jar --uci           UCI über stdin/stdout
 *   java -jar steinitz.jar --tcp [--port 7777] [--bind 127.0.0.1] [--password pw]
 *   java -jar steinitz.jar --perft 6 [fen] | --bench [tiefe] [threads] | --smp [tiefe]
 *   java -jar steinitz.jar --train ...     Reinforcement Learning (Selbstspiel)
 *   java -jar steinitz.jar --tournament ...| --analyze partie.pgn
 * </pre>
 *
 * <p>Software by Bernhard Pfeifer · HNP DataTech Consulting GmbH<br>
 * © 2026 Bernhard Pfeifer, HNP DataTech Consulting GmbH</p>
 */
public final class Steinitz {
    public static final String NAME = "Steinitz";
    public static final String VERSION = "1.4.0";
    public static final String AUTHOR = "Bernhard Pfeifer";
    public static final String COMPANY = "HNP DataTech Consulting GmbH";
    public static final String WEBSITE = "https://hnp-datatech.at";
    public static final String CREDIT = "Software by " + AUTHOR + " · " + COMPANY;
    public static final String COPYRIGHT = "© 2026 " + AUTHOR + ", " + COMPANY;
    public static final String TAGLINE = "Inspired by the first. Built to be the best.";
    public static final String BANNER = "♚ STEINITZ · Austrian Chess Engine · EST. 2026 · AUSTRIA";

    private Steinitz() {}

    public static void main(String[] args) throws Exception {
        System.setOut(new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true, StandardCharsets.UTF_8));
        if (args.length == 0) {
            if (!java.awt.GraphicsEnvironment.isHeadless() && guiAvailable()) {
                Class.forName("at.steinitz.gui.SteinitzApp").getMethod("launch").invoke(null);
                return;
            }
            uci();
            return;
        }
        switch (args[0]) {
            case "--uci", "uci" -> uci();
            case "--gui" -> Class.forName("at.steinitz.gui.SteinitzApp").getMethod("launch").invoke(null);
            case "--tcp" -> {
                int port = Integer.parseInt(opt(args, "--port", "7777"));
                new UciTcpServer(port, opt(args, "--bind", "127.0.0.1"), opt(args, "--password", null)).serve();
            }
            case "--perft" -> {
                int depth = args.length > 1 ? Integer.parseInt(args[1]) : 5;
                String fen = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : Board.START_FEN;
                long st = System.nanoTime();
                long n = Perft.perft(new Board(fen), depth);
                long ms = Math.max(1, (System.nanoTime() - st) / 1_000_000);
                System.out.println("perft(" + depth + ") = " + n + " in " + ms + " ms (" + n * 1000 / ms + " Blätter/s)");
            }
            case "--bench" -> {
                int depth = args.length > 1 ? Integer.parseInt(args[1]) : 10;
                int threads = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                Bench.Result r = Bench.run(depth, threads, System.out);
                System.out.println("Knoten " + r.nodes() + "  Zeit " + r.ms() + " ms  NPS " + r.nps());
            }
            case "--smp" -> {
                int depth = args.length > 1 ? Integer.parseInt(args[1]) : 11;
                System.out.println(Bench.smpScaling(depth, new int[]{1, 2, 4, 8}, System.out));
            }
            case "--train" -> Trainer.main(Arrays.copyOfRange(args, 1, args.length));
            case "--tournament" -> Tournament.main(Arrays.copyOfRange(args, 1, args.length));
            case "--analyze" -> Analysis.main(Arrays.copyOfRange(args, 1, args.length));
            case "--version" -> System.out.println(NAME + " " + VERSION + " – " + TAGLINE + "\n" + COPYRIGHT);
            default -> help();
        }
    }

    private static boolean guiAvailable() {
        try {
            Class.forName("at.steinitz.gui.SteinitzApp");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static void uci() throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        out.println(NAME + " " + VERSION + " – " + TAGLINE + " – " + COPYRIGHT);
        new UciSession(in, out).run();
    }

    static String opt(String[] args, String name, String def) {
        for (int i = 0; i < args.length - 1; i++) if (args[i].equals(name)) return args[i + 1];
        return def;
    }

    private static void help() {
        System.out.println(BANNER + "\n" + TAGLINE + "\n" + CREDIT + "\n" + COPYRIGHT + "\n\n"
                + "Verwendung:\n"
                + "  java -jar steinitz.jar                    GUI starten\n"
                + "  java -jar steinitz.jar --uci              UCI über stdin/stdout\n"
                + "  java -jar steinitz.jar --tcp [--port 7777] [--bind 127.0.0.1] [--password pw]\n"
                + "  java -jar steinitz.jar --perft <tiefe> [fen]\n"
                + "  java -jar steinitz.jar --bench [tiefe] [threads]\n"
                + "  java -jar steinitz.jar --smp [tiefe]      SMP-Skalierungsbericht\n"
                + "  java -jar steinitz.jar --train --help     Reinforcement Learning\n"
                + "  java -jar steinitz.jar --tournament --help\n"
                + "  java -jar steinitz.jar --analyze <partie.pgn> [--depth 12] [--out report.md]\n"
                + "  java -jar steinitz.jar --version");
    }
}
