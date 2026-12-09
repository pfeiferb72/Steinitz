package at.steinitz.gui;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimaler SVG-Renderer für einfache Vektorgrafiken (z. B. Figurensätze): unterstützt {@code g}, {@code path}
 * (M, L, H, V, C, S, Q, T, A, Z – absolut und relativ), {@code circle}, Attribute und {@code style} für
 * fill, stroke, stroke-width, stroke-linecap, stroke-linejoin, fill-rule sowie {@code transform="matrix(...)"}.
 * Ohne externe Bibliotheken; Ergebnis wird einmal geparst und beliebig skaliert gezeichnet (DPI-scharf).
 */
final class SvgShape {
    private record Op(Shape shape, Color fill, Color stroke, float strokeWidth, int cap, int join) { }

    private final List<Op> ops = new ArrayList<>();
    private final double viewSize;

    private SvgShape(double viewSize) { this.viewSize = viewSize; }

    /** Parst ein SVG-Fragment (z. B. {@code <g>…</g>}) im Koordinatenraum viewSize × viewSize. */
    static SvgShape parse(String fragment, double viewSize) {
        SvgShape s = new SvgShape(viewSize);
        try {
            String xml = "<svg xmlns=\"http://www.w3.org/2000/svg\">" + fragment + "</svg>";
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Element root = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
            Map<String, String> style = new HashMap<>();
            style.put("fill", "#000");
            style.put("stroke", "none");
            style.put("stroke-width", "1");
            style.put("stroke-linecap", "butt");
            style.put("stroke-linejoin", "miter");
            style.put("fill-rule", "nonzero");
            s.walk(root, style);
        } catch (Exception e) {
            throw new IllegalArgumentException("SVG konnte nicht gelesen werden: " + e.getMessage(), e);
        }
        return s;
    }

    private void walk(Element el, Map<String, String> inherited) {
        Map<String, String> st = new HashMap<>(inherited);
        for (String a : new String[]{"fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin", "fill-rule"})
            if (el.hasAttribute(a)) st.put(a, el.getAttribute(a));
        if (el.hasAttribute("style")) {
            for (String decl : el.getAttribute("style").split(";")) {
                int c = decl.indexOf(':');
                if (c > 0) st.put(decl.substring(0, c).trim(), decl.substring(c + 1).trim());
            }
        }
        Shape shape = null;
        switch (el.getTagName()) {
            case "path" -> {
                Path2D p = parsePath(el.getAttribute("d"));
                p.setWindingRule("evenodd".equals(st.get("fill-rule")) ? Path2D.WIND_EVEN_ODD : Path2D.WIND_NON_ZERO);
                shape = p;
            }
            case "circle" -> {
                double cx = num(el.getAttribute("cx")), cy = num(el.getAttribute("cy")), r = num(el.getAttribute("r"));
                shape = new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r);
            }
            default -> { }
        }
        if (shape != null) {
            if (el.hasAttribute("transform")) shape = parseTransform(el.getAttribute("transform")).createTransformedShape(shape);
            ops.add(new Op(shape, color(st.get("fill")), color(st.get("stroke")), (float) num(st.get("stroke-width")),
                    cap(st.get("stroke-linecap")), join(st.get("stroke-linejoin"))));
        }
        NodeList ch = el.getChildNodes();
        for (int i = 0; i < ch.getLength(); i++) {
            Node n = ch.item(i);
            if (n instanceof Element e) walk(e, st);
        }
    }

    /** Zeichnet die Grafik in das Quadrat (x, y, size). */
    void draw(Graphics2D g0, double x, double y, double size) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.translate(x, y);
        g.scale(size / viewSize, size / viewSize);
        for (Op op : ops) {
            if (op.fill != null) {
                g.setColor(op.fill);
                g.fill(op.shape);
            }
            if (op.stroke != null && op.strokeWidth > 0) {
                g.setColor(op.stroke);
                g.setStroke(new BasicStroke(op.strokeWidth, op.cap, op.join, 4f));
                g.draw(op.shape);
            }
        }
        g.dispose();
    }

    // ------------------------------------------------------------------ Hilfen

    private static double num(String s) {
        if (s == null || s.isBlank()) return 0;
        return Double.parseDouble(s.trim().replace("px", ""));
    }

    private static Color color(String s) {
        if (s == null || s.equals("none") || s.isBlank()) return null;
        s = s.trim();
        if (s.startsWith("#")) {
            String h = s.substring(1);
            if (h.length() == 3) h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
            return new Color(Integer.parseInt(h, 16));
        }
        return switch (s) {
            case "white" -> Color.WHITE;
            case "black" -> Color.BLACK;
            default -> Color.BLACK;
        };
    }

    private static int cap(String s) {
        return "round".equals(s) ? BasicStroke.CAP_ROUND : "square".equals(s) ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_BUTT;
    }

    private static int join(String s) {
        return "round".equals(s) ? BasicStroke.JOIN_ROUND : "bevel".equals(s) ? BasicStroke.JOIN_BEVEL : BasicStroke.JOIN_MITER;
    }

    private static AffineTransform parseTransform(String t) {
        t = t.trim();
        if (t.startsWith("matrix(")) {
            double[] v = numbers(t.substring(7, t.indexOf(')')));
            return new AffineTransform(v[0], v[1], v[2], v[3], v[4], v[5]);
        }
        if (t.startsWith("translate(")) {
            double[] v = numbers(t.substring(10, t.indexOf(')')));
            return AffineTransform.getTranslateInstance(v[0], v.length > 1 ? v[1] : 0);
        }
        return new AffineTransform();
    }

    private static double[] numbers(String s) {
        List<Double> l = new ArrayList<>();
        Tokenizer tk = new Tokenizer(s);
        while (tk.hasNumber()) l.add(tk.number());
        double[] r = new double[l.size()];
        for (int i = 0; i < r.length; i++) r[i] = l.get(i);
        return r;
    }

    /** Zerlegt Pfaddaten in Befehle und Zahlen (inkl. Kurzformen wie "1.5.5" oder "-.3"). */
    private static final class Tokenizer {
        private final String s;
        private int i;

        Tokenizer(String s) { this.s = s; }

        private void skip() {
            while (i < s.length() && (Character.isWhitespace(s.charAt(i)) || s.charAt(i) == ',')) i++;
        }

        boolean hasNumber() {
            skip();
            if (i >= s.length()) return false;
            char c = s.charAt(i);
            return Character.isDigit(c) || c == '-' || c == '+' || c == '.';
        }

        boolean hasCommand() {
            skip();
            return i < s.length() && Character.isLetter(s.charAt(i));
        }

        char command() { skip(); return s.charAt(i++); }

        double number() {
            skip();
            int start = i;
            if (i < s.length() && (s.charAt(i) == '-' || s.charAt(i) == '+')) i++;
            boolean dot = false, exp = false;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (Character.isDigit(c)) { i++; continue; }
                if (c == '.' && !dot && !exp) { dot = true; i++; continue; }
                if ((c == 'e' || c == 'E') && !exp) {
                    exp = true;
                    i++;
                    if (i < s.length() && (s.charAt(i) == '-' || s.charAt(i) == '+')) i++;
                    continue;
                }
                break;
            }
            return Double.parseDouble(s.substring(start, i));
        }

        /** Flag bei Bögen: einzelnes Zeichen 0/1, auch ohne Trenner. */
        boolean flag() {
            skip();
            return s.charAt(i++) == '1';
        }
    }

    static Path2D parsePath(String d) {
        Path2D.Double p = new Path2D.Double();
        Tokenizer tk = new Tokenizer(d);
        double cx = 0, cy = 0, sx = 0, sy = 0, lcx = 0, lcy = 0;
        char cmd = 'M', prev = ' ';
        while (true) {
            if (tk.hasCommand()) cmd = tk.command();
            else if (!tk.hasNumber()) break;
            boolean rel = Character.isLowerCase(cmd);
            double ox = rel ? cx : 0, oy = rel ? cy : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M' -> {
                    cx = ox + tk.number(); cy = oy + tk.number();
                    p.moveTo(cx, cy);
                    sx = cx; sy = cy;
                    cmd = rel ? 'l' : 'L'; // folgende Paare sind Linien
                }
                case 'L' -> { cx = ox + tk.number(); cy = oy + tk.number(); p.lineTo(cx, cy); }
                case 'H' -> { cx = (rel ? cx : 0) + tk.number(); p.lineTo(cx, cy); }
                case 'V' -> { cy = (rel ? cy : 0) + tk.number(); p.lineTo(cx, cy); }
                case 'C' -> {
                    double x1 = ox + tk.number(), y1 = oy + tk.number(), x2 = ox + tk.number(), y2 = oy + tk.number();
                    cx = ox + tk.number(); cy = oy + tk.number();
                    p.curveTo(x1, y1, x2, y2, cx, cy);
                    lcx = x2; lcy = y2;
                }
                case 'S' -> {
                    char pu = Character.toUpperCase(prev);
                    double x1 = (pu == 'C' || pu == 'S') ? 2 * cx - lcx : cx, y1 = (pu == 'C' || pu == 'S') ? 2 * cy - lcy : cy;
                    double x2 = ox + tk.number(), y2 = oy + tk.number();
                    cx = ox + tk.number(); cy = oy + tk.number();
                    p.curveTo(x1, y1, x2, y2, cx, cy);
                    lcx = x2; lcy = y2;
                }
                case 'Q' -> {
                    double x1 = ox + tk.number(), y1 = oy + tk.number();
                    cx = ox + tk.number(); cy = oy + tk.number();
                    p.quadTo(x1, y1, cx, cy);
                    lcx = x1; lcy = y1;
                }
                case 'T' -> {
                    char pu = Character.toUpperCase(prev);
                    double x1 = (pu == 'Q' || pu == 'T') ? 2 * cx - lcx : cx, y1 = (pu == 'Q' || pu == 'T') ? 2 * cy - lcy : cy;
                    cx = ox + tk.number(); cy = oy + tk.number();
                    p.quadTo(x1, y1, cx, cy);
                    lcx = x1; lcy = y1;
                }
                case 'A' -> {
                    double rx = tk.number(), ry = tk.number(), phi = tk.number();
                    boolean large = tk.flag(), sweep = tk.flag();
                    double x2 = ox + tk.number(), y2 = oy + tk.number();
                    arc(p, cx, cy, rx, ry, phi, large, sweep, x2, y2);
                    cx = x2; cy = y2;
                }
                case 'Z' -> {
                    p.closePath();
                    cx = sx; cy = sy;
                }
                default -> throw new IllegalArgumentException("Nicht unterstützter Pfadbefehl: " + cmd);
            }
            prev = cmd;
            if (Character.toUpperCase(cmd) == 'Z' && !tk.hasCommand()) break; // Zahlen nach Z wären ungültig
        }
        return p;
    }

    /** Elliptischer Bogen nach SVG-Spezifikation (Anhang F.6), angenähert durch kubische Bézierkurven. */
    private static void arc(Path2D p, double x1, double y1, double rx, double ry, double phiDeg, boolean large, boolean sweep,
                            double x2, double y2) {
        if (rx == 0 || ry == 0) { p.lineTo(x2, y2); return; }
        if (x1 == x2 && y1 == y2) return;
        rx = Math.abs(rx);
        ry = Math.abs(ry);
        double phi = Math.toRadians(phiDeg), cos = Math.cos(phi), sin = Math.sin(phi);
        double dx = (x1 - x2) / 2, dy = (y1 - y2) / 2;
        double x1p = cos * dx + sin * dy, y1p = -sin * dx + cos * dy;
        double lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
        if (lambda > 1) { double sl = Math.sqrt(lambda); rx *= sl; ry *= sl; }
        double num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p;
        double den = rx * rx * y1p * y1p + ry * ry * x1p * x1p;
        double coef = (large == sweep ? -1 : 1) * Math.sqrt(Math.max(0, num / den));
        double cxp = coef * rx * y1p / ry, cyp = -coef * ry * x1p / rx;
        double cx = cos * cxp - sin * cyp + (x1 + x2) / 2, cy = sin * cxp + cos * cyp + (y1 + y2) / 2;
        double t1 = Math.atan2((y1p - cyp) / ry, (x1p - cxp) / rx);
        double t2 = Math.atan2((-y1p - cyp) / ry, (-x1p - cxp) / rx);
        double dt = t2 - t1;
        if (sweep && dt < 0) dt += 2 * Math.PI;
        else if (!sweep && dt > 0) dt -= 2 * Math.PI;
        int segs = (int) Math.ceil(Math.abs(dt) / (Math.PI / 2) - 1e-9);
        double step = dt / segs;
        double k = 4.0 / 3.0 * Math.tan(step / 4);
        double a = t1;
        for (int i = 0; i < segs; i++) {
            double b = a + step;
            double ca = Math.cos(a), sa = Math.sin(a), cb = Math.cos(b), sb = Math.sin(b);
            double[] q1 = map(ca - k * sa, sa + k * ca, rx, ry, cos, sin, cx, cy);
            double[] q2 = map(cb + k * sb, sb - k * cb, rx, ry, cos, sin, cx, cy);
            double[] q3 = map(cb, sb, rx, ry, cos, sin, cx, cy);
            p.curveTo(q1[0], q1[1], q2[0], q2[1], q3[0], q3[1]);
            a = b;
        }
    }

    private static double[] map(double ux, double uy, double rx, double ry, double cos, double sin, double cx, double cy) {
        double x = ux * rx, y = uy * ry;
        return new double[]{cos * x - sin * y + cx, sin * x + cos * y + cy};
    }
}
