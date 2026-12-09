package at.steinitz.gui;

import at.steinitz.core.Board;
import at.steinitz.core.Piece;
import at.steinitz.rl.Trainer;
import at.steinitz.search.Search;
import at.steinitz.search.SearchLimits;
import at.steinitz.tools.EloStats;
import at.steinitz.tools.Match;
import at.steinitz.tools.Tournament;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Dialoge: Neue Partie, Engine-Einstellungen, Turnier, RL-Training, Analysebericht. */
final class Dialogs {
    private Dialogs() {}

    record NewGame(SteinitzApp.Mode mode, int humanColor, SteinitzApp.Tc tc, long baseMs, long incMs, long moveMs,
                   int depth, long nodes, int eloWhite, int eloBlack, String fen) { }

    record SettingsResult(int threads, int hash, int multipv, int probeDepth, int netWeight, boolean ponder) { }

    /** Auswahl im Eröffnungstraining: Linie, Farbe, nur vorführen? */
    record OpeningChoice(at.steinitz.io.Eco.Line line, int color, boolean show) { }

    private static JPanel form() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(new EmptyBorder(10, 10, 10, 10));
        return p;
    }

    private static void row(JPanel p, int y, String label, JComponent c) {
        GridBagConstraints a = new GridBagConstraints();
        a.gridx = 0; a.gridy = y; a.anchor = GridBagConstraints.WEST; a.insets = new Insets(4, 4, 4, 12);
        p.add(new JLabel(label), a);
        GridBagConstraints b = new GridBagConstraints();
        b.gridx = 1; b.gridy = y; b.fill = GridBagConstraints.HORIZONTAL; b.weightx = 1; b.insets = new Insets(4, 4, 4, 4);
        p.add(c, b);
    }

    private static JSlider eloSlider(int v) {
        JSlider s = new JSlider(Search.MIN_ELO, Search.MAX_ELO, v);
        s.setMajorTickSpacing(500);
        s.setPaintTicks(true);
        return s;
    }

    private static String eloText(int v) { return v >= Search.MAX_ELO ? Theme.t("newgame.fullStrength") : String.valueOf(v); }

    static NewGame newGame(Component parent, SteinitzApp.Mode mode, int color, SteinitzApp.Tc tc, long baseMs, long incMs,
                           long moveMs, int depth, long nodes, int eloW, int eloB) {
        JPanel p = form();
        JComboBox<String> modeBox = new JComboBox<>(new String[]{Theme.t("mode.humanEngine"), Theme.t("mode.engineEngine"), Theme.t("mode.humanHuman")});
        modeBox.setSelectedIndex(mode.ordinal());
        JComboBox<String> colorBox = new JComboBox<>(new String[]{Theme.t("label.white"), Theme.t("label.black")});
        colorBox.setSelectedIndex(color);
        JComboBox<String> tcBox = new JComboBox<>(new String[]{Theme.t("newgame.tcGame"), Theme.t("newgame.tcMove"), Theme.t("newgame.tcDepth"), Theme.t("newgame.tcNodes")});
        tcBox.setSelectedIndex(tc.ordinal());
        JSpinner minutes = new JSpinner(new SpinnerNumberModel(baseMs / 60000.0, 0.25, 600.0, 0.5));
        JSpinner inc = new JSpinner(new SpinnerNumberModel(incMs / 1000.0, 0.0, 120.0, 1.0));
        JSpinner moveSec = new JSpinner(new SpinnerNumberModel(moveMs / 1000.0, 0.05, 3600.0, 0.5));
        JSpinner depthSp = new JSpinner(new SpinnerNumberModel(depth, 1, 60, 1));
        JSpinner nodesSp = new JSpinner(new SpinnerNumberModel(nodes, 100L, 1_000_000_000L, 10_000L));
        JSlider sw = eloSlider(eloW), sb = eloSlider(eloB);
        JLabel lw = new JLabel(eloText(eloW)), lb = new JLabel(eloText(eloB));
        sw.addChangeListener(e -> lw.setText(eloText(sw.getValue())));
        sb.addChangeListener(e -> lb.setText(eloText(sb.getValue())));
        JTextField fen = new JTextField(30);
        int y = 0;
        row(p, y++, Theme.t("label.mode"), modeBox);
        row(p, y++, Theme.t("newgame.color"), colorBox);
        row(p, y++, Theme.t("newgame.tc"), tcBox);
        row(p, y++, Theme.t("newgame.minutes"), minutes);
        row(p, y++, Theme.t("newgame.increment"), inc);
        row(p, y++, Theme.t("newgame.tcMove") + " (" + Theme.t("newgame.seconds") + ")", moveSec);
        row(p, y++, Theme.t("newgame.depth"), depthSp);
        row(p, y++, Theme.t("newgame.nodes"), nodesSp);
        JPanel wp = new JPanel(new BorderLayout(6, 0)); wp.add(sw); wp.add(lw, BorderLayout.EAST);
        JPanel bp = new JPanel(new BorderLayout(6, 0)); bp.add(sb); bp.add(lb, BorderLayout.EAST);
        row(p, y++, Theme.t("newgame.whiteStrength"), wp);
        row(p, y++, Theme.t("newgame.blackStrength"), bp);
        row(p, y, Theme.t("newgame.fromFen"), fen);
        int r = JOptionPane.showConfirmDialog(parent, p, Theme.t("newgame.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return null;
        if (!fen.getText().isBlank()) {
            try { new Board(fen.getText().trim()); } catch (Exception e) {
                JOptionPane.showMessageDialog(parent, e.getMessage(), Theme.t("msg.error"), JOptionPane.ERROR_MESSAGE);
                return null;
            }
        }
        SteinitzApp.Mode m = SteinitzApp.Mode.values()[modeBox.getSelectedIndex()];
        int hc = colorBox.getSelectedIndex() == 0 ? Piece.WHITE : Piece.BLACK;
        return new NewGame(m, hc, SteinitzApp.Tc.values()[tcBox.getSelectedIndex()],
                Math.round(((Number) minutes.getValue()).doubleValue() * 60000), Math.round(((Number) inc.getValue()).doubleValue() * 1000),
                Math.round(((Number) moveSec.getValue()).doubleValue() * 1000), (Integer) depthSp.getValue(),
                ((Number) nodesSp.getValue()).longValue(), sw.getValue(), sb.getValue(), fen.getText());
    }

    static SettingsResult settings(Component parent, int threads, int hash, int multipv, int probeDepth, int netWeight, boolean ponder) {
        JPanel p = form();
        JSpinner t = new JSpinner(new SpinnerNumberModel(threads, 1, Search.MAX_THREADS, 1));
        JSpinner h = new JSpinner(new SpinnerNumberModel(hash, 16, 65536, 64));
        JSpinner mp = new JSpinner(new SpinnerNumberModel(multipv, 1, 10, 1));
        JSpinner pd = new JSpinner(new SpinnerNumberModel(probeDepth, 0, 100, 1));
        JSpinner nw = new JSpinner(new SpinnerNumberModel(netWeight, 0, 200, 10));
        row(p, 0, Theme.t("settings.threads") + " (max " + Runtime.getRuntime().availableProcessors() + " Kerne)", t);
        row(p, 1, Theme.t("settings.hash"), h);
        row(p, 2, Theme.t("settings.multipv"), mp);
        row(p, 3, Theme.t("settings.probeDepth"), pd);
        row(p, 4, Theme.t("settings.netWeight"), nw);
        JCheckBox pc = new JCheckBox(Theme.t("settings.ponder"), ponder);
        row(p, 5, Theme.t("settings.ponderLabel"), pc);
        int r = JOptionPane.showConfirmDialog(parent, p, Theme.t("engine.settings"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return null;
        return new SettingsResult((Integer) t.getValue(), (Integer) h.getValue(), (Integer) mp.getValue(), (Integer) pd.getValue(),
                (Integer) nw.getValue(), pc.isSelected());
    }

    /** Bedenkzeit setzen: Minuten Weiß, Minuten Schwarz, Inkrement. Rückgabe {wMs, bMs, incMs} oder null. */
    static long[] timeDialog(Component parent, long whiteMs, long blackMs, long incMs) {
        JPanel p = form();
        JSpinner w = new JSpinner(new SpinnerNumberModel(Math.round(whiteMs / 6000.0) / 10.0, 0.25, 600.0, 0.5));
        JSpinner b = new JSpinner(new SpinnerNumberModel(Math.round(blackMs / 6000.0) / 10.0, 0.25, 600.0, 0.5));
        JSpinner inc = new JSpinner(new SpinnerNumberModel(incMs / 1000.0, 0.0, 120.0, 1.0));
        row(p, 0, Theme.t("label.white") + " (" + Theme.t("newgame.minutes") + ")", w);
        row(p, 1, Theme.t("label.black") + " (" + Theme.t("newgame.minutes") + ")", b);
        row(p, 2, Theme.t("newgame.increment"), inc);
        int r = JOptionPane.showConfirmDialog(parent, p, Theme.t("game.changeTime"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return null;
        return new long[]{Math.round(((Number) w.getValue()).doubleValue() * 60000), Math.round(((Number) b.getValue()).doubleValue() * 60000),
                Math.round(((Number) inc.getValue()).doubleValue() * 1000)};
    }

    /** Elo-Wertung des Spielers: Kennzahlen, Verlauf als Diagramm und Tabelle, Zurücksetzen. */
    static void showRating(Component parent, at.steinitz.tools.PlayerRating rating, Runnable onChange) {
        java.util.List<at.steinitz.tools.PlayerRating.Entry> h = rating.history();
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setBorder(new EmptyBorder(6, 6, 6, 6));
        JLabel head = new JLabel("<html><span style='font-size:20pt'><b>" + rating.rating() + "</b></span>"
                + (rating.provisional() ? " &nbsp;" + Theme.t("rating.provisional") : "") + "<br>"
                + rating.games() + " " + Theme.t("rating.games") + " &nbsp;(+" + rating.wins() + " =" + rating.draws() + " −" + rating.losses() + ")"
                + "<br><i>" + Theme.t("rating.note") + "</i></html>");
        p.add(head, BorderLayout.NORTH);
        JComponent chart = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int wd = getWidth(), ht = getHeight();
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, wd, ht);
                java.util.List<Integer> pts = new java.util.ArrayList<>();
                pts.add(h.isEmpty() ? at.steinitz.tools.PlayerRating.START : h.get(0).before());
                for (at.steinitz.tools.PlayerRating.Entry e : h) pts.add(e.after());
                int mn = pts.stream().min(Integer::compare).orElse(1500) - 20, mx = pts.stream().max(Integer::compare).orElse(1500) + 20;
                g.setColor(new Color(0xDD, 0xDD, 0xDD));
                g.drawLine(40, ht - 20, wd - 10, ht - 20);
                g.setColor(Color.GRAY);
                g.drawString(String.valueOf(mx), 4, 14);
                g.drawString(String.valueOf(mn), 4, ht - 22);
                if (pts.size() > 1) {
                    java.awt.geom.Path2D path = new java.awt.geom.Path2D.Double();
                    for (int i = 0; i < pts.size(); i++) {
                        double x = 40 + (wd - 55) * i / (double) (pts.size() - 1);
                        double y = 10 + (ht - 35) * (mx - pts.get(i)) / (double) Math.max(1, mx - mn);
                        if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                    }
                    g.setColor(Theme.AUSTRIA_RED);
                    g.setStroke(new BasicStroke(2f));
                    g.draw(path);
                }
                g.dispose();
            }
        };
        chart.setPreferredSize(new Dimension(520, 160));
        String[] cols = {Theme.t("rating.colDate"), Theme.t("rating.colOpp"), Theme.t("rating.colResult"), Theme.t("rating.colColor"), "Elo", "±"};
        Object[][] rows = new Object[h.size()][];
        for (int i = 0; i < h.size(); i++) {
            at.steinitz.tools.PlayerRating.Entry e = h.get(h.size() - 1 - i);
            String res = e.score() == 1 ? "1" : e.score() == 0 ? "0" : "½";
            int d = e.after() - e.before();
            rows[i] = new Object[]{e.date(), e.opponentElo(), res, e.color().equals("w") ? Theme.t("label.white") : Theme.t("label.black"),
                    e.after(), (d >= 0 ? "+" : "") + d};
        }
        JTable table = new JTable(rows, cols);
        table.setEnabled(false);
        JScrollPane sp = new JScrollPane(table);
        sp.setPreferredSize(new Dimension(520, 180));
        JPanel mid = new JPanel(new BorderLayout(0, 6));
        mid.add(chart, BorderLayout.NORTH);
        mid.add(sp, BorderLayout.CENTER);
        p.add(mid, BorderLayout.CENTER);
        Object[] options = {"OK", Theme.t("rating.reset")};
        int c = JOptionPane.showOptionDialog(parent, p, Theme.t("tools.rating"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, options, options[0]);
        if (c == 1 && JOptionPane.showConfirmDialog(parent, Theme.t("rating.resetConfirm"), Theme.t("rating.reset"),
                JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
            rating.reset();
            if (onChange != null) onChange.run();
        }
    }

    /** Eröffnungstraining: Linie suchen oder zufällig, Farbe, Abfragen oder Vorführen. */
    static OpeningChoice openingTraining(Component parent) {
        java.util.List<at.steinitz.io.Eco.Line> all = at.steinitz.io.Eco.lines();
        String lang = Theme.lang();
        DefaultListModel<at.steinitz.io.Eco.Line> model = new DefaultListModel<>();
        JList<at.steinitz.io.Eco.Line> list = new JList<>(model);
        list.setCellRenderer((l, v, i, sel, foc) -> {
            JLabel c = new JLabel(v.label(lang) + "   (" + v.moves().length + " " + Theme.t("training.plies") + ")");
            c.setOpaque(true);
            c.setBorder(new EmptyBorder(2, 6, 2, 6));
            c.setBackground(sel ? new Color(0xD8, 0xA6, 0x4A) : Color.WHITE);
            return c;
        });
        JTextField search = new JTextField(30);
        Runnable filter = () -> {
            String q = search.getText().trim().toLowerCase(java.util.Locale.ROOT);
            model.clear();
            for (at.steinitz.io.Eco.Line l : all) {
                if (l.moves().length < 2) continue;
                if (q.isEmpty() || l.eco().toLowerCase(java.util.Locale.ROOT).startsWith(q)
                        || l.label("de").toLowerCase(java.util.Locale.ROOT).contains(q) || l.name().toLowerCase(java.util.Locale.ROOT).contains(q))
                    model.addElement(l);
            }
            if (!model.isEmpty()) list.setSelectedIndex(0);
        };
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { filter.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { filter.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { filter.run(); }
        });
        filter.run();
        JRadioButton white = new JRadioButton(Theme.t("label.white"), true), black = new JRadioButton(Theme.t("label.black"));
        ButtonGroup bg = new ButtonGroup();
        bg.add(white);
        bg.add(black);
        JPanel top = new JPanel(new BorderLayout(6, 6));
        top.add(new JLabel(Theme.t("training.search")), BorderLayout.WEST);
        top.add(search, BorderLayout.CENTER);
        JPanel colors = new JPanel(new FlowLayout(FlowLayout.LEFT));
        colors.add(new JLabel(Theme.t("newgame.color") + ":"));
        colors.add(white);
        colors.add(black);
        JScrollPane sp = new JScrollPane(list);
        sp.setPreferredSize(new Dimension(640, 360));
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(top, BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);
        p.add(colors, BorderLayout.SOUTH);
        Object[] options = {Theme.t("training.quiz"), Theme.t("training.show"), Theme.t("training.random"), Theme.t("msg.cancel")};
        int c = JOptionPane.showOptionDialog(parent, p, Theme.t("training.opening"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, options, options[0]);
        int color = white.isSelected() ? at.steinitz.core.Piece.WHITE : at.steinitz.core.Piece.BLACK;
        if (c == 2) {
            at.steinitz.io.Eco.Line l = at.steinitz.tools.OpeningDrill.random(new java.util.Random(), 6, search.getText());
            return l == null ? null : new OpeningChoice(l, color, false);
        }
        if ((c != 0 && c != 1) || list.getSelectedValue() == null) return null;
        return new OpeningChoice(list.getSelectedValue(), color, c == 1);
    }

    /** Endspieltraining: Aufgabe wählen (mit Hinweis, welche Aufgaben Syzygy benötigen, und Erfolgszähler). */
    static at.steinitz.tools.EndgameTrainer.Exercise endgameTraining(Component parent, at.steinitz.egtb.Tablebase tb) {
        String lang = Theme.lang();
        java.util.List<at.steinitz.tools.EndgameTrainer.Exercise> ex = at.steinitz.tools.EndgameTrainer.EXERCISES;
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 2));
        ButtonGroup bg = new ButtonGroup();
        java.util.List<JRadioButton> buttons = new java.util.ArrayList<>();
        for (at.steinitz.tools.EndgameTrainer.Exercise e : ex) {
            boolean ok = at.steinitz.tools.EndgameTrainer.available(e, tb);
            int solved = Theme.PREFS.getInt("eg.solved." + e.id(), 0);
            String txt = e.title(lang) + (solved > 0 ? "   \u2713 " + solved + "\u00D7" : "") + (ok ? "" : "   (" + Theme.t("training.needsTb") + ")");
            JRadioButton r = new JRadioButton(txt);
            r.setEnabled(ok);
            bg.add(r);
            buttons.add(r);
            p.add(r);
        }
        for (JRadioButton r : buttons) if (r.isEnabled()) { r.setSelected(true); break; }
        JLabel info = new JLabel("<html><i>" + (tb == null ? Theme.t("training.tbMissing") : Theme.t("training.tbPresent")) + "</i></html>");
        JPanel root = new JPanel(new BorderLayout(6, 8));
        root.add(p, BorderLayout.CENTER);
        root.add(info, BorderLayout.SOUTH);
        int r = JOptionPane.showConfirmDialog(parent, root, Theme.t("training.endgame"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return null;
        for (int i = 0; i < buttons.size(); i++) if (buttons.get(i).isSelected()) return ex.get(i);
        return null;
    }

    static void showReport(Component parent, String markdown) {
        JTextArea ta = new JTextArea(markdown, 24, 90);
        ta.setFont(Theme.mono(12));
        ta.setEditable(false);
        JButton save = new JButton("Speichern…");
        save.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setSelectedFile(new java.io.File("steinitz-analyse.md"));
            if (fc.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION) {
                try { Files.writeString(fc.getSelectedFile().toPath(), markdown, StandardCharsets.UTF_8); } catch (Exception ex) {
                    JOptionPane.showMessageDialog(parent, ex.getMessage());
                }
            }
        });
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.add(new JScrollPane(ta));
        p.add(save, BorderLayout.SOUTH);
        JOptionPane.showMessageDialog(parent, p, Theme.t("tools.analyzeGame"), JOptionPane.PLAIN_MESSAGE);
    }

    /** Turnier-Dialog (Rundenturnier, Kreuztabelle, Elo). */
    static final class MatchDialog extends JDialog {
        private final JTextArea log = new JTextArea(18, 80);
        private volatile boolean running;

        MatchDialog(Frame owner) {
            super(owner, Theme.t("match.title"), false);
            JPanel p = form();
            JTextArea engines = new JTextArea("name=Steinitz\nname=Steinitz-2000,elo=2000\nname=Steinitz-1500,elo=1500", 4, 60);
            JSpinner games = new JSpinner(new SpinnerNumberModel(10, 2, 10000, 2));
            JSpinner mt = new JSpinner(new SpinnerNumberModel(100, 10, 60000, 50));
            JSpinner conc = new JSpinner(new SpinnerNumberModel(Math.max(1, Runtime.getRuntime().availableProcessors() / 2), 1, 64, 1));
            row(p, 0, Theme.t("match.engines"), new JScrollPane(engines));
            row(p, 1, Theme.t("match.games"), games);
            row(p, 2, Theme.t("match.movetime"), mt);
            row(p, 3, "Parallel", conc);
            JButton start = new JButton(Theme.t("match.start"));
            log.setEditable(false);
            log.setFont(Theme.mono(12));
            start.addActionListener(e -> {
                if (running) return;
                running = true;
                start.setEnabled(false);
                List<Tournament.Spec> specs = new ArrayList<>();
                for (String line : engines.getText().split("\\R")) if (!line.isBlank()) specs.add(Tournament.parseSpec(line.trim()));
                int g = (Integer) games.getValue();
                long ms = ((Number) mt.getValue()).longValue();
                int c = (Integer) conc.getValue();
                new Thread(() -> runTournament(specs, g, ms, c, start), "gui-tournament").start();
            });
            JPanel south = new JPanel(new BorderLayout());
            south.add(start, BorderLayout.NORTH);
            south.add(new JScrollPane(log), BorderLayout.CENTER);
            JPanel root = new JPanel(new BorderLayout());
            root.add(p, BorderLayout.NORTH);
            root.add(south, BorderLayout.CENTER);
            setContentPane(root);
            pack();
            setLocationRelativeTo(owner);
        }

        private void append(String s) { SwingUtilities.invokeLater(() -> { log.append(s + "\n"); log.setCaretPosition(log.getDocument().getLength()); }); }

        private void runTournament(List<Tournament.Spec> specs, int games, long ms, int conc, JButton start) {
            try {
                int n = specs.size();
                double[][] pts = new double[n][n];
                int[][] gms = new int[n][n];
                Match.Config cfg = new Match.Config();
                cfg.games = games;
                cfg.useClock = false;
                cfg.concurrency = conc;
                cfg.event = "Steinitz GUI-Turnier";
                SearchLimits lim = SearchLimits.movetime(ms);
                for (int i = 0; i < n; i++) {
                    for (int j = i + 1; j < n; j++) {
                        append("== " + specs.get(i).name() + " – " + specs.get(j).name());
                        EloStats st = Match.run(Tournament.factory(specs.get(i), lim, "movetime " + ms, null),
                                Tournament.factory(specs.get(j), lim, "movetime " + ms, null), cfg,
                                o -> append("  " + (o.index() + 1) + ": " + o.game().tags.get("White") + " – "
                                        + o.game().tags.get("Black") + "  " + o.game().result() + "  (" + o.reason() + ")"));
                        pts[i][j] = st.wins() + 0.5 * st.draws();
                        pts[j][i] = st.losses() + 0.5 * st.draws();
                        gms[i][j] = gms[j][i] = st.games();
                        append("  " + st);
                    }
                }
                Tournament.Result r = new Tournament.Result(specs.stream().map(Tournament.Spec::name).toList(), pts, gms, Tournament.fitElo(pts, gms));
                append("\n" + r.report());
            } catch (Exception ex) {
                append("Fehler: " + ex);
            } finally {
                running = false;
                SwingUtilities.invokeLater(() -> start.setEnabled(true));
            }
        }
    }

    /** RL-Trainingsdialog mit Live-Log und Übernahme des besten Netzes. */
    static final class TrainingDialog extends JDialog {
        private final JTextArea log = new JTextArea(18, 90);
        private Trainer trainer;
        private Path best;

        TrainingDialog(Frame owner, Consumer<Path> activate) {
            super(owner, Theme.t("train.title"), false);
            JPanel p = form();
            JSpinner gens = new JSpinner(new SpinnerNumberModel(5, 1, 1000, 1));
            JSpinner games = new JSpinner(new SpinnerNumberModel(64, 2, 100000, 8));
            JSpinner nodes = new JSpinner(new SpinnerNumberModel(3000, 200, 1_000_000, 500));
            JSpinner gate = new JSpinner(new SpinnerNumberModel(64, 2, 100000, 8));
            JTextField out = new JTextField(Path.of(System.getProperty("user.home"), "steinitz-training").toString(), 30);
            JSpinner port = new JSpinner(new SpinnerNumberModel(8787, -1, 65535, 1));
            row(p, 0, Theme.t("train.generations"), gens);
            row(p, 1, Theme.t("train.games"), games);
            row(p, 2, Theme.t("train.nodes"), nodes);
            row(p, 3, Theme.t("train.gateGames"), gate);
            row(p, 4, Theme.t("train.out"), out);
            row(p, 5, Theme.t("train.dashboard"), port);
            JButton start = new JButton(Theme.t("train.start"));
            JButton stop = new JButton(Theme.t("train.stop"));
            JButton use = new JButton(Theme.t("train.useBest"));
            use.setEnabled(false);
            stop.setEnabled(false);
            log.setEditable(false);
            log.setFont(Theme.mono(12));
            start.addActionListener(e -> {
                Trainer.Config c = new Trainer.Config();
                c.generations = (Integer) gens.getValue();
                c.gamesPerGeneration = (Integer) games.getValue();
                c.nodesPerMove = ((Number) nodes.getValue()).longValue();
                c.gateNodes = c.nodesPerMove;
                c.gateGames = (Integer) gate.getValue();
                c.outDir = Path.of(out.getText());
                c.dashboardPort = (Integer) port.getValue();
                c.concurrency = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
                trainer = new Trainer(c, new Trainer.Listener() {
                    @Override public void log(String line) {
                        SwingUtilities.invokeLater(() -> { log.append(line + "\n"); log.setCaretPosition(log.getDocument().getLength()); });
                    }
                });
                start.setEnabled(false);
                stop.setEnabled(true);
                new Thread(() -> {
                    try {
                        best = trainer.run();
                        SwingUtilities.invokeLater(() -> use.setEnabled(true));
                    } catch (Exception ex) {
                        SwingUtilities.invokeLater(() -> log.append("Fehler: " + ex + "\n"));
                    } finally {
                        SwingUtilities.invokeLater(() -> { start.setEnabled(true); stop.setEnabled(false); });
                    }
                }, "gui-training").start();
            });
            stop.addActionListener(e -> { if (trainer != null) trainer.cancel(); });
            use.addActionListener(e -> { if (best != null) activate.accept(best); });
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
            buttons.add(start);
            buttons.add(stop);
            buttons.add(use);
            JPanel root = new JPanel(new BorderLayout());
            root.add(p, BorderLayout.NORTH);
            JPanel c = new JPanel(new BorderLayout());
            c.add(buttons, BorderLayout.NORTH);
            c.add(new JScrollPane(log), BorderLayout.CENTER);
            root.add(c, BorderLayout.CENTER);
            setContentPane(root);
            pack();
            setLocationRelativeTo(owner);
        }
    }
}
