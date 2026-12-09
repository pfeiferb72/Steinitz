package at.steinitz.search;

/**
 * Lock-freie, thread-sichere Transpositionstabelle (Hyatt-XOR-Verfahren):
 * pro Eintrag zwei {@code long}: {@code key ^ data} und {@code data}. Ein zerrissener
 * Schreibzugriff fällt bei der Prüfung {@code (k ^ d) == key} auf und wird ignoriert.
 * Segmentiert, damit Größen bis 64 GB möglich sind (Java-Arrays sind auf 2^31 Elemente begrenzt).
 * Cluster aus 2 Einträgen; Ersetzung nach Tiefe und Alter.
 */
public final class TranspositionTable {
    public static final int BOUND_NONE = 0, BOUND_UPPER = 1, BOUND_LOWER = 2, BOUND_EXACT = 3;
    private static final int SEG_BITS = 24; // 16 Mio. Einträge pro Segment
    private static final int SEG_SIZE = 1 << SEG_BITS;

    private long[][] keys;
    private long[][] datas;
    private long entries;     // Gesamtzahl (gerade)
    private long clusterCount;
    private volatile int age;

    public TranspositionTable(int megabytes) { resize(megabytes); }

    public synchronized void resize(long megabytes) {
        megabytes = Math.max(1, megabytes);
        long n = megabytes * 1024L * 1024L / 16L;
        n &= ~1L;
        entries = Math.max(2, n);
        clusterCount = entries / 2;
        int segs = (int) ((entries + SEG_SIZE - 1) / SEG_SIZE);
        keys = new long[segs][];
        datas = new long[segs][];
        long remaining = entries;
        for (int s = 0; s < segs; s++) {
            int len = (int) Math.min(SEG_SIZE, remaining);
            keys[s] = new long[len];
            datas[s] = new long[len];
            remaining -= len;
        }
    }

    public synchronized void clear() {
        for (long[] k : keys) java.util.Arrays.fill(k, 0);
        for (long[] d : datas) java.util.Arrays.fill(d, 0);
        age = 0;
    }

    public void newSearch() { age = (age + 1) & 0xFF; }

    public long sizeEntries() { return entries; }

    // ---------------------------------------------------------------- Packen

    public static int move(long d) { return (int) (d & 0x1FFFF); }
    public static int score(long d) { return (int) ((d >>> 17) & 0xFFFF) - 32768; }
    public static int depth(long d) { return (int) ((d >>> 33) & 0xFF) - 2; }
    public static int bound(long d) { return (int) ((d >>> 41) & 3); }
    private static int ageOf(long d) { return (int) ((d >>> 43) & 0xFF); }
    public static int eval(long d) { return (int) ((d >>> 51) & 0x1FFF) - 4096; }

    private static long pack(int move, int score, int depth, int bound, int age, int eval) {
        int ev = Math.max(-4095, Math.min(4095, eval)) + 4096;
        return (move & 0x1FFFFL) | ((long) ((score + 32768) & 0xFFFF) << 17)
                | ((long) (Math.max(-2, Math.min(253, depth)) + 2) << 33) | ((long) bound << 41)
                | ((long) age << 43) | ((long) ev << 51);
    }

    private long index(long hash) {
        return Long.remainderUnsigned(hash, clusterCount) * 2;
    }

    /** Liefert die gepackten Daten oder 0 (kein Treffer). */
    public long probe(long hash) {
        long i = index(hash);
        for (int j = 0; j < 2; j++) {
            long idx = i + j;
            int s = (int) (idx >>> SEG_BITS), o = (int) (idx & (SEG_SIZE - 1));
            long d = datas[s][o];
            long k = keys[s][o];
            if ((k ^ d) == hash && d != 0) return d;
        }
        return 0;
    }

    public void store(long hash, int move, int score, int depth, int bound, int eval) {
        long i = index(hash);
        int curAge = age;
        long bestIdx = i;
        int bestValue = Integer.MAX_VALUE;
        for (int j = 0; j < 2; j++) {
            long idx = i + j;
            int s = (int) (idx >>> SEG_BITS), o = (int) (idx & (SEG_SIZE - 1));
            long d = datas[s][o];
            long k = keys[s][o];
            if (d == 0 || (k ^ d) == hash) {
                if (d != 0 && move == 0) move = move(d); // vorhandenen Zug behalten
                if (d != 0 && bound != BOUND_EXACT && depth + 3 < depth(d) && ageOf(d) == curAge) return;
                bestIdx = idx;
                bestValue = Integer.MIN_VALUE;
                break;
            }
            int ageDiff = (curAge - ageOf(d)) & 0xFF;
            int value = depth(d) - 8 * ageDiff;
            if (value < bestValue) { bestValue = value; bestIdx = idx; }
        }
        long data = pack(move, score, depth, bound, curAge, eval);
        int s = (int) (bestIdx >>> SEG_BITS), o = (int) (bestIdx & (SEG_SIZE - 1));
        datas[s][o] = data;
        keys[s][o] = hash ^ data;
    }

    /** Belegung in Promille (Stichprobe der ersten 1000 Einträge der aktuellen Generation). */
    public int hashfull() {
        int used = 0;
        int n = (int) Math.min(1000, entries);
        for (int i = 0; i < n; i++) {
            long d = datas[0][i];
            if (d != 0 && ageOf(d) == age) used++;
        }
        return used * 1000 / n;
    }
}
