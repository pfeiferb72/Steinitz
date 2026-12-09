package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.io.Eco;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Eröffnungstraining (Abfrage) einer ECO-Linie: Der Benutzer spielt eine Farbe, Steinitz die Gegenzüge der Linie.
 * Ein Zug des Benutzers ist richtig, wenn er dem Zug der Linie entspricht; andere Züge werden nicht ausgeführt,
 * sondern als Fehler gezählt. Die Klasse ist unabhängig von der Oberfläche und damit testbar.
 */
public final class OpeningDrill {
    public enum Verdict { CORRECT, WRONG, NOT_USERS_TURN, FINISHED }

    private final Eco.Line line;
    private final int userColor;
    private int mistakes;
    private int hintsUsed;

    public OpeningDrill(Eco.Line line, int userColor) {
        this.line = line;
        this.userColor = userColor;
    }

    public Eco.Line line() { return line; }
    public int userColor() { return userColor; }
    public int mistakes() { return mistakes; }
    public int hintsUsed() { return hintsUsed; }
    public int length() { return line.moves().length; }

    /** Partie (ab Grundstellung) ist nach {@code ply} Halbzügen am Ende der Linie. */
    public boolean finished(int ply) { return ply >= line.moves().length; }

    /** Ist im Halbzug {@code ply} der Benutzer am Zug? (Halbzug 0 = Weiß) */
    public boolean usersTurn(int ply) { return (ply & 1) == userColor; }

    /** Zug der Linie im Halbzug {@code ply} oder {@link Move#NONE}. */
    public int expected(int ply) { return ply < line.moves().length ? line.moves()[ply] : Move.NONE; }

    /** Prüft einen Benutzerzug im Halbzug {@code ply}. */
    public Verdict check(int ply, int move) {
        if (finished(ply)) return Verdict.FINISHED;
        if (!usersTurn(ply)) return Verdict.NOT_USERS_TURN;
        if (move == expected(ply)) return Verdict.CORRECT;
        mistakes++;
        return Verdict.WRONG;
    }

    public void hintUsed() { hintsUsed++; }

    /** Anzahl Züge, die der Benutzer in dieser Linie selbst finden muss. */
    public int userMoves() {
        int n = 0;
        for (int i = 0; i < line.moves().length; i++) if (usersTurn(i)) n++;
        return n;
    }

    /** Ergebnistext nach Abschluss. */
    public String summary(String lang) {
        boolean de = "de".equals(lang);
        return String.format(Locale.ROOT, de ? "%s – %d Züge gefunden, %d Fehler, %d Hinweise"
                        : "%s – %d moves found, %d mistakes, %d hints",
                line.label(lang), userMoves(), mistakes, hintsUsed);
    }

    /** Prüft, ob die Linie in sich legal ist (Sicherheitsnetz für die eingebettete Liste). */
    public static boolean valid(Eco.Line l) {
        Board b = new Board();
        for (int m : l.moves()) {
            if (!b.isLegal(m)) return false;
            b.makeMove(m);
        }
        return true;
    }

    /** Zufällige Linie mit mindestens {@code minPlies} Halbzügen, optional gefiltert (Text in ECO oder Name). */
    public static Eco.Line random(Random rnd, int minPlies, String filter) {
        List<Eco.Line> all = Eco.lines().stream()
                .filter(l -> l.moves().length >= minPlies)
                .filter(l -> filter == null || filter.isBlank() || l.eco().toLowerCase(Locale.ROOT).startsWith(filter.toLowerCase(Locale.ROOT))
                        || l.label("de").toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT))
                        || l.name().toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT)))
                .toList();
        if (all.isEmpty()) return null;
        return all.get(rnd.nextInt(all.size()));
    }
}
