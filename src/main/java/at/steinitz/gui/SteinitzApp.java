package at.steinitz.gui;

import at.steinitz.Steinitz;
import at.steinitz.book.PolyglotBook;
import at.steinitz.core.Board;
import at.steinitz.core.GameStatus;
import at.steinitz.core.Move;
import at.steinitz.core.Piece;
import at.steinitz.core.San;
import at.steinitz.egtb.Syzygy;
import at.steinitz.egtb.Tablebase;
import at.steinitz.eval.Network;
import at.steinitz.io.Game;
import at.steinitz.io.Pgn;
import at.steinitz.search.Search;
import at.steinitz.search.SearchInfo;
import at.steinitz.search.SearchLimits;
import at.steinitz.search.SearchListener;
import at.steinitz.tools.Analysis;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Hauptfenster der STEINITZ-Oberfläche: Partie, Engine, Analyse, 2D/3D-Brett, Uhren, Zugliste,
 * Bewertungsgraph, PGN/FEN, Werkzeuge (Partieanalyse, Turnier, RL-Training).
 */
public final class SteinitzApp {
    enum Mode { HUMAN_ENGINE, ENGINE_ENGINE, HUMAN_HUMAN }
    enum Tc { GAME, MOVE, DEPTH, NODES }

    private JFrame frame;
    private final Board2D board2d = new Board2D();
    private final Board3D board3d = new Board3D();
    private BoardComponent activeBoard = board2d;
    private final JPanel boardCards = new JPanel(new CardLayout());
    private final EvalGraph graph = new EvalGraph();
    private final MoveTableModel moveModel = new MoveTableModel();
    private final JTable moveTable = new JTable(moveModel);
    private final JTextArea engineText = new JTextArea(7, 30);
    private final JLabel status = new JLabel(" ");
    private final JLabel engineStatus = new JLabel(" ");
    private final ClockLabel whiteClock = new ClockLabel();
    private final ClockLabel blackClock = new ClockLabel();
    private final JTextField moveInput = new JTextField();
    private JCheckBoxMenuItem analysisItem, threeDItem, darkItem;

    // Partie- und Engine-Zustand
    private Game game = new Game();
    private Mode mode = Mode.HUMAN_ENGINE;
    private int humanColor = Piece.WHITE;
    private Tc tc = Tc.GAME;
    private long baseMs = 5 * 60_000, incMs = 3_000, moveMs = 3_000, nodesLimit = 200_000;
    private int depthLimit = 12;
    private int eloWhite = Search.MAX_ELO, eloBlack = Search.MAX_ELO;
    private final long[] clock = {baseMs, baseMs};
    private boolean gameOver;
    private String overReason;
    private long lastTick;
    private int searchToken;
    private final Search engine = new Search(new at.steinitz.eval.Evaluator(), Theme.PREFS.getInt("hash", 256));
    private final Search analyzer = new Search(engine.evaluator(), 64);
    private boolean analysisMode;
    private final Map<Integer, Integer> evals = new HashMap<>();
    private final Map<Integer, String> annotations = new HashMap<>();
    private PolyglotBook book;
    private final at.steinitz.tools.PlayerRating rating = new at.steinitz.tools.PlayerRating(at.steinitz.tools.PlayerRating.defaultFile());
    private boolean rated;            // Partie zählt für die Elo-Wertung
    private boolean ratingApplied;    // Wertung für diese Partie bereits eingetragen
    private String unratedReason = "";
    private boolean lostOnTime;
    private final JLabel openingLabel = new JLabel(" ");
    // Training
    private final JLabel trainingLabel = new JLabel();
    private at.steinitz.tools.OpeningDrill drill;
    private at.steinitz.tools.EndgameTrainer.Exercise egExercise;
    private int egLastWdl = Integer.MIN_VALUE;
    private int egUserMoves;
    private Tc savedTc;
    private long savedMoveMs;
    private int savedEloBlack;
    // Pondern: Engine rechnet in der Bedenkzeit des Menschen
    private boolean pondering;
    private final java.util.Set<Integer> bookPlies = new java.util.HashSet<>(); // Halbzüge, die aus dem Buch kamen
    private Syzygy syzygy;
    private String netName;

    public static void launch() {
        SwingUtilities.invokeLater(() -> new SteinitzApp().start());
    }

    public static void main(String[] args) { launch(); }

    // ------------------------------------------------------------------ Aufbau

    private void start() {
        try { UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName()); } catch (Exception ignored) { }
        engine.setThreads(Theme.PREFS.getInt("threads", Math.max(1, Runtime.getRuntime().availableProcessors() / 2)));
        analyzer.setThreads(engine.threads());
        analyzer.setMultiPv(Theme.PREFS.getInt("multipv", 3));
        analyzer.setOwnBook(false);
        engine.setTbProbeDepth(Theme.PREFS.getInt("probeDepth", 1));
        analyzer.setTbProbeDepth(Theme.PREFS.getInt("probeDepth", 1));
        engine.evaluator().setNetworkWeight(Theme.PREFS.getInt("netWeight", 100));
        loadPersistedResources();

        frame = new JFrame("♚ STEINITZ – " + Theme.t("app.subtitle"));
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setIconImage(icon(64));
        buildUi();
        frame.setSize(1280, 860);
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
        new Timer(100, e -> tick()).start();
        new Thread(() -> { at.steinitz.io.Eco.table(); SwingUtilities.invokeLater(this::refresh); }, "eco-laden").start();
        newGame(Mode.HUMAN_ENGINE, Piece.WHITE, null);
        String shot = System.getProperty("steinitz.screenshot");
        if (shot != null) screenshotDemo(shot);
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.bg());
        root.add(header(), BorderLayout.NORTH);

        boardCards.add(board2d, "2d");
        boardCards.add(board3d, "3d");
        boardCards.setBorder(new EmptyBorder(10, 10, 4, 10));
        boardCards.setBackground(Theme.bg());
        for (BoardComponent b : new BoardComponent[]{board2d, board3d}) {
            b.setMoveListener(this::onHumanMove);
            b.setNavigationListener(new BoardComponent.NavigationListener() {
                @Override public void back() { navigate(game.cursor() - 1); }
                @Override public void forward() { navigate(game.cursor() + 1); }
                @Override public void first() { navigate(0); }
                @Override public void last() { navigate(game.length()); }
            });
        }
        JPanel center = new JPanel(new BorderLayout());
        center.setBackground(Theme.bg());
        center.add(boardCards, BorderLayout.CENTER);
        trainingLabel.setOpaque(true);
        trainingLabel.setBackground(new Color(0x2E, 0x5A, 0x3A));
        trainingLabel.setForeground(Color.WHITE);
        trainingLabel.setFont(Theme.font(Font.BOLD, 14));
        trainingLabel.setBorder(new EmptyBorder(8, 14, 8, 14));
        trainingLabel.setVisible(false);
        center.add(trainingLabel, BorderLayout.NORTH);
        center.add(navigationBar(), BorderLayout.SOUTH);
        root.add(center, BorderLayout.CENTER);

        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBackground(Theme.bg());
        side.setBorder(new EmptyBorder(10, 0, 10, 12));
        side.setPreferredSize(new Dimension(410, 600));

        JPanel clocks = new JPanel(new GridLayout(1, 2, 8, 0));
        clocks.setOpaque(false);
        clocks.add(whiteClock);
        clocks.add(blackClock);
        clocks.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
        clocks.setMinimumSize(new Dimension(200, 80));
        clocks.setPreferredSize(new Dimension(380, 80));
        side.add(clocks);
        side.add(Box.createVerticalStrut(8));

        moveTable.setFillsViewportHeight(true);
        moveTable.setRowHeight(Math.round(24 * Theme.fontScale));
        moveTable.setFont(Theme.font(Font.PLAIN, 14));
        moveTable.setShowGrid(false);
        moveTable.setCellSelectionEnabled(true);
        moveTable.setTableHeader(null);
        moveTable.getColumnModel().getColumn(0).setMaxWidth(50);
        moveTable.setDefaultRenderer(Object.class, new MoveRenderer());
        moveTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                int r = moveTable.rowAtPoint(e.getPoint()), c = moveTable.columnAtPoint(e.getPoint());
                int ply = moveModel.plyAt(r, c);
                if (ply >= 0) navigate(ply + 1);
            }
        });
        JScrollPane moveScroll = new JScrollPane(moveTable);
        openingLabel.setFont(Theme.font(Font.BOLD, 13));
        openingLabel.setForeground(Theme.accent());
        openingLabel.setBorder(new EmptyBorder(0, 2, 6, 2));
        JPanel movesBox = new JPanel(new BorderLayout());
        movesBox.setOpaque(false);
        movesBox.add(openingLabel, BorderLayout.NORTH);
        movesBox.add(moveScroll, BorderLayout.CENTER);
        side.add(card(Theme.t("label.moves"), movesBox, 1.0));

        moveInput.setToolTipText(Theme.t("label.enterMove"));
        moveInput.addActionListener(e -> typedMove());
        moveInput.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        side.add(Box.createVerticalStrut(6));
        JPanel inputRow = new JPanel(new BorderLayout(6, 0));
        inputRow.setOpaque(false);
        JLabel il = new JLabel(Theme.t("label.enterMove"));
        il.setForeground(Theme.muted());
        inputRow.add(il, BorderLayout.WEST);
        inputRow.add(moveInput, BorderLayout.CENTER);
        inputRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        side.add(inputRow);
        side.add(Box.createVerticalStrut(8));

        engineText.setEditable(false);
        engineText.setLineWrap(true);
        engineText.setWrapStyleWord(true);
        engineText.setFont(Theme.mono(12));
        JPanel engineBox = new JPanel(new BorderLayout());
        engineBox.setOpaque(false);
        engineStatus.setFont(Theme.font(Font.BOLD, 13));
        engineStatus.setForeground(Theme.accent());
        engineBox.add(engineStatus, BorderLayout.NORTH);
        engineBox.add(new JScrollPane(engineText), BorderLayout.CENTER);
        side.add(card(Theme.t("label.engine"), engineBox, 0.6));
        side.add(Box.createVerticalStrut(8));
        graph.setOnSelect(this::navigate);
        side.add(card(Theme.t("label.eval"), graph, 0.0));
        for (Component c : side.getComponents()) if (c instanceof JComponent jc) jc.setAlignmentX(Component.LEFT_ALIGNMENT);
        root.add(side, BorderLayout.EAST);

        status.setBorder(new EmptyBorder(6, 12, 6, 12));
        status.setFont(Theme.font(Font.PLAIN, 12));
        status.setForeground(Theme.muted());
        JPanel south = new JPanel(new BorderLayout());
        south.setBackground(Theme.panel());
        south.setBorder(new MatteBorder(1, 0, 0, 0, Theme.border()));
        south.add(status, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);

        frame.setJMenuBar(menus());
        frame.setContentPane(root);
        styleTree(root);
    }

    private JComponent navigationBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 4));
        bar.setBackground(Theme.bg());
        String[][] buttons = {{"|\u25C0", "nav.first"}, {"\u25C0", "nav.back"}, {"\u25B6", "nav.forward"},
                {"\u25B6|", "nav.last"}, {"\u21C5", "view.flip"}};
        Runnable[] actions = {() -> navigate(0), () -> navigate(game.cursor() - 1), () -> navigate(game.cursor() + 1),
                () -> navigate(game.length()), this::flip};
        for (int i = 0; i < buttons.length; i++) {
            JButton b = new JButton(buttons[i][0]);
            b.setToolTipText(Theme.t(buttons[i][1]));
            b.setFont(Theme.font(Font.BOLD, 15));
            b.setFocusable(false);
            b.setMargin(new Insets(4, 14, 4, 14));
            Runnable r = actions[i];
            b.addActionListener(e -> { r.run(); activeBoard.requestFocusInWindow(); });
            bar.add(b);
        }
        return bar;
    }

    private JComponent header() {
        JPanel h = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0;
                g.setColor(Theme.dark ? new Color(0x12, 0x0F, 0x0D) : new Color(0x2B, 0x22, 0x1C));
                g.fillRect(0, 0, getWidth(), getHeight());
                // Rot-Weiß-Rot-Akzent
                int y = getHeight() - 4;
                int w3 = getWidth() / 3;
                g.setColor(Theme.AUSTRIA_RED); g.fillRect(0, y, w3, 4);
                g.setColor(Color.WHITE); g.fillRect(w3, y, w3, 4);
                g.setColor(Theme.AUSTRIA_RED); g.fillRect(2 * w3, y, getWidth() - 2 * w3, 4);
            }
        };
        h.setBorder(new EmptyBorder(10, 18, 12, 18));
        JLabel title = new JLabel("♚  S T E I N I T Z");
        title.setFont(Theme.font(Font.BOLD, 24));
        title.setForeground(new Color(0xF3, 0xEA, 0xDA));
        JLabel sub = new JLabel(Theme.t("app.subtitle") + "  ·  " + Theme.t("app.tagline"));
        sub.setFont(Theme.font(Font.ITALIC, 13));
        sub.setForeground(new Color(0xC9, 0xB5, 0x92));
        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        left.add(title);
        left.add(sub);
        JLabel est = new JLabel("<html><div style='text-align:right'><b>EST. 2026 · AUSTRIA</b><br>"
                + "<span style='font-size:90%'>Software by " + Steinitz.AUTHOR + "</span><br>"
                + "<span style='font-size:90%'>" + Steinitz.COPYRIGHT + "</span></div></html>");
        est.setFont(Theme.font(Font.PLAIN, 11));
        est.setHorizontalAlignment(SwingConstants.RIGHT);
        est.setForeground(new Color(0xC9, 0xB5, 0x92));
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 0));
        right.setOpaque(false);
        right.add(est);
        Image logo = companyLogo(true, 42);
        if (logo != null) right.add(new JLabel(new ImageIcon(logo)));
        linkToWebsite(right);
        h.add(left, BorderLayout.WEST);
        h.add(right, BorderLayout.EAST);
        return h;
    }

    /** Firmenlogo HNP DataTech Consulting GmbH; {@code light} = helle Variante für dunklen Hintergrund. */
    static Image companyLogo(boolean light, int height) {
        java.net.URL u = SteinitzApp.class.getResource(light ? "img/hnp-logo-light.png" : "img/hnp-logo.png");
        if (u == null) return null;
        try {
            java.awt.image.BufferedImage src = javax.imageio.ImageIO.read(u);
            int w = (int) Math.round(src.getWidth() * (double) height / src.getHeight());
            return src.getScaledInstance(w, height, Image.SCALE_SMOOTH);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** Macht eine Komponente (samt Kindern) zum Link auf die Firmen-Homepage. */
    static void linkToWebsite(JComponent c) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.setToolTipText(Steinitz.WEBSITE);
        java.awt.event.MouseAdapter open = new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { openWebsite(); }
        };
        c.addMouseListener(open);
        for (Component k : c.getComponents())
            if (k instanceof JComponent jc) {
                jc.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                jc.setToolTipText(Steinitz.WEBSITE);
                jc.addMouseListener(open);
            }
    }

    static void openWebsite() {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new java.net.URI(Steinitz.WEBSITE));
                return;
            }
            String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            String[] cmd = os.contains("win") ? new String[]{"rundll32", "url.dll,FileProtocolHandler", Steinitz.WEBSITE}
                    : os.contains("mac") ? new String[]{"open", Steinitz.WEBSITE} : new String[]{"xdg-open", Steinitz.WEBSITE};
            new ProcessBuilder(cmd).start();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(null, Steinitz.WEBSITE, "Website", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private JComponent card(String title, JComponent content, double weight) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(Theme.panel());
        p.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(1, 1, 1, 1, Theme.border()), new EmptyBorder(6, 8, 8, 8)));
        JLabel t = new JLabel(title.toUpperCase());
        t.setFont(Theme.font(Font.BOLD, 11));
        t.setForeground(Theme.muted());
        t.setBorder(new EmptyBorder(0, 0, 4, 0));
        p.add(t, BorderLayout.NORTH);
        p.add(content, BorderLayout.CENTER);
        if (weight == 0) p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 140));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private void styleTree(Component c) {
        if (c instanceof JTable || c instanceof JTextArea || c instanceof JTextField || c instanceof JList) {
            c.setBackground(Theme.panel());
            c.setForeground(Theme.text());
            if (c instanceof JTextField tf) tf.setCaretColor(Theme.text());
        }
        if (c instanceof JScrollPane sp) {
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.getViewport().setBackground(Theme.panel());
        }
        if (c instanceof Container ct) for (Component ch : ct.getComponents()) styleTree(ch);
    }

    private JMenuBar menus() {
        JMenuBar mb = new JMenuBar();
        int ctrl = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        JMenu g = new JMenu(Theme.t("menu.game"));
        g.add(item(Theme.t("game.new"), KeyStroke.getKeyStroke(KeyEvent.VK_N, ctrl), e -> newGameDialog()));
        g.addSeparator();
        g.add(item(Theme.t("game.loadPgn"), KeyStroke.getKeyStroke(KeyEvent.VK_O, ctrl), e -> loadPgn()));
        g.add(item(Theme.t("game.savePgn"), KeyStroke.getKeyStroke(KeyEvent.VK_S, ctrl), e -> savePgn()));
        g.add(item(Theme.t("game.copyPgn"), null, e -> { tagOpening(); copy(Pgn.write(game)); }));
        g.add(item(Theme.t("game.copyFen"), KeyStroke.getKeyStroke(KeyEvent.VK_C, ctrl | InputEvent.SHIFT_DOWN_MASK), e -> copy(game.board().fen())));
        g.add(item(Theme.t("game.pasteFen"), KeyStroke.getKeyStroke(KeyEvent.VK_V, ctrl | InputEvent.SHIFT_DOWN_MASK), e -> pasteFen()));
        g.addSeparator();
        g.add(item(Theme.t("game.first"), KeyStroke.getKeyStroke(KeyEvent.VK_HOME, 0), e -> navigate(0)));
        g.add(item(Theme.t("game.undo"), KeyStroke.getKeyStroke(KeyEvent.VK_Z, ctrl), e -> undo()));
        g.add(item(Theme.t("game.redo"), KeyStroke.getKeyStroke(KeyEvent.VK_Y, ctrl), e -> redo()));
        g.add(item(Theme.t("game.last"), KeyStroke.getKeyStroke(KeyEvent.VK_END, 0), e -> navigate(game.length())));
        g.addSeparator();
        g.add(item(Theme.t("game.changeTime"), KeyStroke.getKeyStroke(KeyEvent.VK_T, ctrl), e -> changeTime()));
        g.add(item(Theme.t("game.resign"), null, e -> resign()));
        g.add(item(Theme.t("game.quit"), KeyStroke.getKeyStroke(KeyEvent.VK_Q, ctrl), e -> System.exit(0)));
        mb.add(g);

        JMenu v = new JMenu(Theme.t("menu.view"));
        v.add(item(Theme.t("view.flip"), KeyStroke.getKeyStroke(KeyEvent.VK_F, ctrl), e -> flip()));
        threeDItem = new JCheckBoxMenuItem(Theme.t("view.3d"));
        threeDItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_3, ctrl));
        threeDItem.addActionListener(e -> set3d(threeDItem.isSelected()));
        v.add(threeDItem);
        darkItem = new JCheckBoxMenuItem(Theme.t("view.dark"), Theme.dark);
        darkItem.addActionListener(e -> { Theme.dark = darkItem.isSelected(); Theme.save(); rebuild(); });
        v.add(darkItem);
        v.add(item(Theme.t("view.zoomIn"), KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, ctrl), e -> { Theme.fontScale = Math.min(2f, Theme.fontScale + 0.1f); Theme.save(); rebuild(); }));
        v.add(item(Theme.t("view.zoomOut"), KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, ctrl), e -> { Theme.fontScale = Math.max(0.8f, Theme.fontScale - 0.1f); Theme.save(); rebuild(); }));
        JMenu lang = new JMenu(Theme.t("view.language"));
        lang.add(item("Deutsch", null, e -> { Theme.setLanguage("de"); rebuild(); }));
        lang.add(item("English", null, e -> { Theme.setLanguage("en"); rebuild(); }));
        v.add(lang);
        JMenu pieces = new JMenu(Theme.t("view.pieces"));
        ButtonGroup pg = new ButtonGroup();
        for (String[] ps : new String[][]{{"burnett", "Colin M. L. Burnett"}, {"glyph", Theme.t("view.piecesGlyph")}}) {
            JRadioButtonMenuItem it = new JRadioButtonMenuItem(ps[1], Theme.pieceSet.equals(ps[0]));
            it.addActionListener(e -> { Theme.pieceSet = ps[0]; Theme.save(); frame.repaint(); });
            pg.add(it);
            pieces.add(it);
        }
        v.add(pieces);
        mb.add(v);

        JMenu en = new JMenu(Theme.t("menu.engine"));
        analysisItem = new JCheckBoxMenuItem(Theme.t("engine.analysis"));
        analysisItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_A, ctrl | InputEvent.SHIFT_DOWN_MASK));
        analysisItem.addActionListener(e -> setAnalysis(analysisItem.isSelected()));
        en.add(analysisItem);
        en.add(item(Theme.t("engine.moveNow"), KeyStroke.getKeyStroke(KeyEvent.VK_M, ctrl), e -> moveNow()));
        en.addSeparator();
        en.add(item(Theme.t("engine.settings"), null, e -> settingsDialog()));
        en.add(item(Theme.t("engine.loadBook"), null, e -> chooseBook()));
        en.add(item(Theme.t("engine.loadSyzygy"), null, e -> chooseSyzygy()));
        en.add(item(Theme.t("engine.loadNet"), null, e -> chooseNet()));
        en.add(item(Theme.t("engine.unloadNet"), null, e -> { setNetwork(null, null); Theme.PREFS.remove("net"); }));
        mb.add(en);

        JMenu tools = new JMenu(Theme.t("menu.tools"));
        tools.add(item(Theme.t("tools.analyzeGame"), null, e -> analyzeGame()));
        tools.add(item(Theme.t("tools.rating"), null, e -> Dialogs.showRating(frame, rating, this::refresh)));
        tools.add(item(Theme.t("tools.match"), null, e -> new Dialogs.MatchDialog(frame).setVisible(true)));
        tools.add(item(Theme.t("tools.train"), null, e -> new Dialogs.TrainingDialog(frame, this::setNetworkFromFile).setVisible(true)));
        mb.add(tools);

        JMenu tr = new JMenu(Theme.t("menu.training"));
        tr.add(item(Theme.t("training.opening"), KeyStroke.getKeyStroke(KeyEvent.VK_E, ctrl), e -> openingTrainingDialog()));
        tr.add(item(Theme.t("training.endgame"), KeyStroke.getKeyStroke(KeyEvent.VK_G, ctrl), e -> endgameTrainingDialog()));
        tr.addSeparator();
        tr.add(item(Theme.t("training.hint"), KeyStroke.getKeyStroke(KeyEvent.VK_H, ctrl), e -> trainingHint()));
        tr.add(item(Theme.t("training.stop"), null, e -> endTraining(true)));
        mb.add(tr);

        JMenu help = new JMenu(Theme.t("menu.help"));
        help.add(item(Theme.t("help.keys"), null, e -> JOptionPane.showMessageDialog(frame, Theme.t("keys.text"), Theme.t("help.keys"), JOptionPane.INFORMATION_MESSAGE)));
        help.add(item(Theme.t("help.about"), null, e -> about()));
        mb.add(help);
        return mb;
    }

    private JMenuItem item(String text, KeyStroke ks, java.awt.event.ActionListener al) {
        JMenuItem i = new JMenuItem(text);
        if (ks != null) i.setAccelerator(ks);
        i.addActionListener(al);
        return i;
    }

    private void rebuild() {
        boolean was3d = activeBoard == board3d;
        frame.getContentPane().removeAll();
        boardCards.removeAll();
        buildUi();
        set3d(was3d);
        threeDItem.setSelected(was3d);
        analysisItem.setSelected(analysisMode);
        frame.setTitle("♚ STEINITZ – " + Theme.t("app.subtitle"));
        frame.revalidate();
        frame.repaint();
        refresh();
    }

    private static Image icon(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x2B, 0x22, 0x1C));
        g.fillRoundRect(0, 0, size, size, size / 4, size / 4);
        g.setColor(Theme.AUSTRIA_RED);
        g.fillRect(0, size - size / 8, size, size / 8);
        PieceRenderer.draw(g, Piece.make(Piece.WHITE, Piece.KING), size * 0.08, size * 0.02, size * 0.84);
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------ Ressourcen

    private void loadPersistedResources() {
        String b = Theme.PREFS.get("book", null);
        if (b != null && new File(b).isFile()) {
            try { setBook(PolyglotBook.open(Path.of(b))); } catch (Exception e) { status("Buch: " + e.getMessage()); }
        }
        String s = Theme.PREFS.get("syzygy", null);
        if (s != null && new File(s).isDirectory()) {
            try { setSyzygy(Syzygy.open(s)); } catch (Exception e) { status("Syzygy: " + e.getMessage()); }
        }
        String n = Theme.PREFS.get("net", null);
        if (n != null && new File(n).isFile()) setNetworkFromFile(Path.of(n));
    }

    private void setBook(PolyglotBook b) {
        book = b;
        engine.setBook(b);
        engine.setOwnBook(b != null);
    }

    private void setSyzygy(Syzygy s) {
        syzygy = s;
        engine.setTablebase(s);
        analyzer.setTablebase(s);
    }

    void setNetworkFromFile(Path p) {
        try {
            setNetwork(Network.load(p.toFile()), p.getFileName().toString());
            Theme.PREFS.put("net", p.toAbsolutePath().toString());
        } catch (Exception e) {
            error(e);
        }
    }

    private void setNetwork(Network n, String name) {
        stopEngines();
        engine.evaluator().setNetwork(n);
        engine.clearHash();
        analyzer.clearHash();
        netName = name;
        refresh();
    }

    // ------------------------------------------------------------------ Partiesteuerung

    private void newGame(Mode m, int human, String fen) {
        stopEngines();
        mode = m;
        humanColor = human;
        game = fen == null || fen.isBlank() ? new Game() : Game.fromFen(fen.trim());
        String engName = Steinitz.NAME;
        game.tags.put("Event", "Steinitz GUI");
        game.tags.put("Site", "Steinitz");
        switch (m) {
            case HUMAN_ENGINE -> {
                game.tags.put("White", human == Piece.WHITE ? playerName() : engName + eloSuffix(eloWhite, eloBlack, Piece.WHITE));
                game.tags.put("Black", human == Piece.BLACK ? playerName() : engName + eloSuffix(eloWhite, eloBlack, Piece.BLACK));
            }
            case ENGINE_ENGINE -> {
                game.tags.put("White", engName + eloSuffix(eloWhite, eloBlack, Piece.WHITE));
                game.tags.put("Black", engName + eloSuffix(eloWhite, eloBlack, Piece.BLACK));
            }
            case HUMAN_HUMAN -> {
                game.tags.put("White", Theme.t("label.white"));
                game.tags.put("Black", Theme.t("label.black"));
            }
        }
        if (tc == Tc.GAME) game.tags.put("TimeControl", baseMs / 1000 + "+" + incMs / 1000);
        clock[0] = clock[1] = baseMs;
        gameOver = false;
        overReason = null;
        lostOnTime = false;
        ratingApplied = false;
        rated = m == Mode.HUMAN_ENGINE && (fen == null || fen.isBlank());
        unratedReason = rated ? "" : (m == Mode.HUMAN_ENGINE ? Theme.t("rating.reasonFen") : "");
        evals.clear();
        bookPlies.clear();
        annotations.clear();
        engine.newGame();
        lastTick = System.currentTimeMillis();
        board2d.setFlipped(m == Mode.HUMAN_ENGINE && human == Piece.BLACK);
        board3d.setFlipped(board2d.isFlipped());
        refresh();
        maybeEngineMove();
    }

    private static String eloSuffix(int ew, int eb, int side) {
        int e = side == Piece.WHITE ? ew : eb;
        return e < Search.MAX_ELO ? " (Elo " + e + ")" : "";
    }

    private static String playerName() { return System.getProperty("user.name", "Spieler"); }

    private boolean isEngineTurn() {
        if (gameOver || analysisMode || game.cursor() != game.length()) return false;
        int side = game.board().side;
        return mode == Mode.ENGINE_ENGINE || (mode == Mode.HUMAN_ENGINE && side != humanColor);
    }

    private boolean isHumanTurn() {
        if (gameOver && !analysisMode) return game.cursor() != game.length();
        if (analysisMode || mode == Mode.HUMAN_HUMAN) return true;
        if (game.cursor() != game.length()) return true;
        return mode == Mode.HUMAN_ENGINE && game.board().side == humanColor;
    }

    private void onHumanMove(int from, int to) {
        if (!isHumanTurn()) return;
        Board b = game.board();
        List<Integer> cands = new ArrayList<>();
        for (int m : b.legalMoves()) if (Move.from(m) == from && Move.to(m) == to) cands.add(m);
        if (cands.isEmpty()) { status(Theme.t("msg.illegal")); return; }
        int move = cands.get(0);
        if (cands.size() > 1) {
            String[] opts = {"♛", "♜", "♝", "♞"};
            int[] types = {Piece.QUEEN, Piece.ROOK, Piece.BISHOP, Piece.KNIGHT};
            int choice = JOptionPane.showOptionDialog(frame, Theme.t("msg.promotion"), Theme.t("msg.promotion"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
            if (choice < 0) return;
            for (int m : cands) if (Move.promo(m) == types[choice]) move = m;
        }
        if (drill != null && !drillAccepts(move)) return;
        egRecordBefore();
        playMove(move, null);
        afterUserMove();
    }

    private void typedMove() {
        String t = moveInput.getText().trim();
        if (t.isEmpty() || !isHumanTurn()) return;
        int m = San.parse(game.board(), t);
        if (m == Move.NONE) {
            status(Theme.t("msg.illegal") + ": " + t);
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        moveInput.setText("");
        if (drill != null && !drillAccepts(m)) return;
        egRecordBefore();
        playMove(m, null);
        afterUserMove();
    }

    private void playMove(int move, Integer evalWhite) {
        boolean wasAtEnd = game.cursor() == game.length();
        if (!wasAtEnd && mode == Mode.HUMAN_ENGINE && !analysisMode) setUnrated(Theme.t("rating.reasonTakeback"));
        if (!wasAtEnd && gameOver) { gameOver = false; overReason = null; lostOnTime = false; }
        int side = game.board().side;
        if (tc == Tc.GAME && wasAtEnd && !analysisMode) clock[side] += incMs;
        final int newPly = game.cursor();
        bookPlies.removeIf(p -> p >= newPly);
        game.play(move);
        if (evalWhite != null) evals.put(game.length(), evalWhite);
        annotations.remove(game.length() - 1);
        checkGameOver();
        refresh();
        if (analysisMode) startAnalysis();
        else maybeEngineMove();
    }

    private void checkGameOver() {
        GameStatus st = game.status();
        if (st.isOver() && game.cursor() == game.length()) {
            gameOver = true;
            overReason = Theme.lang().equals("de") ? st.describeDe() : st.describeEn();
            applyRating();
            if (egExercise != null) SwingUtilities.invokeLater(() -> endgameFinished(st));
        }
    }

    private void setUnrated(String reason) {
        if (rated && !ratingApplied) {
            rated = false;
            unratedReason = reason;
        }
    }

    /** Engine-Elo der Seite (volle Stärke = Skalenmaximum). */
    private int engineElo(int side) { return side == Piece.WHITE ? eloWhite : eloBlack; }

    private String engineEloText(int side) {
        int e = engineElo(side);
        return e >= Search.MAX_ELO ? Theme.t("rating.full") + " (" + Search.MAX_ELO + ")" : "Elo " + e;
    }

    /** Trägt das Ergebnis einer gewerteten Partie in die Elo-Wertung ein. */
    private void applyRating() {
        if (!rated || ratingApplied || mode != Mode.HUMAN_ENGINE || analysisMode) return;
        String r = game.result();
        double whiteScore = r.equals("1-0") ? 1 : r.equals("0-1") ? 0 : r.equals("1/2-1/2") ? 0.5 : -1;
        if (whiteScore < 0) return;
        double score = humanColor == Piece.WHITE ? whiteScore : 1 - whiteScore;
        at.steinitz.tools.PlayerRating.Entry e = rating.record(engineElo(humanColor ^ 1), score,
                humanColor == Piece.WHITE ? "w" : "s", overReason == null ? "" : overReason);
        ratingApplied = true;
        int diff = e.after() - e.before();
        String msg = String.format(Theme.t("rating.changed"), e.before(), e.after(), (diff >= 0 ? "+" : "") + diff);
        ratingMessage = msg;
        engineStatus.setText(msg);
    }

    private String ratingMessage;

    private void maybeEngineMove() {
        if (pondering) { pondering = false; engine.stop(); } // Pondern endet mit dem Zug des Menschen
        if (!isEngineTurn()) return;
        int token = ++searchToken;
        Board b = game.board();
        int side = b.side;
        int elo = side == Piece.WHITE ? eloWhite : eloBlack;
        engine.setLimitStrength(elo < Search.MAX_ELO);
        engine.setElo(elo);
        SearchLimits l = new SearchLimits();
        switch (tc) {
            case GAME -> { l.wtime = clock[0]; l.btime = clock[1]; l.winc = incMs; l.binc = incMs; }
            case MOVE -> l.movetime = moveMs;
            case DEPTH -> l.depth = depthLimit;
            case NODES -> l.nodes = nodesLimit;
        }
        engineStatus.setText("⚙ " + Theme.t("label.engine") + " …");
        engine.start(b, l, new SearchListener() {
            @Override public void onInfo(SearchInfo info) {
                SwingUtilities.invokeLater(() -> { if (token == searchToken) showInfo(b, List.of(info), false); });
            }
            @Override public void onString(String s) {
                SwingUtilities.invokeLater(() -> { if (token == searchToken) engineStatus.setText(s); });
            }
            @Override public void onBestMove(int best, int ponder) {
                Search.SearchResult r = engine.lastResult();
                // Buchzug: Ergebnis ohne Suche (Tiefe 0, keine Knoten)
                boolean fromBook = r != null && r.depth() == 0 && r.nodes() == 0 && best != Move.NONE;
                SwingUtilities.invokeLater(() -> {
                    if (token != searchToken || best == Move.NONE) return;
                    if (fromBook) pendingBookPly = game.length();
                    Integer ev = r != null && r.depth() > 0 ? (side == Piece.WHITE ? r.score() : -r.score()) : null;
                    if (ev != null) ev = Math.max(-3000, Math.min(3000, ev));
                    if (mode == Mode.ENGINE_ENGINE) {
                        Timer t = new Timer(250, e -> { if (token == searchToken) playMove(best, null); });
                        t.setRepeats(false);
                        evalsPending = ev;
                        t.start();
                    } else {
                        playMove(best, ev);
                        startPonder(r != null ? r.ponderMove() : Move.NONE);
                    }
                });
            }
        });
    }

    /** Pondern: nach dem Engine-Zug in der Bedenkzeit des Menschen weiterrechnen (füllt die Hash-Tabelle). */
    private void startPonder(int ponderMove) {
        if (!Theme.PREFS.getBoolean("ponder", true) || mode != Mode.HUMAN_ENGINE || gameOver || analysisMode) return;
        if (engineElo(humanColor ^ 1) < Search.MAX_ELO) return; // begrenzte Stärke: kein Vorausrechnen
        if (game.cursor() != game.length() || game.board().side != humanColor) return;
        Board pb = game.board();
        if (ponderMove != Move.NONE && pb.isLegal(ponderMove)) pb.makeMove(ponderMove);
        if (GameStatus.of(pb).isOver()) return;
        pondering = true;
        engine.start(pb, SearchLimits.infinite(), null);
        engineStatus.setText("\u2699 " + Theme.t("engine.pondering"));
    }

    private Integer evalsPending;
    private int pendingBookPly = -1;

    private void moveNow() {
        if (engine.isRunning() && !pondering) { engine.stop(); return; }
        if (!gameOver && game.cursor() == game.length() && !analysisMode) {
            // Engine übernimmt die aktuelle Seite
            int side = game.board().side;
            if (mode == Mode.HUMAN_ENGINE && side == humanColor) {
                setUnrated(Theme.t("rating.reasonSwap"));
                humanColor = side ^ 1;
            }
            maybeEngineMove();
        }
    }

    private void stopEngines() {
        searchToken++;
        pondering = false;
        engine.stopAndWait();
        analyzer.stopAndWait();
    }

    private void undo() {
        stopEngines();
        if (mode == Mode.HUMAN_ENGINE && !gameOver && game.cursor() == game.length() && game.length() > 0)
            setUnrated(Theme.t("rating.reasonTakeback"));
        int target = game.cursor() - 1;
        if (mode == Mode.HUMAN_ENGINE && !analysisMode) {
            Board b = game.boardAt(Math.max(0, target));
            if (b.side != humanColor && target > 0) target--;
        }
        navigate(Math.max(0, target));
    }

    private void redo() {
        stopEngines();
        int target = game.cursor() + 1;
        if (mode == Mode.HUMAN_ENGINE && !analysisMode && target < game.length()) {
            Board b = game.boardAt(target);
            if (b.side != humanColor) target++;
        }
        navigate(Math.min(game.length(), target));
    }

    private void navigate(int ply) {
        ply = Math.max(0, Math.min(game.length(), ply));
        if (ply == game.cursor() && !analysisMode) return;
        stopEngines();
        game.goTo(ply);
        if (game.cursor() != game.length()) { /* Historie: Uhren pausieren */ }
        refresh();
        if (analysisMode) startAnalysis();
    }

    private void resign() {
        if (gameOver) return;
        stopEngines();
        int side = game.board().side;
        int loser = mode == Mode.HUMAN_ENGINE ? humanColor : side;
        game.setResult(loser == Piece.WHITE ? "0-1" : "1-0");
        gameOver = true;
        overReason = (loser == Piece.WHITE ? Theme.t("label.white") : Theme.t("label.black")) + " " + Theme.t("msg.resigned");
        applyRating();
        refresh();
    }

    private void flip() {
        board2d.setFlipped(!board2d.isFlipped());
        board3d.setFlipped(board2d.isFlipped());
        refresh();
    }

    private void set3d(boolean on) {
        activeBoard = on ? board3d : board2d;
        ((CardLayout) boardCards.getLayout()).show(boardCards, on ? "3d" : "2d");
        refresh();
        activeBoard.requestFocusInWindow();
    }

    private void tick() {
        long now = System.currentTimeMillis();
        long dt = now - lastTick;
        lastTick = now;
        if (tc != Tc.GAME || gameOver || analysisMode || game.cursor() != game.length() || mode == Mode.HUMAN_HUMAN && game.length() == 0) {
            updateClocks();
            return;
        }
        if (mode != Mode.HUMAN_HUMAN && game.length() == 0 && mode == Mode.HUMAN_ENGINE && humanColor == Piece.WHITE) {
            updateClocks();
            return; // Uhr startet mit dem ersten Zug
        }
        int side = game.board().side;
        clock[side] -= dt;
        if (clock[side] <= 0) {
            clock[side] = 0;
            stopEngines();
            gameOver = true;
            game.setResult(side == Piece.WHITE ? "0-1" : "1-0");
            overReason = side == Piece.WHITE ? Theme.t("msg.timeWhite") : Theme.t("msg.timeBlack");
            lostOnTime = true;
            applyRating();
            refresh();
            updateClocks();
            SwingUtilities.invokeLater(this::offerContinueAfterTimeLoss);
            return;
        }
        updateClocks();
    }

    private void offerContinueAfterTimeLoss() {
        if (System.getProperty("steinitz.screenshot") != null) return;
        String[] opts = {Theme.t("time.continue"), Theme.t("time.end")};
        int c = JOptionPane.showOptionDialog(frame, overReason + "\n" + (ratingMessage != null && ratingApplied ? ratingMessage + "\n" : "")
                        + "\n" + Theme.t("time.question"), Theme.t("msg.gameOver"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, opts, opts[0]);
        if (c == 0) changeTime();
    }

    /** Bedenkzeit ändern; nach Zeitverlust wird die Partie mit der neuen Zeit fortgesetzt. */
    private void changeTime() {
        long[] r = Dialogs.timeDialog(frame, tc == Tc.GAME ? Math.max(clock[0], 60_000) : baseMs,
                tc == Tc.GAME ? Math.max(clock[1], 60_000) : baseMs, incMs);
        if (r == null) return;
        stopEngines();
        tc = Tc.GAME;
        clock[0] = r[0];
        clock[1] = r[1];
        incMs = r[2];
        game.tags.put("TimeControl", r[0] / 1000 + "+" + incMs / 1000);
        if (gameOver && lostOnTime) {
            gameOver = false;
            lostOnTime = false;
            overReason = null;
            game.setResult("*");
            rated = false;
            unratedReason = Theme.t("rating.reasonResume");
            status(Theme.t("time.resumed"));
        } else if (mode == Mode.HUMAN_ENGINE && !gameOver && game.length() > 0) {
            setUnrated(Theme.t("rating.reasonTime"));
        }
        lastTick = System.currentTimeMillis();
        refresh();
        maybeEngineMove();
    }

    private void updateClocks() {
        boolean timed = tc == Tc.GAME;
        int side = game.board().side;
        whiteClock.set(game.tags.getOrDefault("White", Theme.t("label.white")), timed ? clock[0] : -1, side == Piece.WHITE && !gameOver, true);
        blackClock.set(game.tags.getOrDefault("Black", Theme.t("label.black")), timed ? clock[1] : -1, side == Piece.BLACK && !gameOver, false);
        whiteClock.setSub(clockSub(Piece.WHITE));
        blackClock.setSub(clockSub(Piece.BLACK));
    }

    // ------------------------------------------------------------------ Training

    private void showTraining(String html, Color bg) {
        trainingLabel.setText("<html>" + html + "</html>");
        trainingLabel.setBackground(bg);
        trainingLabel.setVisible(true);
    }

    private static final Color TRAIN_INFO = new Color(0x2E, 0x4A, 0x6A), TRAIN_OK = new Color(0x2E, 0x6A, 0x3A),
            TRAIN_BAD = new Color(0x8A, 0x2E, 0x2E);

    private void saveTrainingSettings() {
        if (savedTc == null) {
            savedTc = tc;
            savedMoveMs = moveMs;
            savedEloBlack = eloBlack;
        }
    }

    /** Beendet ein laufendes Training und stellt Bedenkzeit/Stärke wieder her. */
    private void endTraining(boolean announce) {
        boolean was = drill != null || egExercise != null;
        drill = null;
        egExercise = null;
        egLastWdl = Integer.MIN_VALUE;
        if (savedTc != null) {
            tc = savedTc;
            moveMs = savedMoveMs;
            eloBlack = savedEloBlack;
            savedTc = null;
        }
        trainingLabel.setVisible(false);
        board2d.setHint(Move.NONE);
        board3d.setHint(Move.NONE);
        if (announce && was) status(Theme.t("training.ended"));
        refresh();
    }

    private void openingTrainingDialog() {
        Dialogs.OpeningChoice c = Dialogs.openingTraining(frame);
        if (c != null) startOpening(c);
    }

    private void startOpening(Dialogs.OpeningChoice c) {
        stopEngines();
        if (analysisMode) { analysisMode = false; analysisItem.setSelected(false); }
        endTraining(false);
        saveTrainingSettings();
        tc = Tc.MOVE; // keine Uhr im Training
        at.steinitz.io.Eco.Line line = c.line();
        if (c.show()) {
            newGame(Mode.HUMAN_HUMAN, c.color(), null);
            for (int m : line.moves()) game.play(m);
            game.goTo(0);
            showTraining("\u265E " + Theme.t("training.showing") + ": <b>" + line.label(Theme.lang()) + "</b> \u00B7 "
                    + Theme.t("training.showHelp"), TRAIN_INFO);
            refresh();
            return;
        }
        newGame(Mode.HUMAN_HUMAN, c.color(), null);
        unratedReason = Theme.t("rating.reasonTraining");
        game.tags.put("Event", "Steinitz Eröffnungstraining");
        game.tags.put("White", c.color() == Piece.WHITE ? playerName() : "Steinitz");
        game.tags.put("Black", c.color() == Piece.BLACK ? playerName() : "Steinitz");
        board2d.setFlipped(c.color() == Piece.BLACK);
        board3d.setFlipped(c.color() == Piece.BLACK);
        drill = new at.steinitz.tools.OpeningDrill(line, c.color());
        updateDrillLabel(null);
        refresh();
        scheduleDrillReply();
    }

    private void updateDrillLabel(String feedback) {
        if (drill == null) return;
        int ply = game.cursor();
        String head = "\u265E " + Theme.t("training.opening.short") + ": <b>" + drill.line().label(Theme.lang()) + "</b> \u00B7 "
                + Math.min(ply, drill.length()) + "/" + drill.length() + " \u00B7 " + Theme.t("training.mistakes") + " " + drill.mistakes();
        String task = drill.finished(ply) ? "" : drill.usersTurn(ply) ? Theme.t("training.yourMove") : Theme.t("training.waiting");
        showTraining(head + "<br>" + (feedback != null ? feedback : task), feedback != null && feedback.startsWith("\u2717") ? TRAIN_BAD : TRAIN_INFO);
    }

    /** Prüft einen Zug im Eröffnungstraining; falsche Züge werden nicht ausgeführt. */
    private boolean drillAccepts(int move) {
        int ply = game.cursor();
        if (drill.finished(ply)) return true; // nach der Linie frei weiterspielen
        Board b = game.board();
        at.steinitz.tools.OpeningDrill.Verdict v = drill.check(ply, move);
        switch (v) {
            case CORRECT -> {
                board2d.setHint(Move.NONE);
                board3d.setHint(Move.NONE);
                return true;
            }
            case NOT_USERS_TURN -> { return false; }
            case WRONG -> {
                boolean theory = book != null && book.lookup(b).stream().anyMatch(e -> e.move() == move);
                String fb = "\u2717 " + San.toSan(b, move) + ": " + (theory ? Theme.t("training.otherTheory") : Theme.t("training.wrong"));
                updateDrillLabel(fb);
                Toolkit.getDefaultToolkit().beep();
                return false;
            }
            default -> { return true; }
        }
    }

    /** Nach einem Benutzerzug: Training fortsetzen (Gegenzug der Linie bzw. Endspielprüfung). */
    private void afterUserMove() {
        if (drill != null) {
            if (drill.finished(game.cursor())) drillFinished();
            else {
                updateDrillLabel("\u2713 " + Theme.t("training.correct"));
                scheduleDrillReply();
            }
        }
        if (egExercise != null) checkEndgameMove();
    }

    private void scheduleDrillReply() {
        if (drill == null) return;
        int ply = game.cursor();
        if (drill.finished(ply) || drill.usersTurn(ply) || game.cursor() != game.length()) return;
        at.steinitz.tools.OpeningDrill d = drill;
        Timer t = new Timer(450, e -> {
            if (drill != d || game.cursor() != ply || game.length() != ply) return;
            playMove(d.expected(ply), null);
            if (d.finished(game.cursor())) drillFinished();
            else updateDrillLabel(null);
        });
        t.setRepeats(false);
        t.start();
    }

    private void drillFinished() {
        at.steinitz.tools.OpeningDrill d = drill;
        if (d == null) return;
        String sum = d.summary(Theme.lang());
        showTraining("\u2713 " + Theme.t("training.lineDone") + "<br>" + sum, TRAIN_OK);
        String[] opts = {Theme.t("training.continueEngine"), Theme.t("training.nextLine"), Theme.t("training.done")};
        int c = JOptionPane.showOptionDialog(frame, Theme.t("training.lineDone") + "\n" + sum, Theme.t("training.opening"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, opts, opts[0]);
        drill = null;
        if (c == 0) {
            int color = d.userColor();
            endTraining(false);
            mode = Mode.HUMAN_ENGINE;
            humanColor = color;
            rated = false;
            unratedReason = Theme.t("rating.reasonTraining");
            game.tags.put("Event", "Steinitz Training");
            refresh();
            maybeEngineMove();
        } else if (c == 1) {
            openingTrainingDialog();
        } else {
            endTraining(false);
        }
    }

    private void endgameTrainingDialog() {
        at.steinitz.tools.EndgameTrainer.Exercise ex = Dialogs.endgameTraining(frame, syzygy);
        if (ex != null) startEndgame(ex);
    }

    private void startEndgame(at.steinitz.tools.EndgameTrainer.Exercise ex) {
        stopEngines();
        if (analysisMode) { analysisMode = false; analysisItem.setSelected(false); }
        endTraining(false);
        showTraining(Theme.t("training.generating"), TRAIN_INFO);
        Syzygy tb = syzygy;
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() {
                return at.steinitz.tools.EndgameTrainer.generate(ex, new java.util.Random(), tb);
            }
            @Override protected void done() {
                String fen;
                try { fen = get(); } catch (Exception e) { fen = null; }
                if (fen == null) {
                    showTraining("\u2717 " + Theme.t("training.noPosition"), TRAIN_BAD);
                    return;
                }
                saveTrainingSettings();
                tc = Tc.MOVE;
                moveMs = 800;
                eloBlack = Search.MAX_ELO;
                newGame(Mode.HUMAN_ENGINE, Piece.WHITE, fen);
                unratedReason = Theme.t("rating.reasonTraining");
                game.tags.put("Event", "Steinitz Endspieltraining: " + ex.title(Theme.lang()));
                egExercise = ex;
                egUserMoves = 0;
                egLastWdl = at.steinitz.tools.EndgameTrainer.EXERCISES.contains(ex) && tb != null
                        && game.board().pieceCount() <= tb.maxPieces() ? tb.probeWdl(game.board()) : Integer.MIN_VALUE;
                updateEndgameLabel(null);
                refresh();
            }
        }.execute();
    }

    private void updateEndgameLabel(String feedback) {
        if (egExercise == null) return;
        boolean win = egExercise.goal() == at.steinitz.tools.EndgameTrainer.Goal.WIN;
        String goal = win ? Theme.t("training.goalWin") : Theme.t("training.goalDraw");
        String extra = "";
        Board b = game.board();
        if (syzygy != null && b.pieceCount() <= syzygy.maxPieces() && b.side == Piece.WHITE && !gameOver) {
            int dtz = syzygy.probeDtz(b);
            if (dtz != Tablebase.FAIL && win && dtz > 0) extra = " \u00B7 " + String.format(Theme.t("training.dtz"), dtz);
        }
        if (!win) extra += " \u00B7 " + String.format(Theme.t("training.holdMoves"), Math.max(0, DRAW_TARGET_MOVES - egUserMoves));
        String head = "\u265A " + Theme.t("training.endgame.short") + ": <b>" + egExercise.title(Theme.lang()) + "</b> \u00B7 " + goal + extra;
        String body = feedback != null ? feedback : "\u2139 " + egExercise.tip(Theme.lang());
        showTraining(head + "<br>" + body, feedback != null && feedback.startsWith("\u2717") ? TRAIN_BAD : TRAIN_INFO);
    }

    private static final int DRAW_TARGET_MOVES = 15;

    /** Tabellenwert vor dem Benutzerzug (auch nach Zurücknehmen korrekt). */
    private void egRecordBefore() {
        if (egExercise == null) return;
        Board b = game.board();
        egLastWdl = syzygy != null && b.castling == 0 && b.pieceCount() <= syzygy.maxPieces() ? syzygy.probeWdl(b) : Integer.MIN_VALUE;
        if (egLastWdl == Tablebase.FAIL) egLastWdl = Integer.MIN_VALUE;
    }

    /** Nach jedem Benutzerzug im Endspieltraining: Wurde der Gewinn verspielt bzw. die Stellung verloren? */
    private void checkEndgameMove() {
        if (egExercise == null) return;
        egUserMoves++;
        Board b = game.board();
        int w = at.steinitz.tools.EndgameTrainer.whiteWdlAfterMove(b, syzygy);
        boolean win = egExercise.goal() == at.steinitz.tools.EndgameTrainer.Goal.WIN;
        String fb = null;
        if (w != Tablebase.FAIL && egLastWdl != Integer.MIN_VALUE) {
            if (win && egLastWdl == 2 && w < 2) fb = "\u2717 " + Theme.t("training.winLost");
            else if (!win && egLastWdl >= 0 && w < 0) fb = "\u2717 " + Theme.t("training.drawLost");
            else if (win) fb = "\u2713 " + Theme.t("training.stillWinning");
            else fb = "\u2713 " + Theme.t("training.stillDrawn");
            egLastWdl = w;
        }
        updateEndgameLabel(fb);
        if (!win && !gameOver && egUserMoves >= DRAW_TARGET_MOVES && (w == Tablebase.FAIL || w >= 0)) {
            stopEngines();
            gameOver = true;
            game.setResult("1/2-1/2");
            overReason = Theme.t("training.drawHeld");
            refresh();
            SwingUtilities.invokeLater(() -> endgameFinished(GameStatus.ONGOING));
        }
    }

    private void endgameFinished(GameStatus st) {
        at.steinitz.tools.EndgameTrainer.Exercise ex = egExercise;
        if (ex == null) return;
        boolean win = ex.goal() == at.steinitz.tools.EndgameTrainer.Goal.WIN;
        boolean success = win ? st == GameStatus.WHITE_MATES : st != GameStatus.BLACK_MATES;
        if (success) Theme.PREFS.putInt("eg.solved." + ex.id(), Theme.PREFS.getInt("eg.solved." + ex.id(), 0) + 1);
        String msg = (success ? "\u2713 " + Theme.t("training.solved") : "\u2717 " + Theme.t("training.failed")) + " \u2013 " + overReason;
        showTraining(msg, success ? TRAIN_OK : TRAIN_BAD);
        String[] opts = {Theme.t("training.again"), Theme.t("training.other"), Theme.t("training.done")};
        int c = JOptionPane.showOptionDialog(frame, msg, Theme.t("training.endgame"), JOptionPane.DEFAULT_OPTION,
                success ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE, null, opts, opts[0]);
        if (c == 0) startEndgame(ex);
        else if (c == 1) endgameTrainingDialog();
        else endTraining(false);
    }

    /** Hinweis: im Eröffnungstraining der Zug der Linie, im Endspieltraining der beste Zug laut Tabelle/Engine. */
    private void trainingHint() {
        if (drill != null) {
            int ply = game.cursor();
            if (drill.finished(ply) || !drill.usersTurn(ply)) return;
            drill.hintUsed();
            int m = drill.expected(ply);
            board2d.setHint(m);
            board3d.setHint(m);
            updateDrillLabel("\u2139 " + Theme.t("training.hintShown"));
            return;
        }
        if (egExercise != null && !gameOver && game.board().side == Piece.WHITE) {
            Search hs = new Search(engine.evaluator(), 16);
            hs.setOwnBook(false);
            hs.setTablebase(syzygy);
            Search.SearchResult r = hs.search(game.board(), SearchLimits.movetime(600));
            if (r != null && r.bestMove() != Move.NONE) {
                board2d.setHint(r.bestMove());
                board3d.setHint(r.bestMove());
            }
        }
    }

    /** Unterzeile der Uhr: Engine-Stärke bzw. Elo des Spielers. */
    private String clockSub(int color) {
        boolean engineSide = mode == Mode.ENGINE_ENGINE || (mode == Mode.HUMAN_ENGINE && color != humanColor);
        if (engineSide) return "Engine \u00B7 " + engineEloText(color);
        if (mode == Mode.HUMAN_ENGINE) {
            String r = Theme.t("rating.you") + " " + rating.rating() + (rating.provisional() ? "?" : "");
            return r + " \u00B7 " + (rated || ratingApplied ? Theme.t("rating.rated") : Theme.t("rating.unrated"));
        }
        return "";
    }

    // ------------------------------------------------------------------ Analyse

    private void setAnalysis(boolean on) {
        stopEngines();
        if (on && mode == Mode.HUMAN_ENGINE && !gameOver) setUnrated(Theme.t("rating.reasonAnalysis"));
        analysisMode = on;
        if (on) startAnalysis();
        else {
            board2d.setHint(Move.NONE);
            board3d.setHint(Move.NONE);
            refresh();
            maybeEngineMove();
        }
    }

    private void startAnalysis() {
        if (!analysisMode) return;
        int token = ++searchToken;
        Board b = game.board();
        List<SearchInfo> lines = new ArrayList<>();
        analyzer.setMultiPv(Theme.PREFS.getInt("multipv", 3));
        if (GameStatus.of(b).isOver()) { engineText.setText(""); return; }
        String tbLine = tbInfo(b);
        engineStatus.setText(Theme.t("engine.analysis") + (tbLine.isEmpty() ? "" : "  ·  " + tbLine));
        analyzer.start(b, SearchLimits.infinite(), new SearchListener() {
            @Override public void onInfo(SearchInfo info) {
                SwingUtilities.invokeLater(() -> {
                    if (token != searchToken) return;
                    if (info.multipv == 1) lines.clear();
                    lines.add(info);
                    showInfo(b, lines, true);
                });
            }
        });
    }

    private String tbInfo(Board b) {
        Tablebase t = syzygy;
        if (t == null || b.castling != 0 || b.pieceCount() > t.maxPieces()) return "";
        int w = t.probeWdl(b), d = t.probeDtz(b);
        if (w == Tablebase.FAIL) return "";
        String[] names = Theme.lang().equals("de")
                ? new String[]{"Verlust", "Verlust (50-Züge-Remis)", "Remis", "Gewinn (50-Züge-Remis)", "Gewinn"}
                : new String[]{"Loss", "Blessed loss", "Draw", "Cursed win", "Win"};
        return "TB: " + names[w + 2] + (d != Tablebase.FAIL ? ", DTZ " + d : "");
    }

    private void showInfo(Board b, List<SearchInfo> infos, boolean analysis) {
        StringBuilder sb = new StringBuilder();
        SearchInfo top = null;
        for (SearchInfo info : infos) {
            if (info.multipv == 1) top = info;
            int whiteScore = b.side == Piece.WHITE ? info.score : -info.score;
            String sc = info.mate ? ((b.side == Piece.WHITE ? info.mateIn : -info.mateIn) > 0 ? "#" : "#-") + Math.abs(info.mateIn)
                    : String.format(java.util.Locale.ROOT, "%+.2f", whiteScore / 100.0);
            sb.append(String.format("%d) %s  ", info.multipv, sc)).append(pvSan(b, info.pv, 12)).append('\n');
        }
        if (top != null) {
            sb.append(String.format(java.util.Locale.ROOT, "%s %d/%d  ·  %s %,d  ·  %s %,d  ·  TB %d",
                    Theme.t("label.depth"), top.depth, top.seldepth, Theme.t("label.nodes"), top.nodes, Theme.t("label.nps"),
                    top.nps / 1000, top.tbhits));
            if (analysis) {
                int hint = top.pv.length > 0 ? top.pv[0] : Move.NONE;
                board2d.setHint(hint);
                board3d.setHint(hint);
                int ws = b.side == Piece.WHITE ? top.score : -top.score;
                if (!top.mate) { evals.put(game.cursor(), ws); updateGraph(); }
            }
        }
        engineText.setText(sb.toString());
        engineText.setCaretPosition(0);
    }

    private static String pvSan(Board pos, int[] pv, int max) {
        Board b = pos.copy();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pv.length && i < max; i++) {
            if (!b.isLegal(pv[i])) break;
            if (b.side == Piece.WHITE) sb.append(b.fullmove).append(". ");
            else if (i == 0) sb.append(b.fullmove).append("… ");
            sb.append(San.toSan(b, pv[i])).append(' ');
            b.makeMove(pv[i]);
        }
        return sb.toString().trim();
    }

    private void analyzeGame() {
        if (game.length() == 0) return;
        stopEngines();
        Game g = game;
        Search s = new Search(engine.evaluator(), 64);
        s.setThreads(engine.threads());
        s.setOwnBook(false);
        s.setTablebase(syzygy);
        Analysis a = new Analysis(s, SearchLimits.movetime(Math.max(200, Theme.PREFS.getInt("analysisMs", 600))));
        status(Theme.t("msg.analyzing"));
        new SwingWorker<List<Analysis.MoveNote>, Integer>() {
            @Override protected List<Analysis.MoveNote> doInBackground() {
                return a.analyze(g, p -> publish(p));
            }
            @Override protected void process(List<Integer> chunks) {
                status(Theme.t("msg.analyzing") + " " + chunks.get(chunks.size() - 1) + "/" + g.length());
            }
            @Override protected void done() {
                try {
                    List<Analysis.MoveNote> notes = get();
                    annotations.clear();
                    for (Analysis.MoveNote n : notes) {
                        if (!n.symbol().isEmpty()) annotations.put(n.ply(), n.symbol());
                        evals.put(n.ply() + 1, Math.max(-3000, Math.min(3000, n.evalAfter())));
                        if (n.ply() == 0) evals.put(0, n.evalBefore());
                    }
                    refresh();
                    status(Theme.t("msg.analysisDone"));
                    Dialogs.showReport(frame, Analysis.report(g, notes));
                } catch (Exception e) {
                    error(e);
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ Anzeige

    /** Eröffnungsanzeige: ECO-Code und Name der zuletzt erreichten benannten Stellung, Hinweis bei Buchzügen. */
    private void updateOpening(Board b) {
        at.steinitz.io.Eco.Entry e = at.steinitz.io.Eco.classify(b);
        if (e == null) {
            openingLabel.setText(game.length() == 0 || game.cursor() == 0 ? " " : Theme.t("opening.unknown"));
            return;
        }
        String txt = "\u265E " + e.label(Theme.lang());
        int ply = game.cursor() - 1;
        if (ply >= 0 && bookPlies.contains(ply)) txt += "  \u00B7  " + Theme.t("opening.book");
        openingLabel.setText(txt);
        openingLabel.setToolTipText(e.eco() + " " + e.name());
    }

    /** Setzt die PGN-Tags ECO und Opening anhand der Partie. */
    private void tagOpening() {
        at.steinitz.io.Eco.Entry e = at.steinitz.io.Eco.classify(game.boardAt(game.length()));
        if (e != null) {
            game.tags.put("ECO", e.eco());
            game.tags.put("Opening", e.name());
        }
    }

    private void refresh() {
        if (pendingBookPly >= 0 && game.length() > pendingBookPly) {
            bookPlies.add(pendingBookPly);
            pendingBookPly = -1;
        }
        Board b = game.board();
        int last = game.cursor() > 0 ? game.moves().get(game.cursor() - 1) : Move.NONE;
        board2d.setPosition(b, last);
        board3d.setPosition(b, last);
        if (!analysisMode) { board2d.setHint(Move.NONE); board3d.setHint(Move.NONE); }
        board2d.setInteractive(isHumanTurn());
        board3d.setInteractive(isHumanTurn());
        moveModel.fireTableDataChanged();
        int row = moveModel.rowOf(game.cursor() - 1);
        if (row >= 0) moveTable.scrollRectToVisible(moveTable.getCellRect(row, 0, true));
        updateGraph();
        updateClocks();
        updateOpening(b);
        String modeName = switch (mode) {
            case HUMAN_ENGINE -> Theme.t("mode.humanEngine");
            case ENGINE_ENGINE -> Theme.t("mode.engineEngine");
            case HUMAN_HUMAN -> Theme.t("mode.humanHuman");
        };
        String res = gameOver ? "  ·  " + Theme.t("msg.gameOver") + ": " + overReason + " (" + game.result() + ")" : "";
        if (gameOver && ratingApplied && ratingMessage != null) res += "  ·  " + ratingMessage;
        if (mode == Mode.HUMAN_ENGINE && !rated && !ratingApplied && !unratedReason.isEmpty())
            res += "  ·  " + Theme.t("rating.unrated") + ": " + unratedReason;
        status(String.format("%s  ·  %s: %s  ·  %s: %s  ·  %s: %s  ·  %s%s",
                modeName, Theme.t("label.book"), book != null ? book.path().getFileName() : Theme.t("label.none"),
                Theme.t("label.tb"), syzygy != null ? syzygy.maxPieces() + "-Steiner" : Theme.t("label.none"),
                Theme.t("label.net"), netName != null ? netName : Theme.t("label.classical"),
                (b.side == Piece.WHITE ? Theme.t("label.white") : Theme.t("label.black")) + " " + Theme.t("label.toMove"), res));
        if (gameOver && !analysisMode)
            engineStatus.setText(overReason + (ratingApplied && ratingMessage != null ? "  ·  " + ratingMessage : ""));
        else if (!engine.isRunning() && !analysisMode) engineStatus.setText(" ");
        if (evalsPending != null) { evals.put(game.length(), evalsPending); evalsPending = null; }
    }

    private void updateGraph() { graph.setData(evals, Math.max(1, game.length()), game.cursor()); }

    private void status(String s) { status.setText(s); }

    private void error(Exception e) {
        JOptionPane.showMessageDialog(frame, e.getMessage(), Theme.t("msg.error"), JOptionPane.ERROR_MESSAGE);
    }

    private void about() {
        JPanel company = new JPanel();
        company.setLayout(new BoxLayout(company, BoxLayout.Y_AXIS));
        company.setOpaque(false);
        Image logo = companyLogo(false, 46);
        if (logo != null) {
            JLabel l = new JLabel(new ImageIcon(logo));
            l.setAlignmentX(0f);
            company.add(l);
        }
        JLabel link = new JLabel("<html><a href='" + Steinitz.WEBSITE + "'>" + Steinitz.WEBSITE.replace("https://", "") + "</a></html>");
        link.setAlignmentX(0f);
        company.add(link);
        linkToWebsite(company);
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(false);
        content.add(company, BorderLayout.SOUTH);
        JLabel text = new JLabel(
                "<html><div style='width:360px'><h2>♚ STEINITZ</h2><b>" + Theme.t("app.subtitle") + "</b><br><i>"
                        + Theme.t("app.tagline") + "</i><br><br>Version " + Steinitz.VERSION + " · EST. 2026 · AUSTRIA<br>"
                        + "Benannt nach Wilhelm Steinitz (1836–1900), dem ersten offiziellen Schachweltmeister.<br><br>"
                        + "UCI · Lazy SMP · Polyglot · Syzygy · NNUE-artige Bewertung · Reinforcement Learning<br>"
                        + "Java " + System.getProperty("java.version") + " · " + Runtime.getRuntime().availableProcessors() + " Kerne<br><br>"
                        + "<b>" + Steinitz.CREDIT + "</b><br>" + Steinitz.COPYRIGHT + "<br>"
                        + "<span style='font-size:90%'>" + Theme.t("about.thirdParty") + "</span></div></html>");
        content.add(text, BorderLayout.CENTER);
        JOptionPane.showMessageDialog(frame, content, Theme.t("help.about"), JOptionPane.PLAIN_MESSAGE, new ImageIcon(icon(72)));
    }

    // ------------------------------------------------------------------ Dateien & Dialoge

    private void loadPgn() {
        JFileChooser fc = new JFileChooser(Theme.PREFS.get("dir", "."));
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Theme.PREFS.put("dir", fc.getSelectedFile().getParent());
        try {
            List<Game> games = Pgn.load(fc.getSelectedFile().toPath());
            if (games.isEmpty()) return;
            endTraining(false);
            Game g = games.get(0);
            if (games.size() > 1) {
                String[] names = new String[games.size()];
                for (int i = 0; i < names.length; i++) {
                    Game x = games.get(i);
                    names[i] = (i + 1) + ". " + x.tags.getOrDefault("White", "?") + " – " + x.tags.getOrDefault("Black", "?") + " " + x.result();
                }
                Object sel = JOptionPane.showInputDialog(frame, "Partie", "PGN", JOptionPane.PLAIN_MESSAGE, null, names, names[0]);
                if (sel == null) return;
                g = games.get(java.util.Arrays.asList(names).indexOf(sel));
            }
            stopEngines();
            game = g;
            mode = Mode.HUMAN_HUMAN;
            gameOver = !g.result().equals("*");
            overReason = g.tags.getOrDefault("Termination", g.result());
            evals.clear();
            annotations.clear();
            game.goTo(0);
            refresh();
        } catch (Exception e) {
            error(e);
        }
    }

    private void savePgn() {
        JFileChooser fc = new JFileChooser(Theme.PREFS.get("dir", "."));
        fc.setSelectedFile(new File("steinitz-partie.pgn"));
        if (fc.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        try {
            tagOpening();
            Pgn.save(fc.getSelectedFile().toPath(), List.of(game));
            status(Theme.t("msg.loaded") + ": " + fc.getSelectedFile());
        } catch (Exception e) {
            error(e);
        }
    }

    private void copy(String s) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null);
    }

    private void pasteFen() {
        String init = "";
        try { init = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor); } catch (Exception ignored) { }
        String fen = JOptionPane.showInputDialog(frame, "FEN", init == null ? "" : init.trim());
        if (fen == null || fen.isBlank()) return;
        try {
            new Board(fen.trim());
            newGame(Mode.HUMAN_HUMAN, Piece.WHITE, fen);
        } catch (Exception e) {
            error(e);
        }
    }

    private void chooseBook() {
        JFileChooser fc = new JFileChooser(Theme.PREFS.get("dir", "."));
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        try {
            setBook(PolyglotBook.open(fc.getSelectedFile().toPath()));
            Theme.PREFS.put("book", fc.getSelectedFile().getAbsolutePath());
            refresh();
        } catch (Exception e) {
            setBook(null);
            error(e);
        }
    }

    private void chooseSyzygy() {
        JFileChooser fc = new JFileChooser(Theme.PREFS.get("dir", "."));
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        try {
            setSyzygy(Syzygy.open(fc.getSelectedFile().getAbsolutePath()));
            Theme.PREFS.put("syzygy", fc.getSelectedFile().getAbsolutePath());
            refresh();
        } catch (Exception e) {
            error(e);
        }
    }

    private void chooseNet() {
        JFileChooser fc = new JFileChooser(Theme.PREFS.get("dir", "."));
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        setNetworkFromFile(fc.getSelectedFile().toPath());
    }

    private void settingsDialog() {
        Dialogs.SettingsResult r = Dialogs.settings(frame, engine.threads(), Theme.PREFS.getInt("hash", 256),
                Theme.PREFS.getInt("multipv", 3), Theme.PREFS.getInt("probeDepth", 1), Theme.PREFS.getInt("netWeight", 100),
                Theme.PREFS.getBoolean("ponder", true));
        if (r == null) return;
        stopEngines();
        engine.setThreads(r.threads());
        analyzer.setThreads(r.threads());
        engine.setHashMb(r.hash());
        engine.setTbProbeDepth(r.probeDepth());
        analyzer.setTbProbeDepth(r.probeDepth());
        engine.evaluator().setNetworkWeight(r.netWeight());
        Theme.PREFS.putInt("threads", r.threads());
        Theme.PREFS.putInt("hash", r.hash());
        Theme.PREFS.putInt("multipv", r.multipv());
        Theme.PREFS.putInt("probeDepth", r.probeDepth());
        Theme.PREFS.putInt("netWeight", r.netWeight());
        Theme.PREFS.putBoolean("ponder", r.ponder());
        if (analysisMode) startAnalysis();
    }

    private void newGameDialog() {
        Dialogs.NewGame ng = Dialogs.newGame(frame, mode, humanColor, tc, baseMs, incMs, moveMs, depthLimit, nodesLimit, eloWhite, eloBlack);
        if (ng == null) return;
        tc = ng.tc();
        baseMs = ng.baseMs();
        incMs = ng.incMs();
        moveMs = ng.moveMs();
        depthLimit = ng.depth();
        nodesLimit = ng.nodes();
        eloWhite = ng.eloWhite();
        eloBlack = ng.eloBlack();
        if (analysisMode) { analysisMode = false; analysisItem.setSelected(false); }
        endTraining(false);
        newGame(ng.mode(), ng.humanColor(), ng.fen());
    }

    // ------------------------------------------------------------------ Zugliste

    private final class MoveTableModel extends AbstractTableModel {
        private int offset() { return new Board(game.startFen()).side == Piece.BLACK ? 1 : 0; }
        @Override public int getRowCount() { return (game.length() + offset() + 1) / 2; }
        @Override public int getColumnCount() { return 3; }

        int plyAt(int row, int col) {
            if (row < 0 || col < 1) return -1;
            int ply = row * 2 + (col - 1) - offset();
            return ply >= 0 && ply < game.length() ? ply : -1;
        }

        int rowOf(int ply) { return ply < 0 ? -1 : (ply + offset()) / 2; }

        private List<String> sanCache = List.of();
        private int cacheLen = -1;
        private Game cacheGame;

        private List<String> sans() {
            if (cacheGame != game || cacheLen != game.length() || game.length() > 0 && sanCache.size() != game.length()) {
                sanCache = game.sanMoves();
                cacheLen = game.length();
                cacheGame = game;
            }
            return sanCache;
        }

        @Override
        public Object getValueAt(int row, int col) {
            if (col == 0) return (new Board(game.startFen()).fullmove + row) + ".";
            int ply = plyAt(row, col);
            if (ply < 0) return "";
            List<String> s = sans();
            String a = annotations.getOrDefault(ply, "");
            return ply < s.size() ? s.get(ply) + a : "";
        }

        @Override
        public void fireTableDataChanged() {
            cacheLen = -1;
            super.fireTableDataChanged();
        }
    }

    private final class MoveRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
            JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, false, false, row, col);
            int ply = moveModel.plyAt(row, col);
            l.setBorder(new EmptyBorder(0, 8, 0, 4));
            l.setBackground(ply >= 0 && ply == game.cursor() - 1 ? Theme.accent() : Theme.panel());
            l.setForeground(col == 0 ? Theme.muted() : ply >= 0 && ply == game.cursor() - 1 ? Color.BLACK : Theme.text());
            if (ply >= 0 && bookPlies.contains(ply)) l.setFont(l.getFont().deriveFont(Font.ITALIC));
            String a = annotations.get(ply);
            if (a != null && ply != game.cursor() - 1)
                l.setForeground(a.equals("??") ? new Color(0xE0, 0x50, 0x40) : a.equals("?") ? new Color(0xE0, 0x90, 0x40) : new Color(0xD0, 0xC0, 0x50));
            return l;
        }
    }

    /** Uhr-Anzeige je Seite. */
    private static final class ClockLabel extends JComponent {
        private String name = "";
        private long ms = -1;
        private boolean active, white;
        private String sub = "";

        ClockLabel() {
            setPreferredSize(new Dimension(180, 78));
            setMinimumSize(new Dimension(150, 78));
        }

        void setSub(String s) {
            if (!s.equals(sub)) { sub = s; repaint(); }
        }

        void set(String name, long ms, boolean active, boolean white) {
            this.name = name;
            this.ms = ms;
            this.active = active;
            this.white = white;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(active ? (Theme.dark ? new Color(0x33, 0x2A, 0x22) : new Color(0xFF, 0xF4, 0xDC)) : Theme.panel());
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            g.setColor(active ? Theme.accent() : Theme.border());
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            PieceRenderer.draw(g, Piece.make(white ? Piece.WHITE : Piece.BLACK, Piece.KING), 6, 8, 40);
            g.setColor(Theme.muted());
            g.setFont(Theme.font(Font.PLAIN, 11));
            String n = name.length() > 22 ? name.substring(0, 21) + "…" : name;
            g.drawString(n, 52, 20);
            g.setColor(Theme.text());
            g.setFont(Theme.mono(22).deriveFont(Font.BOLD));
            String t;
            if (ms < 0) t = "—";
            else {
                long s = (ms + 999) / 1000;
                t = s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
                if (ms < 20_000) t = String.format(java.util.Locale.ROOT, "%.1f", ms / 1000.0);
                if (ms < 20_000) g.setColor(Theme.AUSTRIA_RED);
            }
            g.drawString(t, 52, 46);
            if (!sub.isEmpty()) {
                g.setFont(Theme.font(Font.BOLD, 11));
                g.setColor(Theme.accent());
                g.drawString(sub, 10, 66);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ Screenshot-Test (nur Entwicklung)

    private void screenshotDemo(String path) {
        String[] moves = {"e2e4", "e7e5", "g1f3", "b8c6", "f1b5", "a7a6", "b5a4", "g8f6"};
        mode = Mode.HUMAN_HUMAN;
        for (String m : moves) game.play(game.board().parseUci(m));
        evals.put(2, 20); evals.put(4, 35); evals.put(6, 28); evals.put(8, 40);
        refresh();
        String demoBook = System.getProperty("steinitz.demoBook");
        if (demoBook != null) {
            try { setBook(PolyglotBook.open(Path.of(demoBook))); } catch (Exception ex) { ex.printStackTrace(); }
        }
        if (System.getProperty("steinitz.demoPlay") != null) {
            tc = Tc.MOVE;
            moveMs = 400;
            newGame(Mode.HUMAN_ENGINE, Piece.WHITE, null);
            onHumanMove(12, 28); // e2e4 wie per Maus
        }
        String demoTb = System.getProperty("steinitz.demoTb");
        if (demoTb != null) {
            try { setSyzygy(Syzygy.open(demoTb)); } catch (Exception ex) { ex.printStackTrace(); }
        }
        String demoTraining = System.getProperty("steinitz.demoTraining");
        if ("opening".equals(demoTraining)) {
            at.steinitz.io.Eco.Line l = at.steinitz.io.Eco.lines().stream()
                    .filter(x -> x.name().equals("Ruy Lopez: Morphy Defense")).findFirst().orElseThrow();
            startOpening(new Dialogs.OpeningChoice(l, Piece.WHITE, false));
            onHumanMove(12, 28);                                    // 1.e4 richtig
            new Timer(900, e -> { onHumanMove(6, 21); ((Timer) e.getSource()).stop(); }).start();  // 2.Sf3 richtig
            new Timer(1900, e -> { onHumanMove(5, 26); ((Timer) e.getSource()).stop(); }).start(); // 3.Lc4? falsch
        } else if (demoTraining != null) {
            at.steinitz.tools.EndgameTrainer.EXERCISES.stream().filter(x -> x.id().equals(demoTraining)).findFirst()
                    .ifPresent(this::startEndgame);
        }
        boolean demoAbout = System.getProperty("steinitz.demoAbout") != null;
        if (demoAbout) SwingUtilities.invokeLater(this::about);
        if (System.getProperty("steinitz.demo3d") != null) { threeDItem.setSelected(true); set3d(true); }
        if (System.getProperty("steinitz.demoAnalysis") != null) { analysisItem.setSelected(true); setAnalysis(true); }
        Timer t = new Timer(Integer.getInteger("steinitz.delay", 2500), (ActionEvent e) -> {
            try {
                BufferedImage img;
                if (demoAbout) {
                    img = new Robot().createScreenCapture(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize()));
                } else {
                    img = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = img.createGraphics();
                    frame.paint(g);
                    g.dispose();
                }
                ImageIO.write(img, "png", new File(path));
            } catch (Exception ex) {
                ex.printStackTrace();
            }
            System.exit(0);
        });
        t.setRepeats(false);
        t.start();
    }
}
