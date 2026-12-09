package at.steinitz.gui;

import at.steinitz.core.Piece;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;

/**
 * Zeichnet Figuren vektoriell (DPI-scharf). Zwei Figurensätze: "burnett" (Colin M. L. Burnett, SVG) und
 * "glyph" (Umrisse der Unicode-Schachsymbole aus der Systemschrift).
 */
final class PieceRenderer {
    private static final Font FONT = Theme.pieceFont();
    private static final String GLYPHS = "♟♞♝♜♛♚"; // gefüllte Symbole P N B R Q K
    private static final Shape[] SHAPES = new Shape[6];

    static {
        if (FONT != null) {
            FontRenderContext frc = new FontRenderContext(null, true, true);
            for (int t = 0; t < 6; t++) {
                GlyphVector gv = FONT.createGlyphVector(frc, String.valueOf(GLYPHS.charAt(t)));
                SHAPES[t] = gv.getOutline();
            }
        }
    }

    private static final SvgShape[] BURNETT = new SvgShape[12];

    static {
        String order = "PNBRQKpnbrqk";
        for (int i = 0; i < 12; i++) {
            try {
                BURNETT[i] = SvgShape.parse(BurnettPieces.SVG.get(String.valueOf(order.charAt(i))), 45);
            } catch (RuntimeException e) {
                BURNETT[i] = null; // Rückfall auf Glyphen
            }
        }
    }

    private PieceRenderer() {}

    static void draw(Graphics2D g, int piece, double x, double y, double size) {
        if ("burnett".equals(Theme.pieceSet) && BURNETT[piece] != null) {
            BURNETT[piece].draw(g, x, y, size);
            return;
        }
        drawGlyph(g, piece, x, y, size);
    }

    private static void drawGlyph(Graphics2D g, int piece, double x, double y, double size) {
        int type = Piece.type(piece);
        boolean white = Piece.color(piece) == Piece.WHITE;
        Color fill = white ? new Color(0xFA, 0xF7, 0xF0) : new Color(0x2A, 0x24, 0x20);
        Color line = white ? new Color(0x2A, 0x24, 0x20) : new Color(0x0E, 0x0B, 0x09);
        if (SHAPES[type] == null) {
            g.setColor(fill);
            g.fillOval((int) (x + size * 0.15), (int) (y + size * 0.15), (int) (size * 0.7), (int) (size * 0.7));
            g.setColor(line);
            g.drawOval((int) (x + size * 0.15), (int) (y + size * 0.15), (int) (size * 0.7), (int) (size * 0.7));
            g.setFont(Theme.font(Font.BOLD, (float) (size * 0.4 / Theme.fontScale)));
            String s = String.valueOf("PNBRQK".charAt(type));
            Rectangle2D r = g.getFontMetrics().getStringBounds(s, g);
            g.drawString(s, (float) (x + (size - r.getWidth()) / 2), (float) (y + size / 2 + r.getHeight() / 3));
            return;
        }
        Shape s = SHAPES[type];
        Rectangle2D b = s.getBounds2D();
        double scale = size * 0.82 / Math.max(b.getWidth(), b.getHeight());
        AffineTransform at = new AffineTransform();
        at.translate(x + size / 2, y + size / 2);
        at.scale(scale, scale);
        at.translate(-b.getCenterX(), -b.getCenterY());
        Shape ts = at.createTransformedShape(s);
        // Schatten
        Graphics2D g2 = (Graphics2D) g.create();
        g2.translate(size * 0.02, size * 0.03);
        g2.setColor(new Color(0, 0, 0, 60));
        g2.fill(ts);
        g2.dispose();
        g.setColor(fill);
        g.fill(ts);
        g.setColor(line);
        g.setStroke(new BasicStroke((float) Math.max(1.0, size / 40.0), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(ts);
        if (white) {
            // Innenlinien der gefüllten Glyphe sichtbar machen
            g.setColor(new Color(0x2A, 0x24, 0x20, 90));
            g.setStroke(new BasicStroke((float) Math.max(0.6, size / 80.0)));
            g.draw(ts);
        }
    }
}
