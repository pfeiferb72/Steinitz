package at.steinitz.core;

import static at.steinitz.core.Piece.*;

/** Standard Algebraic Notation (SAN): Erzeugen und Parsen. */
public final class San {
    private San() {}

    public static String toSan(Board b, int m) {
        int from = Move.from(m), to = Move.to(m);
        int pc = b.pieceAt(from);
        int type = type(pc);
        StringBuilder sb = new StringBuilder();
        if (Move.flag(m) == Move.CASTLE) {
            sb.append(to > from ? "O-O" : "O-O-O");
        } else if (type == PAWN) {
            if (b.isCapture(m)) sb.append((char) ('a' + Bits.file(from))).append('x');
            sb.append(Bits.squareName(to));
            if (Move.isPromo(m)) sb.append('=').append("PNBRQK".charAt(Move.promo(m)));
        } else {
            sb.append("PNBRQK".charAt(type));
            int[] buf = new int[256];
            int n = b.generateLegal(buf);
            boolean ambig = false, sameFile = false, sameRank = false;
            for (int i = 0; i < n; i++) {
                int o = buf[i];
                if (o == m || Move.to(o) != to || Move.from(o) == from) continue;
                if (b.pieceAt(Move.from(o)) != pc) continue;
                ambig = true;
                if (Bits.file(Move.from(o)) == Bits.file(from)) sameFile = true;
                if (Bits.rank(Move.from(o)) == Bits.rank(from)) sameRank = true;
            }
            if (ambig) {
                if (!sameFile) sb.append((char) ('a' + Bits.file(from)));
                else if (!sameRank) sb.append((char) ('1' + Bits.rank(from)));
                else sb.append(Bits.squareName(from));
            }
            if (b.isCapture(m)) sb.append('x');
            sb.append(Bits.squareName(to));
        }
        b.makeMove(m);
        if (b.inCheck()) {
            int[] buf = new int[256];
            sb.append(b.generateLegal(buf) == 0 ? '#' : '+');
        }
        b.unmakeMove();
        return sb.toString();
    }

    /** Parst SAN (tolerant gegenüber +, #, !, ?, "0-0", fehlendem "="). Liefert {@link Move#NONE} bei Fehler. */
    public static int parse(Board b, String san) {
        String s = san.trim().replaceAll("[+#!?]+$", "").replace("0-0-0", "O-O-O").replace("0-0", "O-O");
        int[] buf = new int[256];
        int n = b.generateLegal(buf);
        if (s.equals("O-O") || s.equals("O-O-O")) {
            for (int i = 0; i < n; i++) {
                int m = buf[i];
                if (Move.flag(m) == Move.CASTLE && (s.equals("O-O") == (Move.to(m) > Move.from(m)))) return m;
            }
            return Move.NONE;
        }
        // UCI-Notation ebenfalls akzeptieren
        int uci = b.parseUci(s.toLowerCase());
        if (uci != Move.NONE && s.length() >= 4 && Character.isLowerCase(s.charAt(0)) && Character.isDigit(s.charAt(1))
                && Character.isLetter(s.charAt(2))) return uci;
        int promo = 0;
        int eq = s.indexOf('=');
        if (eq >= 0) {
            promo = "PNBRQK".indexOf(Character.toUpperCase(s.charAt(eq + 1)));
            s = s.substring(0, eq);
        } else if (s.length() >= 3 && "NBRQ".indexOf(s.charAt(s.length() - 1)) >= 0 && Character.isDigit(s.charAt(s.length() - 2))) {
            promo = "PNBRQK".indexOf(s.charAt(s.length() - 1));
            s = s.substring(0, s.length() - 1);
        }
        int type = PAWN;
        if (!s.isEmpty() && "NBRQK".indexOf(s.charAt(0)) >= 0) {
            type = "PNBRQK".indexOf(s.charAt(0));
            s = s.substring(1);
        }
        s = s.replace("x", "").replace("-", "");
        if (s.length() < 2) return Move.NONE;
        int to = Bits.parseSquare(s.substring(s.length() - 2));
        if (to < 0) return Move.NONE;
        String dis = s.substring(0, s.length() - 2);
        int match = Move.NONE, count = 0;
        for (int i = 0; i < n; i++) {
            int m = buf[i];
            if (Move.to(m) != to || Move.flag(m) == Move.CASTLE && type != KING) continue;
            int pc = b.pieceAt(Move.from(m));
            if (type(pc) != type || Move.promo(m) != promo) continue;
            int from = Move.from(m);
            boolean ok = true;
            for (char c : dis.toCharArray()) {
                if (c >= 'a' && c <= 'h' && Bits.file(from) != c - 'a') ok = false;
                if (c >= '1' && c <= '8' && Bits.rank(from) != c - '1') ok = false;
            }
            if (ok) { match = m; count++; }
        }
        return count == 1 ? match : Move.NONE;
    }
}
