package at.steinitz.gui;

import at.steinitz.core.Move;
import at.steinitz.core.Piece;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

/**
 * 3D-Brettansicht (Pflichtenheft S-04) mit eigener Software-Projektion (Java2D, keine Zusatzbibliothek):
 * Figuren als Rotationskörper bzw. extrudiertes Profil (Springer), Lambert-Beleuchtung, Maler-Algorithmus.
 * Ziehen mit der Maus dreht die Kamera, Mausrad zoomt; Züge per Klick (Figur, dann Zielfeld) oder Tastatur.
 */
final class Board3D extends BoardComponent {
    private double yaw = 0, pitch = Math.toRadians(52), dist = 13;
    private Point rotStart;
    private double yawStart, pitchStart;
    private final Path2D[] squarePolys = new Path2D[64];

    private static final int SEG = 16;
    private static final double[][] PAWN = {{.30, 0}, {.30, .08}, {.22, .12}, {.14, .30}, {.12, .42}, {.18, .47}, {.10, .50}, {.16, .56}, {.17, .66}, {.12, .74}, {.05, .78}, {0, .79}};
    private static final double[][] ROOK = {{.33, 0}, {.33, .10}, {.25, .16}, {.21, .52}, {.28, .58}, {.28, .82}, {.20, .82}, {.20, .76}, {0, .76}};
    private static final double[][] BISHOP = {{.31, 0}, {.31, .09}, {.21, .15}, {.13, .55}, {.21, .62}, {.12, .68}, {.17, .80}, {.15, .92}, {.07, .99}, {.07, 1.02}, {0, 1.06}};
    private static final double[][] QUEEN = {{.33, 0}, {.33, .10}, {.23, .16}, {.14, .65}, {.24, .72}, {.15, .78}, {.26, 1.00}, {.14, 1.00}, {.09, 1.06}, {.05, 1.10}, {0, 1.12}};
    private static final double[][] KING = {{.34, 0}, {.34, .10}, {.24, .16}, {.15, .72}, {.25, .80}, {.17, .86}, {.22, 1.04}, {0, 1.05}};
    private static final double[][] KNIGHT_BASE = {{.31, 0}, {.31, .10}, {.23, .16}, {.21, .28}, {0, .28}};
    /** Springerkopf-Profil (z = vorne, y = Höhe), extrudiert in x. */
    private static final double[][] KNIGHT_HEAD = {{-.20, .26}, {.18, .26}, {.14, .50}, {.30, .62}, {.34, .74}, {.24, .80}, {.06, .80}, {.02, .92}, {-.06, .84}, {-.18, .74}, {-.22, .52}};

    Board3D() {
        setPreferredSize(new Dimension(640, 640));
    }

    @Override protected boolean supportsDrag() { return false; }

    @Override
    protected void onDragOther(MouseEvent e) {
        if (rotStart == null) {
            rotStart = e.getPoint();
            yawStart = yaw;
            pitchStart = pitch;
        }
        yaw = yawStart + (e.getX() - rotStart.x) * 0.01;
        pitch = Math.max(Math.toRadians(15), Math.min(Math.toRadians(89), pitchStart + (e.getY() - rotStart.y) * 0.01));
        repaint();
    }

    @Override protected void onReleaseOther(MouseEvent e) { rotStart = null; }

    @Override
    protected void onWheel(MouseWheelEvent e) {
        dist = Math.max(8, Math.min(24, dist + e.getWheelRotation() * 0.7));
        repaint();
    }

    // ------------------------------------------------------------------ Projektion

    private double[] project(double x, double y, double z) {
        double yw = yaw + (flipped ? Math.PI : 0);
        double cy = Math.cos(yw), sy = Math.sin(yw);
        double x1 = x * cy - z * sy, z1 = x * sy + z * cy;
        double cp = Math.cos(pitch), sp = Math.sin(pitch);
        double y2 = y * cp + z1 * sp, z2 = -y * sp + z1 * cp;
        double zc = z2 + dist;
        double f = Math.min(getWidth(), getHeight()) * 1.25;
        return new double[]{getWidth() / 2.0 + f * x1 / zc, getHeight() / 2.0 + 0.04 * getHeight() - f * y2 / zc, zc};
    }

    private record Poly(Path2D path, double depth, Color color) { }

    private static final double[] LIGHT = normalize(new double[]{-0.4, 0.85, -0.35});

    private static double[] normalize(double[] v) {
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return l == 0 ? v : new double[]{v[0] / l, v[1] / l, v[2] / l};
    }

    private void addFace(List<Poly> out, double[][] pts, Color base, boolean cull) {
        double[][] pr = new double[pts.length][];
        double depth = 0;
        for (int i = 0; i < pts.length; i++) {
            pr[i] = project(pts[i][0], pts[i][1], pts[i][2]);
            depth += pr[i][2];
        }
        // Rückseitenentfernung über Umlaufsinn im Bildraum
        double area = 0;
        for (int i = 0; i < pr.length; i++) {
            double[] a = pr[i], b = pr[(i + 1) % pr.length];
            area += a[0] * b[1] - b[0] * a[1];
        }
        if (cull && area > 0) return;
        // Normale in Weltkoordinaten
        double[] u = {pts[1][0] - pts[0][0], pts[1][1] - pts[0][1], pts[1][2] - pts[0][2]};
        double[] v = {pts[pts.length - 1][0] - pts[0][0], pts[pts.length - 1][1] - pts[0][1], pts[pts.length - 1][2] - pts[0][2]};
        double[] n = normalize(new double[]{u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]});
        double lam = Math.abs(n[0] * LIGHT[0] + n[1] * LIGHT[1] + n[2] * LIGHT[2]);
        double k = 0.45 + 0.6 * lam;
        Color c = new Color(clamp(base.getRed() * k), clamp(base.getGreen() * k), clamp(base.getBlue() * k), base.getAlpha());
        Path2D p = new Path2D.Double();
        p.moveTo(pr[0][0], pr[0][1]);
        for (int i = 1; i < pr.length; i++) p.lineTo(pr[i][0], pr[i][1]);
        p.closePath();
        out.add(new Poly(p, depth / pts.length, c));
    }

    private static int clamp(double v) { return (int) Math.max(0, Math.min(255, v)); }

    private void lathe(List<Poly> out, double[][] prof, double cx, double cz, double y0, Color col) {
        for (int i = 0; i < prof.length - 1; i++) {
            double r1 = prof[i][0], h1 = prof[i][1] + y0, r2 = prof[i + 1][0], h2 = prof[i + 1][1] + y0;
            for (int s = 0; s < SEG; s++) {
                double a1 = 2 * Math.PI * s / SEG, a2 = 2 * Math.PI * (s + 1) / SEG;
                double[][] q = {
                        {cx + r1 * Math.cos(a1), h1, cz + r1 * Math.sin(a1)},
                        {cx + r1 * Math.cos(a2), h1, cz + r1 * Math.sin(a2)},
                        {cx + r2 * Math.cos(a2), h2, cz + r2 * Math.sin(a2)},
                        {cx + r2 * Math.cos(a1), h2, cz + r2 * Math.sin(a1)}};
                if (r2 == 0) q = new double[][]{q[0], q[1], q[2]};
                else if (r1 == 0) q = new double[][]{q[0], q[2], q[3]};
                addFace(out, q, col, true);
            }
        }
    }

    private void box(List<Poly> out, double cx, double cy, double cz, double hx, double hy, double hz, Color col) {
        double[][] v = new double[8][];
        for (int i = 0; i < 8; i++)
            v[i] = new double[]{cx + ((i & 1) == 0 ? -hx : hx), cy + ((i & 2) == 0 ? -hy : hy), cz + ((i & 4) == 0 ? -hz : hz)};
        int[][] f = {{0, 2, 3, 1}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 6, 7, 3}, {0, 4, 6, 2}, {1, 3, 7, 5}};
        for (int[] face : f) addFace(out, new double[][]{v[face[0]], v[face[1]], v[face[2]], v[face[3]]}, col, true);
    }

    private void knightHead(List<Poly> out, double cx, double cz, double dir, Color col) {
        double t = 0.11;
        int n = KNIGHT_HEAD.length;
        double[][] left = new double[n][], right = new double[n][];
        for (int i = 0; i < n; i++) {
            double z = KNIGHT_HEAD[i][0] * dir, y = KNIGHT_HEAD[i][1];
            left[i] = new double[]{cx - t, y, cz + z};
            right[i] = new double[]{cx + t, y, cz + z};
        }
        double[][] rev = new double[n][];
        for (int i = 0; i < n; i++) rev[i] = left[n - 1 - i];
        addFace(out, dir > 0 ? right : rev, col, false);
        addFace(out, dir > 0 ? rev : right, col, false);
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            addFace(out, new double[][]{left[i], left[j], right[j], right[i]}, col, false);
        }
    }

    private double cxOf(int sq) { return (sq & 7) - 3.5; }
    private double czOf(int sq) { return (sq >> 3) - 3.5; }

    @Override
    protected int squareAt(Point p) {
        for (int sq = 0; sq < 64; sq++) if (squarePolys[sq] != null && squarePolys[sq].contains(p)) return sq;
        return -1;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        java.awt.GradientPaint gp = new java.awt.GradientPaint(0, 0, Theme.dark ? new Color(0x2A, 0x23, 0x1E) : new Color(0xF7, 0xF2, 0xE8),
                0, getHeight(), Theme.bg());
        g.setPaint(gp);
        g.fillRect(0, 0, getWidth(), getHeight());

        // Brettsockel
        List<Poly> base = new ArrayList<>();
        Color frame = Theme.dark ? new Color(0x4A, 0x33, 0x24) : new Color(0x6E, 0x4B, 0x32);
        box(base, 0, -0.15, 0, 4.45, 0.15, 4.45, frame);
        base.sort((a, b) -> Double.compare(b.depth, a.depth));
        for (Poly p : base) { g.setColor(p.color); g.fill(p.path); }

        // Felder
        int checkSq = board.inCheck() ? board.kingSquare(board.side) : -1;
        for (int sq = 0; sq < 64; sq++) {
            double x = cxOf(sq), z = czOf(sq);
            double[][] pts = {{x - .5, 0, z - .5}, {x + .5, 0, z - .5}, {x + .5, 0, z + .5}, {x - .5, 0, z + .5}};
            Path2D p = new Path2D.Double();
            for (int i = 0; i < 4; i++) {
                double[] pr = project(pts[i][0], pts[i][1], pts[i][2]);
                if (i == 0) p.moveTo(pr[0], pr[1]); else p.lineTo(pr[0], pr[1]);
            }
            p.closePath();
            squarePolys[sq] = p;
            boolean light = ((sq & 7) + (sq >> 3)) % 2 == 1;
            g.setColor(light ? Theme.lightSquare() : Theme.darkSquare());
            g.fill(p);
            Color overlay = null;
            if (lastMove != Move.NONE && (Move.from(lastMove) == sq || Move.to(lastMove) == sq)) overlay = Theme.lastMove();
            if (sq == selected) overlay = Theme.selected();
            if (targets.contains(sq)) overlay = new Color(0x2E, 0x8B, 0x57, 120);
            if (sq == checkSq) overlay = Theme.check();
            if (overlay != null) { g.setColor(overlay); g.fill(p); }
            if (showCursor && hasFocus() && sq == cursorSq) {
                g.setColor(Theme.cursor());
                g.setStroke(new java.awt.BasicStroke(3f));
                g.draw(p);
            }
        }
        // Koordinaten
        g.setColor(Theme.muted());
        g.setFont(Theme.font(Font.BOLD, 12));
        for (int i = 0; i < 8; i++) {
            double[] pf = project(i - 3.5, 0, -4.25);
            g.drawString(String.valueOf((char) ('a' + i)), (float) pf[0] - 4, (float) pf[1] + 5);
            double[] pr = project(-4.25, 0, i - 3.5);
            g.drawString(String.valueOf((char) ('1' + i)), (float) pr[0] - 4, (float) pr[1] + 5);
        }
        // Figuren
        List<Poly> polys = new ArrayList<>();
        for (int sq = 0; sq < 64; sq++) {
            int pc = board.pieceAt(sq);
            if (pc == Piece.NONE) continue;
            boolean white = Piece.color(pc) == Piece.WHITE;
            Color col = white ? new Color(0xF2, 0xEC, 0xE0) : new Color(0x3A, 0x30, 0x2A);
            double cx = cxOf(sq), cz = czOf(sq);
            List<Poly> piece = new ArrayList<>();
            switch (Piece.type(pc)) {
                case Piece.PAWN -> lathe(piece, PAWN, cx, cz, 0, col);
                case Piece.ROOK -> lathe(piece, ROOK, cx, cz, 0, col);
                case Piece.BISHOP -> lathe(piece, BISHOP, cx, cz, 0, col);
                case Piece.QUEEN -> lathe(piece, QUEEN, cx, cz, 0, col);
                case Piece.KING -> {
                    lathe(piece, KING, cx, cz, 0, col);
                    box(piece, cx, 1.17, cz, 0.04, 0.13, 0.04, col);
                    box(piece, cx, 1.20, cz, 0.11, 0.035, 0.04, col);
                }
                case Piece.KNIGHT -> {
                    lathe(piece, KNIGHT_BASE, cx, cz, 0, col);
                    knightHead(piece, cx, cz, white ? 1 : -1, col);
                }
                default -> { }
            }
            // Figuren als Ganzes nach Tiefe sortieren, intern ebenfalls
            piece.sort((a, b) -> Double.compare(b.depth, a.depth));
            double d = project(cx, 0.4, cz)[2];
            for (Poly p : piece) polys.add(new Poly(p.path, d * 1000 + p.depth, p.color));
        }
        polys.sort((a, b) -> Double.compare(b.depth, a.depth));
        for (Poly p : polys) {
            g.setColor(p.color);
            g.fill(p.path);
            g.setColor(new Color(0, 0, 0, 18));
            g.draw(p.path);
        }
        if (hintMove != Move.NONE) {
            double[] a = project(cxOf(Move.from(hintMove)), 0.05, czOf(Move.from(hintMove)));
            double[] b = project(cxOf(Move.to(hintMove)), 0.05, czOf(Move.to(hintMove)));
            g.setColor(new Color(0x2E, 0x8B, 0x57, 200));
            g.setStroke(new java.awt.BasicStroke(6f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g.draw(new java.awt.geom.Line2D.Double(a[0], a[1], b[0], b[1]));
            g.fill(new java.awt.geom.Ellipse2D.Double(b[0] - 8, b[1] - 8, 16, 16));
        }
        g.setColor(Theme.muted());
        g.setFont(Theme.font(Font.PLAIN, 11));
        g.drawString(Theme.lang().equals("de") ? "3D · Ziehen = drehen, Mausrad = zoomen" : "3D · drag = rotate, wheel = zoom", 10, getHeight() - 10);
        g.dispose();
    }
}
