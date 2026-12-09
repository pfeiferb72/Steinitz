package at.steinitz.book;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.Piece;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Polyglot-Eröffnungsbuch (.bin): 16-Byte-Einträge (key u64, move u16, weight u16, learn u32), nach key sortiert.
 * Wird memory-mapped gelesen; Suche per binärer Suche. Thread-sicher (nur absolute Lesezugriffe).
 */
public final class PolyglotBook {
    public record Entry(int move, int weight) { }

    private final ByteBuffer data;
    private final long count;
    private final Path path;

    private PolyglotBook(Path path, ByteBuffer data) {
        this.path = path;
        this.data = data;
        this.count = data.capacity() / 16;
    }

    /** Öffnet eine Buchdatei; wirft {@link IOException} mit Klartext bei Fehlern. */
    public static PolyglotBook open(Path path) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r"); FileChannel ch = raf.getChannel()) {
            long size = ch.size();
            if (size % 16 != 0) throw new IOException("Buchdatei ist kein gültiges Polyglot-Format (Größe nicht durch 16 teilbar): " + path);
            if (size > Integer.MAX_VALUE) throw new IOException("Buchdatei größer als 2 GB wird nicht unterstützt: " + path);
            MappedByteBuffer buf = ch.map(FileChannel.MapMode.READ_ONLY, 0, size);
            PolyglotBook b = new PolyglotBook(path, buf);
            b.validateSorted();
            return b;
        }
    }

    private void validateSorted() throws IOException {
        long step = Math.max(1, count / 1000);
        long prev = Long.MIN_VALUE;
        boolean first = true;
        for (long i = 0; i < count; i += step) {
            long k = key(i);
            if (!first && Long.compareUnsigned(k, prev) < 0)
                throw new IOException("Buchdatei ist nicht nach Schlüsseln sortiert (beschädigt?): " + path);
            prev = k;
            first = false;
        }
    }

    public Path path() { return path; }
    public long size() { return count; }

    private long key(long i) { return data.getLong((int) (i * 16)); }

    /** Alle Buchzüge für die Stellung (legal geprüft). */
    public List<Entry> lookup(Board b) {
        List<Entry> res = new ArrayList<>();
        long key = b.hash;
        long lo = 0, hi = count;
        while (lo < hi) {
            long mid = (lo + hi) >>> 1;
            if (Long.compareUnsigned(key(mid), key) < 0) lo = mid + 1; else hi = mid;
        }
        int[] legal = b.legalMoves();
        for (long i = lo; i < count && key(i) == key; i++) {
            int off = (int) (i * 16);
            int raw = data.getShort(off + 8) & 0xFFFF;
            int weight = data.getShort(off + 10) & 0xFFFF;
            int m = decode(b, raw, legal);
            if (m != Move.NONE) res.add(new Entry(m, weight));
        }
        return res;
    }

    /** Gewichtete Zufallsauswahl; {@link Move#NONE}, wenn die Stellung nicht im Buch ist. */
    public int pick(Board b, Random rnd) {
        List<Entry> es = lookup(b);
        long total = 0;
        for (Entry e : es) total += e.weight;
        if (es.isEmpty()) return Move.NONE;
        if (total == 0) return es.get(0).move;
        long r = (long) (rnd.nextDouble() * total);
        for (Entry e : es) {
            r -= e.weight;
            if (r < 0) return e.move;
        }
        return es.get(es.size() - 1).move;
    }

    /** Polyglot-Zug → interner Zug. Rochade ist in Polyglot als "König schlägt Turm" kodiert. */
    static int decode(Board b, int raw, int[] legal) {
        int toF = raw & 7, toR = (raw >>> 3) & 7, fromF = (raw >>> 6) & 7, fromR = (raw >>> 9) & 7;
        int promo = (raw >>> 12) & 7; // 1=N,2=B,3=R,4=Q
        int from = fromR * 8 + fromF, to = toR * 8 + toF;
        int pc = b.pieceAt(from);
        if (pc != Piece.NONE && Piece.type(pc) == Piece.KING) {
            if (from == 4 && to == 7) to = 6;
            else if (from == 4 && to == 0) to = 2;
            else if (from == 60 && to == 63) to = 62;
            else if (from == 60 && to == 56) to = 58;
        }
        for (int m : legal) {
            if (Move.from(m) == from && Move.to(m) == to && Move.promo(m) == promo) return m;
        }
        return Move.NONE;
    }

    @Override
    public String toString() { return path + " (" + count + " Einträge)"; }
}
