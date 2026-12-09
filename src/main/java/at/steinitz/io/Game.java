package at.steinitz.io;

import at.steinitz.core.Board;
import at.steinitz.core.GameStatus;
import at.steinitz.core.Move;
import at.steinitz.core.San;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Partie: Tags, Startstellung, Zugfolge, Kommentare, Ergebnis. Mit Undo/Redo-Cursor für die GUI. */
public final class Game {
    public final Map<String, String> tags = new LinkedHashMap<>();
    private String startFen = Board.START_FEN;
    private final List<Integer> moves = new ArrayList<>();
    private final List<String> comments = new ArrayList<>();
    private int cursor; // Anzahl aktuell ausgeführter Züge
    private String result = "*";

    public Game() {
        tags.put("Event", "?");
        tags.put("Site", "?");
        tags.put("Date", java.time.LocalDate.now().toString().replace('-', '.'));
        tags.put("Round", "-");
        tags.put("White", "?");
        tags.put("Black", "?");
        tags.put("Result", "*");
    }

    public static Game fromFen(String fen) {
        Game g = new Game();
        g.setStartFen(fen);
        return g;
    }

    public void setStartFen(String fen) {
        new Board(fen); // validieren
        startFen = fen;
        moves.clear();
        comments.clear();
        cursor = 0;
        if (!fen.equals(Board.START_FEN)) {
            tags.put("SetUp", "1");
            tags.put("FEN", fen);
        } else {
            tags.remove("SetUp");
            tags.remove("FEN");
        }
    }

    public String startFen() { return startFen; }
    public List<Integer> moves() { return moves; }
    public int cursor() { return cursor; }
    public int length() { return moves.size(); }

    /** Brett an der aktuellen Cursor-Position (mit vollständiger Historie für Wiederholungserkennung). */
    public Board board() { return boardAt(cursor); }

    public Board boardAt(int ply) {
        Board b = new Board(startFen);
        for (int i = 0; i < ply && i < moves.size(); i++) b.makeMove(moves.get(i));
        return b;
    }

    /** Führt einen Zug an der Cursor-Position aus; nachfolgende Züge werden verworfen (neue Variante). */
    public void play(int move) {
        Board b = board();
        if (!b.isLegal(move)) throw new IllegalArgumentException("Illegaler Zug: " + Move.uci(move));
        while (moves.size() > cursor) {
            moves.remove(moves.size() - 1);
            comments.remove(comments.size() - 1);
        }
        moves.add(move);
        comments.add(null);
        cursor++;
        updateResult();
    }

    public void setComment(int plyIndex, String c) { comments.set(plyIndex, c); }
    public String comment(int plyIndex) { return comments.get(plyIndex); }

    public boolean undo() {
        if (cursor == 0) return false;
        cursor--;
        return true;
    }

    public boolean redo() {
        if (cursor >= moves.size()) return false;
        cursor++;
        return true;
    }

    public void goTo(int ply) { cursor = Math.max(0, Math.min(ply, moves.size())); }

    public GameStatus status() { return GameStatus.of(board()); }

    private void updateResult() {
        GameStatus st = GameStatus.of(boardAt(moves.size()));
        setResult(st.result);
    }

    public void setResult(String r) {
        result = r;
        tags.put("Result", r);
    }

    public String result() { return result; }

    /** SAN-Liste aller Züge. */
    public List<String> sanMoves() {
        List<String> res = new ArrayList<>();
        Board b = new Board(startFen);
        for (int m : moves) {
            res.add(San.toSan(b, m));
            b.makeMove(m);
        }
        return res;
    }
}
