package at.steinitz.gui;

import org.junit.jupiter.api.Test;

import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

/** SVG-Renderer und Burnett-Figurensatz (ohne Bildschirm testbar). */
class SvgShapeTest {

    @Test
    void allBurnettPiecesParseAndDraw() {
        for (String k : new String[]{"P", "N", "B", "R", "Q", "K", "p", "n", "b", "r", "q", "k"}) {
            SvgShape s = SvgShape.parse(BurnettPieces.SVG.get(k), 45);
            BufferedImage img = new BufferedImage(90, 90, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            s.draw(g, 0, 0, 90);
            g.dispose();
            int painted = 0;
            for (int y = 0; y < 90; y++) for (int x = 0; x < 90; x++) if ((img.getRGB(x, y) >>> 24) != 0) painted++;
            assertTrue(painted > 600, "Figur " + k + " zu klein gezeichnet: " + painted);
            assertEquals(0, img.getRGB(1, 1) >>> 24, "Ecke muss transparent bleiben (" + k + ")");
        }
    }

    @Test
    void pathCommandsAndArcs() {
        Path2D p = SvgShape.parsePath("M10 10h10v10H10z");
        assertEquals(new Rectangle2D.Double(10, 10, 10, 10), p.getBounds2D());
        // Halbkreis von (0,0) nach (20,0) mit Radius 10 → Höhe 10
        Rectangle2D arc = SvgShape.parsePath("M0 0a10 10 0 0 1 20 0").getBounds2D();
        assertEquals(20, arc.getWidth(), 0.01);
        assertEquals(10, arc.getHeight(), 0.2);
        // Kurzformen: ".5.5" und Vorzeichen als Trenner
        Rectangle2D c = SvgShape.parsePath("M0 0l.5.5-1-1").getBounds2D();
        assertEquals(1.0, c.getWidth(), 1e-9);
    }
}
