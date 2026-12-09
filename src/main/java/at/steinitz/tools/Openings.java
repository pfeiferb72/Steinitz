package at.steinitz.tools;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.San;

import java.util.ArrayList;
import java.util.List;

/** Ausgewogene Eröffnungsanfänge für Engine-Matches (jede Eröffnung wird mit vertauschten Farben gespielt). */
public final class Openings {
    private Openings() {}

    public static final String[] LINES = {
            "e4 e5 Nf3 Nc6 Bb5 a6", "e4 e5 Nf3 Nc6 Bc4 Bc5", "e4 e5 Nf3 Nf6", "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6",
            "e4 c5 Nf3 Nc6", "e4 c5 Nf3 e6", "e4 c5 c3", "e4 e6 d4 d5 Nc3", "e4 e6 d4 d5 e5 c5",
            "e4 c6 d4 d5 Nc3 dxe4 Nxe4", "e4 c6 d4 d5 e5", "e4 d5 exd5 Qxd5 Nc3 Qa5", "e4 d6 d4 Nf6 Nc3 g6",
            "e4 g6 d4 Bg7", "e4 Nf6 e5 Nd5", "d4 d5 c4 e6 Nc3 Nf6", "d4 d5 c4 c6 Nf3 Nf6", "d4 d5 c4 dxc4 Nf3 Nf6",
            "d4 Nf6 c4 g6 Nc3 Bg7 e4 d6", "d4 Nf6 c4 e6 Nc3 Bb4", "d4 Nf6 c4 e6 Nf3 b6", "d4 Nf6 c4 c5 d5 b5",
            "d4 Nf6 c4 g6 Nc3 d5", "d4 f5", "d4 d5 Nf3 Nf6 Bf4", "d4 Nf6 Bg5", "c4 e5 Nc3 Nf6", "c4 c5 Nf3 Nc6",
            "c4 Nf6 Nc3 e6", "Nf3 d5 g3 Nf6 Bg2", "Nf3 Nf6 c4 g6", "e4 e5 Nf3 Nc6 d4 exd4 Nxd4", "e4 e5 Nc3 Nf6",
            "e4 e5 f4 exf4", "e4 c5 Nc3 Nc6 g3", "d4 e6 c4 Bb4+", "e4 e5 Nf3 d6", "g3 d5 Bg2", "b3 e5 Bb2",
            "e4 c5 Nf3 d6 Bb5+",
    };

    /** Liefert die Eröffnungen als Zuglisten (validiert). */
    public static List<int[]> all() {
        List<int[]> res = new ArrayList<>();
        for (String line : LINES) res.add(parse(line));
        return res;
    }

    public static int[] parse(String sanLine) {
        Board b = new Board();
        String[] t = sanLine.trim().split("\\s+");
        int[] moves = new int[t.length];
        for (int i = 0; i < t.length; i++) {
            int m = San.parse(b, t[i]);
            if (m == Move.NONE) throw new IllegalArgumentException("Ungültige Eröffnung: " + sanLine + " bei " + t[i]);
            moves[i] = m;
            b.makeMove(m);
        }
        return moves;
    }
}
