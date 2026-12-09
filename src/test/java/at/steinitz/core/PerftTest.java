package at.steinitz.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Perft-Regressionstests: 21 Stellungen, Referenzwerte aus dem Chess Programming Wiki bzw. python-chess. */
class PerftTest {
    static final String[][] CASES = {
            {Board.START_FEN, "1", "20"}, {Board.START_FEN, "2", "400"}, {Board.START_FEN, "3", "8902"},
            {Board.START_FEN, "4", "197281"}, {Board.START_FEN, "5", "4865609"},
            {"r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", "4", "4085603"},
            {"8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", "6", "11030083"},
            {"r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", "5", "15833292"},
            {"r2q1rk1/pP1p2pp/Q4n2/bbp1p3/Np6/1B3NBn/pPPP1PPP/R3K2R b KQ - 0 1", "4", "422333"},
            {"rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", "4", "2103487"},
            {"r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10", "4", "3894594"},
            {"rn1q1b1r/2pb1k1p/1p2p3/p4nP1/P1PpP3/NP3K2/3P3P/1RBQ1BNR w - - 0 18", "3", "28417"},
            {"rnbqkbr1/pppp1ppp/4p3/6P1/8/2N2N2/PPPQPP1P/R1B1KB1R w KQq - 0 6", "3", "28457"},
            {"r1bk3r/pp1n1nb1/2p1p3/3pPp1p/6q1/1P4Q1/P1PPN1PP/R1B1KBNR b - - 1 20", "3", "49069"},
            {"1nbqkbnr/r1pp4/p4p2/1p2p1pp/NP6/3PPP1N/P1P2KPP/R1B1QB1R b - - 0 12", "3", "20973"},
            {"b2qkbnr/p1ppppp1/1p6/7P/1nP5/7N/PP1PPP1P/RNBQ1K1R w k - 4 8", "3", "18397"},
            {"rnb1k1n1/pppp1ppr/7p/2b1p3/N1P1P2q/1Q3N2/PP1P1PPP/R1B1KB1R w KQq - 3 7", "3", "35435"},
            {"1rbqkbnr/pppnp1p1/3p1p2/3N3p/4P3/P6P/1PPP1PP1/R1BQKBNR w KQk - 1 6", "3", "23858"},
            {"rn2k1nr/pb6/4q1p1/1pPp1pBp/1P1Q3P/5N2/3NPPPR/R3KB2 w Q d6 0 19", "3", "53498"},
            {"rnq1kbn1/ppp1pppr/8/3p3p/P3P3/3P3b/1PPQNPPP/1RB1KBNR b Kq - 2 9", "3", "33273"},
            {"rnbqk1nr/p1pp1p1p/1p4pb/4p3/8/P2P2P1/1PP1PP1P/RNBQKBNR b KQkq - 0 5", "3", "22973"},
            {"r1bqk2r/p1p1bppp/np2p3/3p4/2PP1Pn1/4PN2/PP4PP/RNB1KB1R w KQkq - 2 8", "3", "25703"},
            {"1rbqk1nr/ppp1ppbp/2np2p1/8/4P2P/2NK4/PPPP1PP1/R1BQ1BNR w k - 0 6", "3", "28057"},
            {"rnnqk3/2p2pb1/3p3r/pp6/PPbP1p1P/4P3/2PN2P1/R1B1K1R1 b Qq - 0 15", "3", "45857"},
            {"1nb1qb1r/rp4pp/3p1k2/2p1pPN1/pPP1B3/5Q2/P2P2PR/RNB1K3 b Q - 0 18", "3", "37125"},
    };

    @Test
    void perftSuite() {
        for (String[] c : CASES) {
            Board b = new Board(c[0]);
            String before = b.fen();
            assertEquals(Long.parseLong(c[2]), Perft.perft(b, Integer.parseInt(c[1])), c[0] + " Tiefe " + c[1]);
            assertEquals(before, b.fen(), "Make/Unmake muss die Stellung wiederherstellen");
        }
    }

    @Test
    void perft6StartPosition() {
        assertEquals(119_060_324L, Perft.perft(new Board(), 6));
    }
}
