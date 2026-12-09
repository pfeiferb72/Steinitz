package at.steinitz.gui;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntConsumer;

/** Bewertungsgraph der Partie (Weiß-Sicht, auf ±6 Bauern begrenzt). Klick springt zum Halbzug. */
final class EvalGraph extends JComponent {
    private final Map<Integer, Integer> evals = new TreeMap<>();
    private int length;
    private int cursor;
    private IntConsumer onSelect;

    EvalGraph() {
        setPreferredSize(new Dimension(300, 110));
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (onSelect == null || length == 0) return;
                int ply = (int) Math.round((e.getX() - 6.0) / Math.max(1, getWidth() - 12) * length);
                onSelect.accept(Math.max(0, Math.min(length, ply)));
            }
        });
    }

    void setOnSelect(IntConsumer c) { onSelect = c; }

    void setData(Map<Integer, Integer> e, int length, int cursor) {
        evals.clear();
        evals.putAll(e);
        this.length = length;
        this.cursor = cursor;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        g.setColor(Theme.panel());
        g.fillRect(0, 0, w, h);
        double mid = h / 2.0;
        double xs = (w - 12.0) / Math.max(1, length);
        Path2D area = new Path2D.Double();
        area.moveTo(6, mid);
        Path2D line = new Path2D.Double();
        boolean first = true;
        for (Map.Entry<Integer, Integer> e : evals.entrySet()) {
            double v = Math.max(-600, Math.min(600, e.getValue())) / 600.0;
            double x = 6 + e.getKey() * xs, y = mid - v * (mid - 6);
            area.lineTo(x, y);
            if (first) { line.moveTo(x, y); first = false; } else line.lineTo(x, y);
        }
        if (!evals.isEmpty()) {
            area.lineTo(6 + ((TreeMap<Integer, Integer>) evals).lastKey() * xs, mid);
            area.closePath();
            g.setColor(new Color(0xF2, 0xEC, 0xE0, Theme.dark ? 70 : 140));
            g.fill(area);
            g.setColor(Theme.accent());
            g.setStroke(new BasicStroke(1.8f));
            g.draw(line);
        }
        g.setColor(Theme.border());
        g.drawLine(6, (int) mid, w - 6, (int) mid);
        if (length > 0) {
            g.setColor(Theme.AUSTRIA_RED);
            int cx = (int) (6 + cursor * xs);
            g.drawLine(cx, 4, cx, h - 4);
        }
        g.setColor(Theme.muted());
        g.setFont(Theme.font(Font.PLAIN, 10));
        g.drawString("+6", 8, 14);
        g.drawString("−6", 8, h - 6);
        g.dispose();
    }
}
