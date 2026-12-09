package at.steinitz.io;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.San;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Eröffnungsklassifikation nach ECO (Encyclopaedia of Chess Openings) mit Namen.
 * Datenbasis: lichess-org/chess-openings (CC0 1.0), ca. 3 400 benannte Stellungen, als Ressource eingebettet.
 * Erkannt wird über den Zobrist-Schlüssel der Stellung – Zugumstellungen werden daher richtig zugeordnet.
 * Gesucht wird die zuletzt erreichte benannte Stellung der Partie (rückwärts durch die Stellungshistorie).
 */
public final class Eco {
    /** Ein Eintrag: ECO-Code, englischer Name, Anzahl Halbzüge der Referenzfolge. */
    public record Entry(String eco, String name, int plies) {
        /** Name in der gewünschten Sprache ("de" übersetzt die Eröffnungsfamilie, Varianten bleiben englisch). */
        public String name(String lang) { return "de".equals(lang) ? germanName(name) : name; }

        public String label(String lang) { return eco + " · " + name(lang); }
    }

    /** Eine benannte Zugfolge der ECO-Liste (für das Eröffnungstraining). */
    public record Line(String eco, String name, int[] moves) {
        public String label(String lang) { return eco + " · " + ("de".equals(lang) ? germanName(name) : name); }
    }

    private static volatile Map<Long, Entry> table;
    private static volatile java.util.List<Line> lines;

    private Eco() {}

    /** Lädt die Tabelle (einmalig, thread-sicher). */
    public static Map<Long, Entry> table() {
        Map<Long, Entry> t = table;
        if (t == null) {
            synchronized (Eco.class) {
                if (table == null) load();
                t = table;
            }
        }
        return t;
    }

    /** Alle benannten Zugfolgen in Dateireihenfolge (A00 … E99). */
    public static java.util.List<Line> lines() {
        table();
        return lines;
    }

    private static void load() {
        Map<Long, Entry> map = new HashMap<>(8192);
        java.util.List<Line> all = new java.util.ArrayList<>(4096);
        try (InputStream in = Eco.class.getResourceAsStream("/at/steinitz/io/openings.tsv")) {
            if (in == null) {
                lines = java.util.List.of();
                table = map;
                return;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#") || line.startsWith("eco\t")) continue;
                String[] p = line.split("\t");
                if (p.length < 3) continue;
                Board b = new Board();
                int plies = 0;
                boolean ok = true;
                java.util.List<Integer> mv = new java.util.ArrayList<>();
                for (String tok : p[2].trim().split("\\s+")) {
                    if (tok.matches("\\d+\\.+")) continue;
                    int m = San.parse(b, tok);
                    if (m == Move.NONE) { ok = false; break; }
                    b.makeMove(m);
                    mv.add(m);
                    plies++;
                }
                if (!ok) continue;
                all.add(new Line(p[0], p[1], mv.stream().mapToInt(Integer::intValue).toArray()));
                Entry e = new Entry(p[0], p[1], plies);
                Entry old = map.get(b.hash);
                // bei mehreren Namen für dieselbe Stellung den spezifischeren (längeren) behalten
                if (old == null || e.name().length() > old.name().length()) map.put(b.hash, e);
            }
        } catch (IOException e) {
            System.err.println("Eröffnungsnamen konnten nicht geladen werden: " + e.getMessage());
        }
        lines = java.util.List.copyOf(all);
        table = map;
    }

    /** Zuletzt erreichte benannte Stellung der Partie bis zur aktuellen Stellung von {@code b} (inkl. Historie). */
    public static Entry classify(Board b) {
        Map<Long, Entry> t = table();
        if (t.isEmpty()) return null;
        Entry e = t.get(b.hash);
        if (e != null) return e;
        for (int i = b.historyPly() - 1; i >= 0; i--) {
            e = t.get(b.hashAt(i));
            if (e != null) return e;
        }
        return null;
    }

    // ------------------------------------------------------------------ Deutsche Namen der Eröffnungsfamilien

    private static final Map<String, String> DE = new LinkedHashMap<>();

    static {
        String[][] t = {
                {"Queen's Gambit Declined", "Abgelehntes Damengambit"}, {"Queen's Gambit Accepted", "Angenommenes Damengambit"},
                {"Queen's Gambit", "Damengambit"}, {"King's Gambit Accepted", "Angenommenes Königsgambit"},
                {"King's Gambit Declined", "Abgelehntes Königsgambit"}, {"King's Gambit", "Königsgambit"},
                {"Sicilian Defense", "Sizilianische Verteidigung"}, {"Ruy Lopez", "Spanische Partie"},
                {"French Defense", "Französische Verteidigung"}, {"Italian Game", "Italienische Partie"},
                {"English Opening", "Englische Eröffnung"}, {"King's Indian Defense", "Königsindische Verteidigung"},
                {"King's Indian Attack", "Königsindischer Angriff"}, {"Caro-Kann Defense", "Caro-Kann-Verteidigung"},
                {"Nimzo-Indian Defense", "Nimzoindische Verteidigung"}, {"Queen's Pawn Game", "Damenbauernspiel"},
                {"Semi-Slav Defense", "Halbslawische Verteidigung"}, {"Slav Defense", "Slawische Verteidigung"},
                {"Dutch Defense", "Holländische Verteidigung"}, {"Benoni Defense", "Benoni-Verteidigung"},
                {"Neo-Grünfeld Defense", "Neo-Grünfeld-Verteidigung"}, {"Grünfeld Defense", "Grünfeld-Indische Verteidigung"},
                {"Queen's Indian Defense", "Damenindische Verteidigung"}, {"Bogo-Indian Defense", "Bogoljubow-Indische Verteidigung"},
                {"Old Indian Defense", "Altindische Verteidigung"}, {"Indian Defense", "Indische Verteidigung"},
                {"Alekhine Defense", "Aljechin-Verteidigung"}, {"Scotch Game", "Schottische Partie"},
                {"Petrov's Defense", "Russische Verteidigung (Petrow)"}, {"Four Knights Game", "Vierspringerspiel"},
                {"Three Knights Opening", "Dreispringerspiel"}, {"Two Knights Defense", "Zweispringerspiel im Nachzuge"},
                {"Zukertort Opening", "Zukertort-Eröffnung"}, {"Scandinavian Defense", "Skandinavische Verteidigung"},
                {"Philidor Defense", "Philidor-Verteidigung"}, {"Réti Opening", "Réti-Eröffnung"},
                {"Nimzowitsch Defense", "Nimzowitsch-Verteidigung"}, {"Vienna Gambit", "Wiener Gambit"}, {"Vienna Game", "Wiener Partie"},
                {"Bishop's Opening", "Läuferspiel"}, {"Modern Defense", "Moderne Verteidigung"},
                {"King's Pawn Game", "Königsbauernspiel"}, {"Catalan Opening", "Katalanische Eröffnung"},
                {"Pirc Defense", "Pirc-Verteidigung"}, {"Bird Opening", "Bird-Eröffnung"},
                {"Tarrasch Defense", "Tarrasch-Verteidigung"}, {"Polish Opening", "Polnische Eröffnung"},
                {"Blackmar-Diemer Gambit Accepted", "Angenommenes Blackmar-Diemer-Gambit"},
                {"Blackmar-Diemer Gambit Declined", "Abgelehntes Blackmar-Diemer-Gambit"}, {"Blackmar-Diemer Gambit", "Blackmar-Diemer-Gambit"},
                {"Hungarian Opening", "Ungarische Eröffnung"}, {"Grob Opening", "Grob-Eröffnung"},
                {"Nimzo-Larsen Attack", "Nimzowitsch-Larsen-Angriff"}, {"Center Game", "Mittelgambit"},
                {"Latvian Gambit Accepted", "Angenommenes Lettisches Gambit"}, {"Latvian Gambit", "Lettisches Gambit"},
                {"Ponziani Opening", "Ponziani-Eröffnung"}, {"Trompowsky Attack", "Trompowsky-Angriff"},
                {"Benko Gambit Accepted", "Angenommenes Wolga-Gambit"}, {"Benko Gambit", "Wolga-Gambit (Benko)"},
                {"Englund Gambit", "Englund-Gambit"}, {"Richter-Veresov Attack", "Richter-Weressow-Angriff"},
                {"Owen Defense", "Owen-Verteidigung"}, {"London System", "Londoner System"}, {"Colle System", "Colle-System"},
                {"Torre Attack", "Torre-Angriff"}, {"Danish Gambit", "Nordisches Gambit"}, {"Evans Gambit", "Evans-Gambit"},
                {"Budapest Defense", "Budapester Gambit"}, {"Elephant Gambit", "Elefantengambit"},
                {"Van Geet Opening", "Van-Geet-Eröffnung (Dunst)"}, {"Rat Defense", "Ratten-Verteidigung"},
                {"Pterodactyl Defense", "Pterodaktylus-Verteidigung"}, {"Kádas Opening", "Kádas-Eröffnung"},
                {"Amar Opening", "Amar-Eröffnung"}, {"Saragossa Opening", "Saragossa-Eröffnung"},
                {"Mieses Opening", "Mieses-Eröffnung"}, {"Van't Kruijs Opening", "Van't-Kruijs-Eröffnung"},
                {"Anderssen's Opening", "Anderssen-Eröffnung"}, {"Clemenz Opening", "Clemenz-Eröffnung"},
                {"Ware Opening", "Ware-Eröffnung"}, {"Durkin Opening", "Durkin-Eröffnung"}, {"Barnes Opening", "Barnes-Eröffnung"},
                {"Sodium Attack", "Natrium-Angriff"}, {"Portuguese Opening", "Portugiesische Eröffnung"},
                {"Greco Defense", "Greco-Verteidigung"}, {"Gunderam Defense", "Gunderam-Verteidigung"},
                {"Lion Defense", "Löwen-Verteidigung"}, {"Robatsch Defense", "Robatsch-Verteidigung"},
                {"St. George Defense", "St.-Georgs-Verteidigung"}, {"Borg Defense", "Borg-Verteidigung"},
                {"Czech Defense", "Tschechische Verteidigung"}, {"Russian Game", "Russische Partie"},
                {"Semi-Italian Opening", "Halbitalienische Eröffnung"}, {"Giuoco Piano", "Giuoco Piano"},
        };
        for (String[] e : t) DE.put(e[0], e[1]);
    }

    static String germanName(String name) {
        for (Map.Entry<String, String> e : DE.entrySet()) {
            if (name.startsWith(e.getKey())) return e.getValue() + name.substring(e.getKey().length());
        }
        return name;
    }
}
