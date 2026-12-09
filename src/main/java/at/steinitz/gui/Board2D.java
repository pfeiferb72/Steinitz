package at.steinitz.gui;

import at.steinitz.core.Move;
import at.steinitz.core.Piece;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;

/** Klassische 2D-Brettansicht mit Koordinaten, Markierungen und Pfeil für den Engine-Vorschlag. */
final class Board2D extends BoardComponent {

    Board2D() {
        setPreferredSize(new Dimension(640, 640));
        setMinimumSize(new Dimension(320, 320));
    }

    private double sqSize() { return (Math.min(getWidth(), getHeight()) - 2 * margin()) / 8.0; }
    private double margin() { return Math.max(18, Math.min(getWidth(), getHeight()) * 0.035); }
    private double ox() { return (getWidth() - 8 * sqSize()) / 2; }
    private double oy() { return (getHeight() - 8 * sqSize()) / 2; }

    private double sx(int sq) { int f = sq & 7; return ox() + (flipped ? 7 - f : f) * sqSize(); }
    private double sy(int sq) { int r = sq >> 3; return oy() + (flipped ? r : 7 - r) * sqSize(); }

    @Override
    protected int squareAt(Point p) {
        double s = sqSize();
        int fx = (int) Math.floor((p.x - ox()) / s), ry = (int) Math.floor((p.y - oy()) / s);
        if (fx < 0 || fx > 7 || ry < 0 || ry > 7) return -1;
        int f = flipped ? 7 - fx : fx, r = flipped ? ry : 7 - ry;
        return r * 8 + f;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Theme.bg());
        g.fillRect(0, 0, getWidth(), getHeight());
        double s = sqSize();
        // Rahmen
        g.setColor(Theme.dark ? new Color(0x2B, 0x22, 0x1C) : new Color(0x5A, 0x40, 0x2C));
        g.fill(new java.awt.geom.RoundRectangle2D.Double(ox() - 10, oy() - 10, 8 * s + 20, 8 * s + 20, 10, 10));
        int checkSq = board.inCheck() ? board.kingSquare(board.side) : -1;
        for (int sq = 0; sq < 64; sq++) {
            double x = sx(sq), y = sy(sq);
            boolean light = ((sq & 7) + (sq >> 3)) % 2 == 1;
            g.setColor(light ? Theme.lightSquare() : Theme.darkSquare());
            g.fill(new java.awt.geom.Rectangle2D.Double(x, y, s + 0.5, s + 0.5));
            if (lastMove != Move.NONE && (Move.from(lastMove) == sq || Move.to(lastMove) == sq)) {
                g.setColor(Theme.lastMove());
                g.fill(new java.awt.geom.Rectangle2D.Double(x, y, s + 0.5, s + 0.5));
            }
            if (sq == selected) {
                g.setColor(Theme.selected());
                g.fill(new java.awt.geom.Rectangle2D.Double(x, y, s + 0.5, s + 0.5));
            }
            if (sq == checkSq) {
                java.awt.RadialGradientPaint rg = new java.awt.RadialGradientPaint(
                        new java.awt.geom.Point2D.Double(x + s / 2, y + s / 2), (float) (s * 0.6),
                        new float[]{0f, 1f}, new Color[]{Theme.check(), new Color(224, 48, 48, 0)});
                g.setPaint(rg);
                g.fill(new java.awt.geom.Rectangle2D.Double(x, y, s, s));
            }
        }
        // Koordinaten
        g.setFont(Theme.font(Font.BOLD, (float) Math.max(10, s * 0.16) / Theme.fontScale));
        g.setColor(Theme.dark ? new Color(0xC9, 0xB8, 0x9C) : new Color(0xF0, 0xE6, 0xD6));
        for (int i = 0; i < 8; i++) {
            String file = String.valueOf((char) ('a' + (flipped ? 7 - i : i)));
            String rank = String.valueOf((char) ('8' - (flipped ? 7 - i : i)));
            g.drawString(file, (float) (ox() + i * s + s / 2 - 4), (float) (oy() + 8 * s + 9));
            g.drawString(rank, (float) (ox() - 9), (float) (oy() + i * s + s / 2 + 4));
        }
        // Figuren
        for (int sq = 0; sq < 64; sq++) {
            int pc = board.pieceAt(sq);
            if (pc == Piece.NONE || sq == dragFrom && dragPoint != null) continue;
            PieceRenderer.draw(g, pc, sx(sq), sy(sq), s);
        }
        // Zielfelder
        for (int t : targets) {
            double x = sx(t), y = sy(t);
            g.setColor(new Color(20, 20, 20, 70));
            if (board.pieceAt(t) != Piece.NONE) {
                g.setStroke(new BasicStroke((float) (s * 0.08)));
                g.draw(new java.awt.geom.Ellipse2D.Double(x + s * 0.06, y + s * 0.06, s * 0.88, s * 0.88));
            } else {
                g.fill(new java.awt.geom.Ellipse2D.Double(x + s * 0.36, y + s * 0.36, s * 0.28, s * 0.28));
            }
        }
        // Engine-Vorschlag als Pfeil
        if (hintMove != Move.NONE) drawArrow(g, Move.from(hintMove), Move.to(hintMove), s);
        // Tastatur-Cursor
        if (showCursor && hasFocus()) {
            g.setColor(Theme.cursor());
            g.setStroke(new BasicStroke((float) Math.max(2, s * 0.05)));
            g.draw(new java.awt.geom.Rectangle2D.Double(sx(cursorSq) + 2, sy(cursorSq) + 2, s - 4, s - 4));
        }
        // gezogene Figur
        if (dragFrom >= 0 && dragPoint != null && board.pieceAt(dragFrom) != Piece.NONE)
            PieceRenderer.draw(g, board.pieceAt(dragFrom), dragPoint.x - s / 2, dragPoint.y - s / 2, s);
        g.dispose();
    }

    private void drawArrow(Graphics2D g, int from, int to, double s) {
        double x1 = sx(from) + s / 2, y1 = sy(from) + s / 2, x2 = sx(to) + s / 2, y2 = sy(to) + s / 2;
        double ang = Math.atan2(y2 - y1, x2 - x1);
        double head = s * 0.32;
        double ex = x2 - Math.cos(ang) * head * 0.8, ey = y2 - Math.sin(ang) * head * 0.8;
        Color c = new Color(0x2E, 0x8B, 0x57, 170);
        g.setColor(c);
        g.setStroke(new BasicStroke((float) (s * 0.12), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x1, y1, ex, ey));
        Path2D p = new Path2D.Double();
        p.moveTo(x2, y2);
        p.lineTo(x2 - Math.cos(ang - 0.45) * head, y2 - Math.sin(ang - 0.45) * head);
        p.lineTo(x2 - Math.cos(ang + 0.45) * head, y2 - Math.sin(ang + 0.45) * head);
        p.closePath();
        g.fill(p);
    }
}
