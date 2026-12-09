package at.steinitz.core;

/**
 * Bitboard-Hilfsfunktionen und vorberechnete Angriffstabellen (Magic Bitboards).
 * Feldindex: 0 = a1, 7 = h1, 56 = a8, 63 = h8.
 */
public final class Bits {
    private Bits() {}

    public static final long FILE_A = 0x0101010101010101L;
    public static final long FILE_H = FILE_A << 7;
    public static final long RANK_1 = 0xFFL;
    public static final long RANK_2 = RANK_1 << 8;
    public static final long RANK_4 = RANK_1 << 24;
    public static final long RANK_5 = RANK_1 << 32;
    public static final long RANK_7 = RANK_1 << 48;
    public static final long RANK_8 = RANK_1 << 56;
    public static final long LIGHT_SQUARES = 0x55AA55AA55AA55AAL;

    public static final long[] KNIGHT_ATT = new long[64];
    public static final long[] KING_ATT = new long[64];
    public static final long[][] PAWN_ATTACKS = new long[2][64];
    public static final long[][] BETWEEN = new long[64][64];
    public static final long[][] LINE = new long[64][64];

    private static final long[] ROOK_MASK = new long[64];
    private static final long[] BISHOP_MASK = new long[64];
    private static final long[] ROOK_MAGIC = new long[64];
    private static final long[] BISHOP_MAGIC = new long[64];
    private static final int[] ROOK_SHIFT = new int[64];
    private static final int[] BISHOP_SHIFT = new int[64];
    private static final long[][] ROOK_TABLE = new long[64][];
    private static final long[][] BISHOP_TABLE = new long[64][];

    private static final int[][] ROOK_DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] BISHOP_DIRS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    public static int file(int sq) { return sq & 7; }
    public static int rank(int sq) { return sq >>> 3; }
    public static int lsb(long b) { return Long.numberOfTrailingZeros(b); }
    public static int count(long b) { return Long.bitCount(b); }
    public static long bit(int sq) { return 1L << sq; }

    public static String squareName(int sq) {
        return "" + (char) ('a' + file(sq)) + (char) ('1' + rank(sq));
    }

    public static int parseSquare(String s) {
        if (s == null || s.length() != 2) return -1;
        int f = s.charAt(0) - 'a', r = s.charAt(1) - '1';
        if (f < 0 || f > 7 || r < 0 || r > 7) return -1;
        return r * 8 + f;
    }

    static {
        for (int sq = 0; sq < 64; sq++) {
            int f = file(sq), r = rank(sq);
            int[][] kn = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
            for (int[] d : kn) KNIGHT_ATT[sq] |= sqBit(f + d[0], r + d[1]);
            for (int df = -1; df <= 1; df++)
                for (int dr = -1; dr <= 1; dr++)
                    if (df != 0 || dr != 0) KING_ATT[sq] |= sqBit(f + df, r + dr);
            PAWN_ATTACKS[0][sq] = sqBit(f - 1, r + 1) | sqBit(f + 1, r + 1);
            PAWN_ATTACKS[1][sq] = sqBit(f - 1, r - 1) | sqBit(f + 1, r - 1);
            ROOK_MASK[sq] = slideMask(sq, ROOK_DIRS);
            BISHOP_MASK[sq] = slideMask(sq, BISHOP_DIRS);
        }
        java.util.SplittableRandom rng = new java.util.SplittableRandom(0x5731A172L);
        for (int sq = 0; sq < 64; sq++) {
            ROOK_SHIFT[sq] = 64 - count(ROOK_MASK[sq]);
            BISHOP_SHIFT[sq] = 64 - count(BISHOP_MASK[sq]);
            ROOK_TABLE[sq] = new long[1 << count(ROOK_MASK[sq])];
            BISHOP_TABLE[sq] = new long[1 << count(BISHOP_MASK[sq])];
            ROOK_MAGIC[sq] = findMagic(sq, ROOK_MASK[sq], ROOK_SHIFT[sq], ROOK_DIRS, ROOK_TABLE[sq], rng);
            BISHOP_MAGIC[sq] = findMagic(sq, BISHOP_MASK[sq], BISHOP_SHIFT[sq], BISHOP_DIRS, BISHOP_TABLE[sq], rng);
        }
        for (int a = 0; a < 64; a++) {
            for (int b = 0; b < 64; b++) {
                if (a == b) continue;
                long ab = bit(a) | bit(b);
                if ((rookAttacks(a, 0) & bit(b)) != 0) {
                    BETWEEN[a][b] = rookAttacks(a, bit(b)) & rookAttacks(b, bit(a));
                    LINE[a][b] = (rookAttacks(a, 0) & rookAttacks(b, 0)) | ab;
                } else if ((bishopAttacks(a, 0) & bit(b)) != 0) {
                    BETWEEN[a][b] = bishopAttacks(a, bit(b)) & bishopAttacks(b, bit(a));
                    LINE[a][b] = (bishopAttacks(a, 0) & bishopAttacks(b, 0)) | ab;
                }
            }
        }
    }

    private static long sqBit(int f, int r) {
        return (f < 0 || f > 7 || r < 0 || r > 7) ? 0 : 1L << (r * 8 + f);
    }

    private static long slideMask(int sq, int[][] dirs) {
        long m = 0;
        int f0 = file(sq), r0 = rank(sq);
        for (int[] d : dirs) {
            int f = f0 + d[0], r = r0 + d[1];
            while (f + d[0] >= 0 && f + d[0] <= 7 && r + d[1] >= 0 && r + d[1] <= 7) {
                m |= 1L << (r * 8 + f);
                f += d[0];
                r += d[1];
            }
        }
        return m;
    }

    private static long slideAttacks(int sq, long occ, int[][] dirs) {
        long a = 0;
        int f0 = file(sq), r0 = rank(sq);
        for (int[] d : dirs) {
            int f = f0 + d[0], r = r0 + d[1];
            while (f >= 0 && f <= 7 && r >= 0 && r <= 7) {
                long b = 1L << (r * 8 + f);
                a |= b;
                if ((occ & b) != 0) break;
                f += d[0];
                r += d[1];
            }
        }
        return a;
    }

    private static long findMagic(int sq, long mask, int shift, int[][] dirs, long[] table,
                                  java.util.SplittableRandom rng) {
        int n = count(mask);
        int size = 1 << n;
        long[] occs = new long[size];
        long[] atts = new long[size];
        long sub = 0;
        for (int i = 0; i < size; i++) {
            occs[i] = sub;
            atts[i] = slideAttacks(sq, sub, dirs);
            sub = (sub - mask) & mask;
        }
        int[] epoch = new int[size];
        int attempt = 0;
        while (true) {
            long magic = rng.nextLong() & rng.nextLong() & rng.nextLong();
            if (Long.bitCount((mask * magic) & 0xFF00000000000000L) < 6) continue;
            attempt++;
            boolean ok = true;
            for (int i = 0; i < size && ok; i++) {
                int idx = (int) ((occs[i] * magic) >>> shift);
                if (epoch[idx] < attempt) {
                    epoch[idx] = attempt;
                    table[idx] = atts[i];
                } else if (table[idx] != atts[i]) {
                    ok = false;
                }
            }
            if (ok) return magic;
        }
    }

    public static long rookAttacks(int sq, long occ) {
        return ROOK_TABLE[sq][(int) (((occ & ROOK_MASK[sq]) * ROOK_MAGIC[sq]) >>> ROOK_SHIFT[sq])];
    }

    public static long bishopAttacks(int sq, long occ) {
        return BISHOP_TABLE[sq][(int) (((occ & BISHOP_MASK[sq]) * BISHOP_MAGIC[sq]) >>> BISHOP_SHIFT[sq])];
    }

    public static long queenAttacks(int sq, long occ) {
        return rookAttacks(sq, occ) | bishopAttacks(sq, occ);
    }
}
