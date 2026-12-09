package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.core.GameStatus;
import at.steinitz.core.Piece;
import at.steinitz.egtb.Tablebase;
import at.steinitz.search.Search;
import at.steinitz.search.SearchLimits;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Endspieltraining: erzeugt zufällige Übungsstellungen zu typischen Endspielen. Der Benutzer spielt Weiß und ist am Zug.
 * Ziel ist je nach Aufgabe Gewinnen (Mattsetzen) oder Remis halten.
 * <p>Mit geladener Syzygy-Datenbank wird jede Stellung tabellengenau geprüft (Gewinn bzw. Remis bei bestem Spiel,
 * nicht trivial kurz). Ohne Datenbank sind nur die Grundmatts verfügbar; sie werden mit einer kurzen Suche geprüft.
 */
public final class EndgameTrainer {

    public enum Goal { WIN, DRAW }

    /**
     * Aufgabe. {@code white}/{@code black}: Figuren ohne König (z. B. "Q", "RP"); {@code needsTb}: nur mit Tabellen.
     */
    public record Exercise(String id, String titleDe, String titleEn, String white, String black, Goal goal,
                           boolean needsTb, String tipDe, String tipEn) {
        public String title(String lang) { return "de".equals(lang) ? titleDe : titleEn; }
        public String tip(String lang) { return "de".equals(lang) ? tipDe : tipEn; }
        public int pieces() { return 2 + white.length() + black.length(); }
    }

    public static final List<Exercise> EXERCISES = List.of(
            new Exercise("KQvK", "Dame gegen König – mattsetzen", "Queen vs king – checkmate", "Q", "", Goal.WIN, false,
                    "König mit der Dame an den Rand drängen (Springerabstand), dann den eigenen König heranführen. Vorsicht Patt!",
                    "Drive the king to the edge with the queen (knight's-move distance), then bring your king. Beware of stalemate!"),
            new Exercise("KRvK", "Turm gegen König – mattsetzen", "Rook vs king – checkmate", "R", "", Goal.WIN, false,
                    "Mit dem Turm eine Linie sperren und den gegnerischen König Reihe für Reihe zurückdrängen; Opposition der Könige nutzen.",
                    "Cut the king off with the rook and push it back rank by rank; use the opposition of the kings."),
            new Exercise("KBBvK", "Zwei Läufer – mattsetzen", "Two bishops – checkmate", "BB", "", Goal.WIN, false,
                    "Läufer nebeneinander als Sperre, König in eine Ecke treiben.",
                    "Use the bishops side by side as a barrier and drive the king into a corner."),
            new Exercise("KBNvK", "Läufer und Springer – mattsetzen", "Bishop and knight – checkmate", "BN", "", Goal.WIN, false,
                    "Matt nur in der Ecke mit der Farbe des Läufers – W-Manöver des Springers. Schwer: max. 33 Züge bei bestem Spiel.",
                    "Mate only in a corner of the bishop's colour – knight's W manoeuvre. Hard: up to 33 moves with best play."),
            new Exercise("KPvK-W", "Bauer gegen König – gewinnen", "Pawn vs king – win", "P", "", Goal.WIN, true,
                    "Opposition und Schlüsselfelder: König vor den Bauern.",
                    "Opposition and key squares: king in front of the pawn."),
            new Exercise("KvKP-D", "König gegen Bauer – Remis halten", "King vs pawn – hold the draw", "", "P", Goal.DRAW, true,
                    "Vor den Bauern stellen und die Opposition halten.",
                    "Stand in front of the pawn and keep the opposition."),
            new Exercise("KQvKR", "Dame gegen Turm – gewinnen", "Queen vs rook – win", "Q", "R", Goal.WIN, true,
                    "Philidor-Stellung anstreben; Turm durch Doppelangriffe gewinnen.",
                    "Aim for the Philidor position; win the rook with forks."),
            new Exercise("KQvKP", "Dame gegen Bauer – gewinnen", "Queen vs pawn – win", "Q", "P", Goal.WIN, true,
                    "Mit Schachgeboten den König vor den Bauern zwingen, dann den eigenen König heranführen.",
                    "Use checks to force the king in front of the pawn, then bring your king closer."),
            new Exercise("KRPvKR-W", "Turmendspiel mit Mehrbauer – gewinnen (Lucena)", "Rook and pawn vs rook – win (Lucena)", "RP", "R",
                    Goal.WIN, true, "Lucena: Brückenbau – Turm auf die 4. Reihe, König tritt aus.",
                    "Lucena: build a bridge – rook to the 4th rank, king steps out."),
            new Exercise("KRvKRP-D", "Turmendspiel mit Minusbauer – Remis halten (Philidor)", "Rook vs rook and pawn – hold the draw (Philidor)",
                    "R", "RP", Goal.DRAW, true, "Philidor: Turm auf der 3. Reihe vor dem König, nach Bauernvorstoß von hinten Schach geben.",
                    "Philidor: rook on the 3rd rank; once the pawn advances, check from behind.")
    );

    private EndgameTrainer() {}

    public static boolean available(Exercise e, Tablebase tb) {
        return !e.needsTb() || (tb != null && tb.maxPieces() >= e.pieces());
    }

    /**
     * Erzeugt eine Übungsstellung (Weiß am Zug). Liefert {@code null}, wenn nach vielen Versuchen keine passende
     * Stellung gefunden wurde.
     */
    public static String generate(Exercise e, Random rnd, Tablebase tb) {
        boolean useTb = tb != null && tb.maxPieces() >= e.pieces();
        if (e.needsTb() && !useTb) return null;
        Search search = useTb ? null : new Search(new at.steinitz.eval.Evaluator(), 8);
        if (search != null) search.setOwnBook(false);
        for (int attempt = 0; attempt < 20_000; attempt++) {
            Board b = randomPosition(e, rnd);
            if (b == null) continue;
            if (GameStatus.of(b).isOver()) continue;
            if (useTb) {
                int wdl = tb.probeWdl(b);
                if (wdl == Tablebase.FAIL) continue;
                if (e.goal() == Goal.WIN) {
                    if (wdl != 2) continue;
                    int dtz = tb.probeDtz(b);
                    if (dtz == Tablebase.FAIL || dtz < minDistance(e)) continue; // nicht trivial kurz
                } else {
                    if (wdl != 0) continue;
                    // Remis muss Genauigkeit erfordern: mindestens ein Zug verliert
                    if (!hasLosingMove(b, tb)) continue;
                }
            } else {
                // Grundmatts: kein sofortiger Figurenverlust; kurze Suche bestätigt den Gewinn
                if (!safePieces(b)) continue;
                Search.SearchResult r = search.search(b, SearchLimits.depth(5));
                if (r.score() < 500) continue;
            }
            return b.fen();
        }
        return null;
    }

    private static int minDistance(Exercise e) {
        return switch (e.id()) {
            case "KQvK", "KRvK" -> 8;
            case "KBBvK", "KBNvK" -> 14;
            default -> 6;
        };
    }

    private static boolean hasLosingMove(Board b, Tablebase tb) {
        for (int m : b.legalMoves()) {
            b.makeMove(m);
            int w = tb.probeWdl(b);
            b.unmakeMove();
            if (w == 2) return true; // nach dem Zug gewinnt der Gegner
        }
        return false;
    }

    /** Ohne Tabellen: Gegner kann keine ungedeckte weiße Figur schlagen. */
    private static boolean safePieces(Board b) {
        // Weiß ist am Zug – gefährlich ist nur, wenn Weiß bereits im Schach steht oder der schwarze König
        // eine Figur angreift, die nach jedem weißen Zug hängt. Einfacher Filter: schwarzer König greift
        // keine weiße Figur an.
        int bk = b.kingSquare(Piece.BLACK);
        long whiteNonKing = b.occ[Piece.WHITE] & ~b.pieces[Piece.make(Piece.WHITE, Piece.KING)];
        return (at.steinitz.core.Bits.KING_ATT[bk] & whiteNonKing) == 0;
    }

    private static Board randomPosition(Exercise e, Random rnd) {
        StringBuilder all = new StringBuilder("K").append(e.white().toUpperCase()).append("k").append(e.black().toLowerCase());
        char[] board = new char[64];
        java.util.Arrays.fill(board, '.');
        List<Integer> used = new ArrayList<>();
        int wk = -1, bk = -1;
        for (char c : all.toString().toCharArray()) {
            int sq;
            int tries = 0;
            do {
                sq = rnd.nextInt(64);
                if (++tries > 200) return null;
            } while (used.contains(sq) || (Character.toLowerCase(c) == 'p' && (sq < 8 || sq >= 56 || !pawnRankOk(e, c, sq)))
                    || (c == 'k' && wk >= 0 && kingsAdjacent(wk, sq)));
            used.add(sq);
            board[sq] = c;
            if (c == 'K') wk = sq;
            if (c == 'k') bk = sq;
        }
        // Zwei Läufer: unterschiedliche Feldfarben
        if (e.white().equals("BB")) {
            int c1 = -1, c2 = -1;
            for (int sq = 0; sq < 64; sq++) if (board[sq] == 'B') { if (c1 < 0) c1 = sq; else c2 = sq; }
            if (((c1 / 8 + c1 % 8) & 1) == ((c2 / 8 + c2 % 8) & 1)) return null;
        }
        StringBuilder fen = new StringBuilder();
        for (int r = 7; r >= 0; r--) {
            int empty = 0;
            for (int f = 0; f < 8; f++) {
                char c = board[r * 8 + f];
                if (c == '.') { empty++; continue; }
                if (empty > 0) { fen.append(empty); empty = 0; }
                fen.append(c);
            }
            if (empty > 0) fen.append(empty);
            if (r > 0) fen.append('/');
        }
        fen.append(" w - - 0 1");
        Board b;
        try { b = new Board(fen.toString()); } catch (IllegalArgumentException ex) { return null; }
        // Schwarz darf nicht im Schach stehen, während Weiß am Zug ist
        if (b.isAttacked(bk, Piece.WHITE, b.all)) return null;
        return b;
    }

    /** Typische Lehrstellungen: Dame gegen Bauer auf der 7., Lucena mit Bauer auf der 7., Philidor mit Bauer vor der 6. Reihe. */
    private static boolean pawnRankOk(Exercise e, char c, int sq) {
        int rank = sq / 8; // 0 = 1. Reihe
        return switch (e.id()) {
            case "KQvKP" -> c == 'p' && rank == 1;
            case "KRPvKR-W" -> c == 'P' && rank == 6;
            case "KRvKRP-D" -> c == 'p' && rank >= 3 && rank <= 4;
            default -> true;
        };
    }

    private static boolean kingsAdjacent(int a, int b) {
        return Math.abs(a % 8 - b % 8) <= 1 && Math.abs(a / 8 - b / 8) <= 1;
    }

    /**
     * Bewertung des Benutzerzugs anhand der Tabellen: WDL aus Sicht von Weiß nach dem Zug (Schwarz am Zug),
     * oder {@link Tablebase#FAIL}.
     */
    public static int whiteWdlAfterMove(Board afterMove, Tablebase tb) {
        if (tb == null || afterMove.castling != 0 || afterMove.pieceCount() > tb.maxPieces()) return Tablebase.FAIL;
        int w = tb.probeWdl(afterMove);
        return w == Tablebase.FAIL ? w : -w;
    }
}
