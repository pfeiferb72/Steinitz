package at.steinitz.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Elo-Wertung des Benutzers aus gewerteten Partien gegen die Engine.
 * <ul>
 *   <li>Startwert 1500; die ersten {@value #PROVISIONAL_GAMES} Partien gelten als vorläufig (K = 40), danach K = 20
 *       (wie bei FIDE für neue bzw. etablierte Spieler).</li>
 *   <li>Erwartungswert E = 1 / (1 + 10^((R_gegner − R_spieler)/400)), neue Wertung R' = R + K·(S − E).</li>
 *   <li>Die Gegnerstärke ist die eingestellte Engine-Elo (volle Stärke = {@code maxEngineElo}). Diese Skala ist
 *       nicht gegen Menschen kalibriert; die Zahl ist daher relativ zu Steinitz zu verstehen.</li>
 * </ul>
 * Persistenz als CSV (eine Zeile je Partie), standardmäßig in {@code ~/.steinitz/elo.csv}.
 */
public final class PlayerRating {
    public static final int START = 1500;
    public static final int PROVISIONAL_GAMES = 20;

    /** Eine gewertete Partie. score: 1 Sieg, 0.5 Remis, 0 Niederlage (Sicht des Spielers). */
    public record Entry(String date, int opponentElo, double score, String color, int before, int after, String note) {
        String csv() {
            return String.join(";", date, String.valueOf(opponentElo), String.valueOf(score), color,
                    String.valueOf(before), String.valueOf(after), note.replace(";", ","));
        }

        static Entry parse(String line) {
            String[] p = line.split(";", -1);
            return new Entry(p[0], Integer.parseInt(p[1]), Double.parseDouble(p[2]), p[3], Integer.parseInt(p[4]),
                    Integer.parseInt(p[5]), p.length > 6 ? p[6] : "");
        }
    }

    private final Path file;
    private final List<Entry> history = new ArrayList<>();

    public PlayerRating(Path file) {
        this.file = file;
        load();
    }

    public static Path defaultFile() {
        return Path.of(System.getProperty("user.home"), ".steinitz", "elo.csv");
    }

    private void load() {
        if (file == null || !Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) continue;
                try { history.add(Entry.parse(line)); } catch (RuntimeException ignored) { /* defekte Zeile überspringen */ }
            }
        } catch (IOException ignored) {
            // Wertung startet dann neu; die Datei wird beim nächsten Speichern ersetzt
        }
    }

    private void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            StringBuilder sb = new StringBuilder("# datum;gegner_elo;ergebnis;farbe;elo_vorher;elo_nachher;hinweis\n");
            for (Entry e : history) sb.append(e.csv()).append('\n');
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("Elo-Wertung konnte nicht gespeichert werden: " + e.getMessage());
        }
    }

    public int rating() { return history.isEmpty() ? START : history.get(history.size() - 1).after(); }
    public int games() { return history.size(); }
    public boolean provisional() { return history.size() < PROVISIONAL_GAMES; }
    public List<Entry> history() { return Collections.unmodifiableList(history); }

    public long wins() { return history.stream().filter(e -> e.score() == 1).count(); }
    public long draws() { return history.stream().filter(e -> e.score() == 0.5).count(); }
    public long losses() { return history.stream().filter(e -> e.score() == 0).count(); }

    public static double expected(int player, int opponent) {
        return 1.0 / (1.0 + Math.pow(10, (opponent - player) / 400.0));
    }

    public int kFactor() { return provisional() ? 40 : 20; }

    /** Trägt eine Partie ein und liefert den neuen Eintrag. */
    public Entry record(int opponentElo, double score, String color, String note) {
        int before = rating();
        double e = expected(before, opponentElo);
        int after = (int) Math.round(before + kFactor() * (score - e));
        after = Math.max(100, after);
        Entry entry = new Entry(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                opponentElo, score, color, before, after, note == null ? "" : note);
        history.add(entry);
        save();
        return entry;
    }

    /** Setzt die Wertung zurück (Datei wird geleert). */
    public void reset() {
        history.clear();
        save();
    }

    public String summary() {
        return String.format(Locale.ROOT, "%d%s · %d Partien (+%d =%d -%d)", rating(), provisional() ? " (vorläufig)" : "",
                games(), wins(), draws(), losses());
    }
}
