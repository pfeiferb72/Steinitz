package at.steinitz.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Regeltests: Rochaderechte, en passant, Umwandlung, Remisregeln, SAN, FEN, Polyglot-Zobrist. */
class RulesTest {

    @Test
    void castlingRightsLostAfterRookMove() {
        Board b = new Board("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1");
        b.makeMove(b.parseUci("h1h2"));
        assertEquals("Qkq", b.fen().split(" ")[2]);
        b.makeMove(b.parseUci("a8b8"));
        assertEquals("Qk", b.fen().split(" ")[2]);
    }

    @Test
    void cannotCastleThroughCheck() {
        Board b = new Board("4k3/8/8/8/8/8/5r2/R3K2R w KQ - 0 1");
        assertEquals(Move.NONE, b.parseUci("e1g1"), "f1 wird vom Turm auf f2 angegriffen");
        assertNotEquals(Move.NONE, b.parseUci("e1c1"));
    }

    @Test
    void castlingMovesRook() {
        Board b = new Board("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1");
        b.makeMove(b.parseUci("e1g1"));
        assertEquals(Piece.make(Piece.WHITE, Piece.ROOK), b.pieceAt(5));
        b.unmakeMove();
        assertEquals("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", b.fen());
    }

    @Test
    void enPassantCaptureAndPin() {
        Board b = new Board("8/8/8/8/k2Pp2Q/8/8/3K4 b - d3 0 1");
        assertEquals(Move.NONE, b.parseUci("e4d3"), "e.p. würde den König entblößen");
        Board c = new Board("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1");
        int ep = c.parseUci("e5d6");
        assertEquals(Move.EN_PASSANT, Move.flag(ep));
        c.makeMove(ep);
        assertEquals(Piece.NONE, c.pieceAt(Bits.parseSquare("d5")));
    }

    @Test
    void promotions() {
        Board b = new Board("8/P6k/8/8/8/8/8/K7 w - - 0 1");
        int n = 0;
        for (int m : b.legalMoves()) if (Move.isPromo(m)) n++;
        assertEquals(4, n);
        b.makeMove(San.parse(b, "a8=N"));
        assertEquals(Piece.make(Piece.WHITE, Piece.KNIGHT), b.pieceAt(56));
    }

    @Test
    void drawRules() {
        assertTrue(new Board("8/8/4k3/8/8/3K4/8/8 w - - 0 1").isInsufficientMaterial());
        assertTrue(new Board("8/8/4k3/8/8/3KB3/8/8 w - - 0 1").isInsufficientMaterial());
        assertTrue(new Board("8/8/4kb2/8/8/3KB3/8/8 w - - 0 1").isInsufficientMaterial(), "gleichfarbige Läufer");
        assertFalse(new Board("8/8/4k1b1/8/8/3KB3/8/8 w - - 0 1").isInsufficientMaterial(), "ungleichfarbige Läufer");
        assertFalse(new Board("8/8/4k3/8/8/3KNN2/8/8 w - - 0 1").isInsufficientMaterial());
        assertEquals(GameStatus.FIFTY_MOVES, GameStatus.of(new Board("8/8/4k3/8/8/3KR3/8/8 w - - 100 80")));
        Board r = new Board();
        for (int i = 0; i < 2; i++) for (String m : new String[]{"g1f3", "g8f6", "f3g1", "f6g8"}) r.makeMove(r.parseUci(m));
        assertEquals(GameStatus.THREEFOLD, GameStatus.of(r));
        assertEquals(GameStatus.STALEMATE, GameStatus.of(new Board("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")));
        assertEquals(GameStatus.WHITE_MATES, GameStatus.of(new Board("7k/6Q1/6K1/8/8/8/8/8 b - - 0 1")));
    }

    @Test
    void sanRoundTripAndDisambiguation() {
        Board b = new Board("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1");
        assertEquals("O-O", San.toSan(b, b.parseUci("e1g1")));
        Board d = new Board("4k3/8/8/8/8/8/8/R4RK1 w - - 0 1");
        assertEquals("Rad1", San.toSan(d, d.parseUci("a1d1")));
        Board m = new Board("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1");
        assertEquals("Rd8#", San.toSan(m, m.parseUci("d1d8")));
        assertEquals(m.parseUci("d1d8"), San.parse(m, "Rd8#"));
        assertEquals(m.parseUci("d1d8"), San.parse(m, "d1d8"));
    }

    @Test
    void fenRoundTripAndValidation() {
        String fen = "r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4";
        assertEquals(fen, new Board(fen).fen());
        assertThrows(IllegalArgumentException.class, () -> new Board("8/8/8/8/8/8/8/8 w - - 0 1"));
        assertThrows(IllegalArgumentException.class, () -> new Board("kein fen"));
    }

    @Test
    void polyglotZobristVectors() {
        // Testvektoren aus der Polyglot-Formatbeschreibung
        Board b = new Board();
        assertEquals(0x463b96181691fc9cL, b.hash);
        String[] moves = {"e2e4", "d7d5", "e4e5", "f7f5", "e1e2", "e8f7"};
        long[] keys = {0x823c9b50fd114196L, 0x0756b94461c50fb0L, 0x662fafb965db29d4L, 0x22a48b5a8e47ff78L,
                0x652a607ca3f242c1L, 0x00fdd303c946bdd9L};
        for (int i = 0; i < moves.length; i++) {
            b.makeMove(b.parseUci(moves[i]));
            assertEquals(keys[i], b.hash, moves[i]);
            assertEquals(b.computeHash(), b.hash);
        }
    }
}
