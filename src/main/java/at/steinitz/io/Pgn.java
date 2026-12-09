package at.steinitz.io;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.San;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * PGN lesen und schreiben (Export Format nach PGN-Standard: Seven Tag Roster, SAN, 80 Zeichen pro Zeile).
 * Der Parser ist tolerant: Kommentare, NAGs und Varianten werden erkannt; Varianten werden übersprungen.
 */
public final class Pgn {
    private Pgn() {}

    public static String write(Game g) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : g.tags.entrySet())
            sb.append('[').append(e.getKey()).append(" \"").append(escape(e.getValue())).append("\"]\n");
        sb.append('\n');
        StringBuilder line = new StringBuilder();
        Board b = new Board(g.startFen());
        List<Integer> moves = g.moves();
        for (int i = 0; i < moves.size(); i++) {
            int m = moves.get(i);
            StringBuilder tok = new StringBuilder();
            if (b.side == 0) tok.append(b.fullmove).append(". ");
            else if (i == 0) tok.append(b.fullmove).append("... ");
            tok.append(San.toSan(b, m));
            appendToken(sb, line, tok.toString());
            String c = g.comment(i);
            if (c != null && !c.isBlank()) appendToken(sb, line, "{" + c.replace("}", ")") + "}");
            b.makeMove(m);
        }
        appendToken(sb, line, g.result());
        sb.append(line).append("\n\n");
        return sb.toString();
    }

    private static void appendToken(StringBuilder out, StringBuilder line, String tok) {
        if (line.length() > 0 && line.length() + 1 + tok.length() > 79) {
            out.append(line).append('\n');
            line.setLength(0);
        }
        if (line.length() > 0) line.append(' ');
        line.append(tok);
    }

    private static String escape(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }

    public static void save(Path p, List<Game> games) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Game g : games) sb.append(write(g));
        Files.writeString(p, sb.toString(), StandardCharsets.UTF_8);
    }

    public static void append(Path p, Game g) throws IOException {
        Files.writeString(p, write(g), StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }

    public static List<Game> load(Path p) throws IOException {
        byte[] raw = Files.readAllBytes(p);
        String text = new String(raw, StandardCharsets.UTF_8);
        if (text.indexOf('�') >= 0) text = new String(raw, StandardCharsets.ISO_8859_1);
        return parse(text);
    }

    /** Parst alle Partien; fehlerhafte Partien werden mit einer {@link PgnException} gemeldet. */
    public static List<Game> parse(String text) {
        List<Game> games = new ArrayList<>();
        int i = 0, n = text.length();
        if (n > 0 && text.charAt(0) == '﻿') i = 1;
        while (i < n) {
            // Tags
            Game g = new Game();
            g.tags.clear();
            boolean any = false;
            while (i < n) {
                char c = text.charAt(i);
                if (Character.isWhitespace(c)) { i++; continue; }
                if (c == '%' && (i == 0 || text.charAt(i - 1) == '\n')) { i = skipLine(text, i); continue; }
                if (c != '[') break;
                int end = text.indexOf(']', i);
                if (end < 0) throw new PgnException("Tag nicht geschlossen bei Position " + i);
                String tag = text.substring(i + 1, end).trim();
                int sp = tag.indexOf(' ');
                if (sp > 0) {
                    String key = tag.substring(0, sp);
                    String val = tag.substring(sp + 1).trim();
                    if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2) val = val.substring(1, val.length() - 1);
                    g.tags.put(key, val.replace("\\\"", "\"").replace("\\\\", "\\"));
                }
                any = true;
                i = end + 1;
            }
            if (i >= n && !any) break;
            String fen = g.tags.get("FEN");
            Map<String, String> saved = new java.util.LinkedHashMap<>(g.tags);
            if (fen != null) g.setStartFen(fen);
            g.tags.clear();
            g.tags.putAll(saved);
            Board b = new Board(g.startFen());
            int depth = 0;
            String result = g.tags.getOrDefault("Result", "*");
            boolean ended = false;
            while (i < n && !ended) {
                char c = text.charAt(i);
                if (Character.isWhitespace(c)) { i++; continue; }
                if (c == '{') {
                    int end = text.indexOf('}', i);
                    if (end < 0) end = n - 1;
                    if (depth == 0 && g.length() > 0) g.setComment(g.length() - 1, text.substring(i + 1, end).trim().replaceAll("\\s+", " "));
                    i = end + 1;
                    continue;
                }
                if (c == ';') { i = skipLine(text, i); continue; }
                if (c == '(') { depth++; i++; continue; }
                if (c == ')') { depth = Math.max(0, depth - 1); i++; continue; }
                if (c == '[' && depth == 0) break; // nächste Partie ohne Ergebnis
                int j = i;
                while (j < n && !Character.isWhitespace(text.charAt(j)) && "{}();[".indexOf(text.charAt(j)) < 0) j++;
                String tok = text.substring(i, j);
                i = j;
                if (depth > 0 || tok.startsWith("$")) continue;
                if (tok.equals("1-0") || tok.equals("0-1") || tok.equals("1/2-1/2") || tok.equals("*")) {
                    result = tok;
                    ended = true;
                    continue;
                }
                String mv = tok.replaceFirst("^\\d+\\.+", "");
                if (mv.isEmpty() || mv.matches("\\d+\\.*")) continue;
                int m = San.parse(b, mv);
                if (m == Move.NONE)
                    throw new PgnException("Ungültiger Zug '" + tok + "' in Partie " + (games.size() + 1) + " (" + b.fen() + ")");
                g.play(m);
                b.makeMove(m);
            }
            g.setResult(result);
            g.goTo(g.length());
            games.add(g);
        }
        return games;
    }

    private static int skipLine(String t, int i) {
        int e = t.indexOf('\n', i);
        return e < 0 ? t.length() : e + 1;
    }

    public static final class PgnException extends RuntimeException {
        public PgnException(String msg) { super(msg); }
    }
}
