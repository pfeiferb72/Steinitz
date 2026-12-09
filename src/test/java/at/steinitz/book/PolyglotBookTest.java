package at.steinitz.book;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import org.junit.jupiter.api.Test;

import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Polyglot-Buch: Lesen, gewichtete Auswahl, Rochade-Kodierung, Fehlerbehandlung defekter Dateien. */
class PolyglotBookTest {

    /** Polyglot-Zugkodierung: Zielfeld in Bits 0-5, Startfeld in Bits 6-11. */
    private static int raw(String uci) {
        int from = at.steinitz.core.Bits.parseSquare(uci.substring(0, 2));
        int to = at.steinitz.core.Bits.parseSquare(uci.substring(2, 4));
        return to | (from << 6);
    }

    private static Path writeBook(long[][] entries) throws IOException {
        Path p = Files.createTempFile("steinitz", ".bin");
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(p.toFile()))) {
            for (long[] e : entries) {
                out.writeLong(e[0]);
                out.writeShort((int) e[1]);
                out.writeShort((int) e[2]);
                out.writeInt(0);
            }
        }
        return p;
    }

    @Test
    void lookupAndWeightedPick() throws IOException {
        long start = new Board().hash;
        Path p = writeBook(new long[][]{{start, raw("e2e4"), 90}, {start, raw("d2d4"), 10}});
        PolyglotBook book = PolyglotBook.open(p);
        List<PolyglotBook.Entry> es = book.lookup(new Board());
        assertEquals(2, es.size());
        Random r = new Random(1);
        int e4 = 0;
        for (int i = 0; i < 1000; i++) if (Move.uci(book.pick(new Board(), r)).equals("e2e4")) e4++;
        assertTrue(e4 > 820 && e4 < 970, "Gewichtung ~90 %: " + e4);
        Board other = new Board();
        other.makeMove(other.parseUci("a2a3"));
        assertEquals(Move.NONE, book.pick(other, r));
    }

    @Test
    void castlingIsKingTakesRook() throws IOException {
        Board b = new Board("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1");
        Path p = writeBook(new long[][]{{b.hash, raw("e1h1"), 1}});
        int m = PolyglotBook.open(p).pick(b, new Random(0));
        assertEquals("e1g1", Move.uci(m));
    }

    @Test
    void corruptFilesGiveClearErrors() throws IOException {
        Path odd = Files.createTempFile("steinitz", ".bin");
        Files.write(odd, new byte[17]);
        IOException e = assertThrows(IOException.class, () -> PolyglotBook.open(odd));
        assertTrue(e.getMessage().contains("Polyglot"));
        assertThrows(IOException.class, () -> PolyglotBook.open(Path.of("/gibt/es/nicht.bin")));
    }
}
