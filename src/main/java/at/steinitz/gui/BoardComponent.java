package at.steinitz.gui;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.Piece;

import javax.swing.JComponent;
import java.awt.Point;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Gemeinsame Basis der 2D- und 3D-Brettansicht: Auswahl, legale Zielfelder, Klick-, Drag-&-Drop- und
 * Tastatureingabe. Unterklassen liefern Zeichnung und Feld-Trefferprüfung.
 */
abstract class BoardComponent extends JComponent {
    interface MoveListener { void onMove(int from, int to); }

    /** Navigation durch die Partie per Pfeiltasten (wenn der Feld-Cursor nicht aktiv ist). */
    interface NavigationListener {
        void back();
        void forward();
        void first();
        void last();
    }

    private NavigationListener navListener;

    void setNavigationListener(NavigationListener l) { navListener = l; }

    protected Board board = new Board();
    protected int lastMove = Move.NONE;
    protected boolean flipped;
    protected boolean interactive = true;
    protected int selected = -1;
    protected int cursorSq = 12; // e2
    protected boolean showCursor;
    protected final List<Integer> targets = new ArrayList<>();
    protected int dragFrom = -1;
    protected Point dragPoint;
    protected int hintMove = Move.NONE;
    private MoveListener listener;

    BoardComponent() {
        setFocusable(true);
        MouseAdapter ma = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                showCursor = false;
                int sq = squareAt(e.getPoint());
                if (sq < 0 || !interactive) return;
                if (selected >= 0 && targets.contains(sq)) {
                    fire(selected, sq);
                    return;
                }
                if (ownPiece(sq)) {
                    select(sq);
                    dragFrom = sq;
                    dragPoint = e.getPoint();
                } else {
                    clearSelection();
                }
                repaint();
            }

            @Override public void mouseDragged(MouseEvent e) {
                if (dragFrom >= 0 && supportsDrag()) {
                    dragPoint = e.getPoint();
                    repaint();
                } else {
                    onDragOther(e);
                }
            }

            @Override public void mouseReleased(MouseEvent e) {
                if (dragFrom >= 0) {
                    int sq = squareAt(e.getPoint());
                    int from = dragFrom;
                    dragFrom = -1;
                    dragPoint = null;
                    if (sq >= 0 && sq != from && targets.contains(sq)) fire(from, sq);
                    repaint();
                }
                onReleaseOther(e);
            }

            @Override public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) { onWheel(e); }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        addMouseWheelListener(ma);
        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                int code = e.getKeyCode();
                // Ohne aktiven Feld-Cursor: Pfeiltasten blättern durch die Partie (←/→ Zug, ↑ Anfang, ↓ Ende)
                if (!showCursor && navListener != null) {
                    switch (code) {
                        case KeyEvent.VK_LEFT -> { navListener.back(); e.consume(); return; }
                        case KeyEvent.VK_RIGHT -> { navListener.forward(); e.consume(); return; }
                        case KeyEvent.VK_UP -> { navListener.first(); e.consume(); return; }
                        case KeyEvent.VK_DOWN -> { navListener.last(); e.consume(); return; }
                        default -> { }
                    }
                }
                int df = 0, dr = 0;
                switch (code) {
                    case KeyEvent.VK_LEFT -> df = -1;
                    case KeyEvent.VK_RIGHT -> df = 1;
                    case KeyEvent.VK_UP -> dr = 1;
                    case KeyEvent.VK_DOWN -> dr = -1;
                    case KeyEvent.VK_ENTER, KeyEvent.VK_SPACE -> {
                        if (!showCursor) { showCursor = true; repaint(); return; } // Feld-Cursor einschalten
                        activateCursor();
                        return;
                    }
                    case KeyEvent.VK_ESCAPE -> { clearSelection(); showCursor = false; repaint(); return; }
                    default -> { return; }
                }
                if (flipped) { df = -df; dr = -dr; }
                int f = Math.max(0, Math.min(7, (cursorSq & 7) + df));
                int r = Math.max(0, Math.min(7, (cursorSq >> 3) + dr));
                cursorSq = r * 8 + f;
                showCursor = true;
                repaint();
                e.consume();
            }
        });
    }

    private void activateCursor() {
        showCursor = true;
        if (!interactive) return;
        if (selected >= 0 && targets.contains(cursorSq)) fire(selected, cursorSq);
        else if (ownPiece(cursorSq)) select(cursorSq);
        else clearSelection();
        repaint();
    }

    protected boolean supportsDrag() { return true; }
    protected void onDragOther(MouseEvent e) { }
    protected void onReleaseOther(MouseEvent e) { }
    protected void onWheel(java.awt.event.MouseWheelEvent e) { }

    private boolean ownPiece(int sq) {
        int pc = board.pieceAt(sq);
        return pc != Piece.NONE && Piece.color(pc) == board.side;
    }

    private void select(int sq) {
        selected = sq;
        targets.clear();
        for (int m : board.legalMoves()) if (Move.from(m) == sq) targets.add(Move.to(m));
    }

    void clearSelection() {
        selected = -1;
        targets.clear();
    }

    private void fire(int from, int to) {
        clearSelection();
        if (listener != null) listener.onMove(from, to);
        repaint();
    }

    void setMoveListener(MoveListener l) { listener = l; }

    void setPosition(Board b, int last) {
        board = b;
        lastMove = last;
        clearSelection();
        repaint();
    }

    void setHint(int move) { hintMove = move; repaint(); }
    void setFlipped(boolean f) { flipped = f; repaint(); }
    boolean isFlipped() { return flipped; }
    void setInteractive(boolean v) { interactive = v; if (!v) clearSelection(); repaint(); }

    /** Feldindex unter dem Punkt oder -1. */
    protected abstract int squareAt(Point p);
}
