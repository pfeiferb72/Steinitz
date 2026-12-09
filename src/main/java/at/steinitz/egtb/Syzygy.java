package at.steinitz.egtb;

import at.steinitz.core.Board;
import at.steinitz.core.Move;
import at.steinitz.core.Piece;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import static at.steinitz.egtb.SyzygyTables.*;

/**
 * Syzygy-Endspieldatenbank-Prober (WDL und DTZ, bis 7 Steine), memory-mapped.
 * Java-Port der Referenzimplementierung von Ronald de Man (über python-chess, GPL-3.0).
 * Tabellen werden beim ersten Zugriff initialisiert; Abfragen sind thread-sicher.
 */
public final class Syzygy implements Tablebase {
    static final int TBPIECES = 7;
    private static final byte[] WDL_MAGIC = {(byte) 0x71, (byte) 0xE8, (byte) 0x23, (byte) 0x5D};
    private static final byte[] DTZ_MAGIC = {(byte) 0xD7, (byte) 0x66, (byte) 0x0C, (byte) 0xA5};
    private static final String PCHR = "KQRBNP";
    private static final Pattern NAME = Pattern.compile("^[KQRBNP]+v[KQRBNP]+$");

    private final Map<String, Table> wdl = new HashMap<>();
    private final Map<String, Table> dtz = new HashMap<>();
    private int maxPieces;
    private final AtomicLong hits = new AtomicLong();
    private final List<String> errors = new ArrayList<>();

    /** Lädt alle Tabellen aus einem oder mehreren Verzeichnissen (getrennt durch ';' oder ':' wie bei Stockfish). */
    public static Syzygy open(String paths) throws IOException {
        Syzygy s = new Syzygy();
        int found = 0;
        String sep = File.pathSeparator;
        for (String p : paths.split(Pattern.quote(sep) + "|;")) {
            if (p.isBlank()) continue;
            File dir = new File(p.trim());
            if (!dir.isDirectory()) throw new IOException("Syzygy-Verzeichnis nicht gefunden: " + dir);
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) found += s.addFile(f);
        }
        if (found == 0) throw new IOException("Keine Syzygy-Dateien (.rtbw/.rtbz) gefunden in: " + paths);
        return s;
    }

    private int addFile(File f) {
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        if (dot < 0) return 0;
        String table = name.substring(0, dot), ext = name.substring(dot);
        if (!NAME.matcher(table).matches() || !table.startsWith("K") || !table.contains("vK")) return 0;
        if (table.length() - 1 > TBPIECES || !normalize(table, false).equals(table)) return 0;
        Map<String, Table> target;
        if (ext.equals(".rtbw")) target = wdl;
        else if (ext.equals(".rtbz")) target = dtz;
        else return 0;
        Table t = new Table(f, ext.equals(".rtbz"));
        target.put(t.key, t);
        target.put(t.mirroredKey, t);
        if (ext.equals(".rtbw")) maxPieces = Math.max(maxPieces, t.num);
        return 1;
    }

    @Override public int maxPieces() { return maxPieces; }
    @Override public long hits() { return hits.get(); }
    public int tableCount() { return wdl.size() / 2 + dtz.size() / 2; }
    public List<String> errors() { return errors; }

    static String normalize(String name, boolean mirror) {
        String[] parts = name.split("v", 2);
        String w = sortPieces(parts[0]), b = sortPieces(parts[1]);
        boolean less = compareKey(w, b) < 0;
        return (mirror ^ less) ? b + "v" + w : w + "v" + b;
    }

    private static String sortPieces(String s) {
        char[] c = s.toCharArray();
        Character[] cc = new Character[c.length];
        for (int i = 0; i < c.length; i++) cc[i] = c[i];
        java.util.Arrays.sort(cc, (x, y) -> PCHR.indexOf(x) - PCHR.indexOf(y));
        StringBuilder sb = new StringBuilder();
        for (Character x : cc) sb.append(x);
        return sb.toString();
    }

    /** Vergleich (len(w), idx(b)) < (len(b), idx(w)) aus der Referenz. */
    private static int compareKey(String w, String b) {
        if (w.length() != b.length()) return Integer.compare(w.length(), b.length());
        for (int i = 0; i < Math.min(b.length(), w.length()); i++) {
            int x = PCHR.indexOf(b.charAt(i)), y = PCHR.indexOf(w.charAt(i));
            if (x != y) return Integer.compare(x, y);
        }
        return Integer.compare(b.length(), w.length());
    }

    // ------------------------------------------------------------------ Hilfen zur Stellung

    /** Figurtyp im Syzygy-Format: 1=P,2=N,3=B,4=R,5=Q,6=K. */
    static long piecesMask(Board b, int tbType, int color) {
        return b.pieces[Piece.make(color, tbType - 1)];
    }

    static String calcKey(Board b, boolean mirror) {
        int w = mirror ? 1 : 0, bl = mirror ? 0 : 1;
        StringBuilder sb = new StringBuilder();
        int[] order = {Piece.KING, Piece.QUEEN, Piece.ROOK, Piece.BISHOP, Piece.KNIGHT, Piece.PAWN};
        for (int t : order) sb.append(String.valueOf("KQRBNP".charAt(idxOf(t))).repeat(Long.bitCount(b.pieces[Piece.make(w, t)])));
        sb.append('v');
        for (int t : order) sb.append(String.valueOf("KQRBNP".charAt(idxOf(t))).repeat(Long.bitCount(b.pieces[Piece.make(bl, t)])));
        return sb.toString();
    }

    private static int idxOf(int type) {
        return switch (type) {
            case Piece.KING -> 0;
            case Piece.QUEEN -> 1;
            case Piece.ROOK -> 2;
            case Piece.BISHOP -> 3;
            case Piece.KNIGHT -> 4;
            default -> 5;
        };
    }

    static String recalcKey(int[] pieces, boolean mirror) {
        int w = mirror ? 8 : 0, b = mirror ? 0 : 8;
        StringBuilder sb = new StringBuilder();
        int[] codes = {6, 5, 4, 3, 2, 1};
        for (int i = 0; i < 6; i++) sb.append(String.valueOf(PCHR.charAt(i)).repeat(count(pieces, codes[i] ^ w)));
        sb.append('v');
        for (int i = 0; i < 6; i++) sb.append(String.valueOf(PCHR.charAt(i)).repeat(count(pieces, codes[i] ^ b)));
        return sb.toString();
    }

    private static int count(int[] a, int v) {
        int c = 0;
        for (int x : a) if (x == v) c++;
        return c;
    }

    static long binom(long x, long y) {
        if (y < 0 || x < 0 || y > x) return 0;
        long r = 1;
        for (long i = 1; i <= y; i++) r = r * (x - y + i) / i;
        return r;
    }

    private static long subfactor(long k, long n) {
        long f = n, l = 1;
        for (long i = 1; i < k; i++) {
            f *= n - i;
            l *= i + 1;
        }
        return f / l;
    }

    private static int dtzBeforeZeroing(int wdl) {
        return Integer.signum(wdl) * (Math.abs(wdl) == 2 ? 1 : 101);
    }

    private static int offdiag(int sq) { return (sq >> 3) - (sq & 7); }
    private static int flipdiag(int sq) { return ((sq >> 3) | (sq << 3)) & 63; }

    private static boolean test45(int sq) {
        // A5, A6, A7, B5, B6, C5
        return sq == 32 || sq == 40 || sq == 48 || sq == 33 || sq == 41 || sq == 34;
    }

    private static int[] legal(Board b) { return b.legalMoves(); }

    // ------------------------------------------------------------------ Öffentliche Abfragen

    @Override
    public int probeWdl(Board b) {
        try {
            int v = probeWdlInternal(b);
            hits.incrementAndGet();
            return v;
        } catch (MissingTable e) {
            return FAIL;
        }
    }

    @Override
    public int probeDtz(Board b) {
        try {
            int v = probeDtzInternal(b);
            hits.incrementAndGet();
            return v;
        } catch (MissingTable e) {
            return FAIL;
        }
    }

    static final class MissingTable extends Exception {
        MissingTable(String s) { super(s, null, false, false); }
    }

    private int probeWdlTable(Board b) throws MissingTable {
        if ((b.pieces[Piece.make(0, Piece.KING)] | b.pieces[Piece.make(1, Piece.KING)]) == b.all) return 0;
        String key = calcKey(b, false);
        Table t = wdl.get(key);
        if (t == null) throw new MissingTable("WDL-Tabelle fehlt: " + key);
        return t.probeWdlTable(b);
    }

    /** Liefert {wert, erfolg}. */
    private int[] probeAb(Board b, int alpha, int beta) throws MissingTable {
        if (b.castling != 0) throw new MissingTable("Rochaderechte");
        if (b.pieceCount() > TBPIECES + 1) throw new MissingTable("zu viele Steine");
        for (int m : legal(b)) {
            if (b.mailbox[Move.to(m)] == Piece.NONE) continue; // nur Schläge (ohne e.p.)
            b.makeMove(m);
            int v;
            try {
                v = -probeAb(b, -beta, -alpha)[0];
            } finally {
                b.unmakeMove();
            }
            if (v > alpha) {
                if (v >= beta) return new int[]{v, 2};
                alpha = v;
            }
        }
        int v = probeWdlTable(b);
        if (alpha >= v) return new int[]{alpha, 1 + (alpha > 0 ? 1 : 0)};
        return new int[]{v, 1};
    }

    private int probeWdlInternal(Board b) throws MissingTable {
        int v = probeAb(b, -2, 2)[0];
        if (b.epSquare < 0) return v;
        int v1 = -3;
        int[] moves = legal(b);
        for (int m : moves) {
            if (Move.flag(m) != Move.EN_PASSANT) continue;
            b.makeMove(m);
            try {
                int v0 = -probeAb(b, -2, 2)[0];
                if (v0 > v1) v1 = v0;
            } finally {
                b.unmakeMove();
            }
        }
        if (v1 > -3) {
            if (v1 >= v) v = v1;
            else if (v == 0) {
                boolean allEp = true;
                for (int m : moves) if (Move.flag(m) != Move.EN_PASSANT) { allEp = false; break; }
                if (allEp) v = v1;
            }
        }
        return v;
    }

    private int[] probeDtzTable(Board b, int wdlv) throws MissingTable {
        String key = calcKey(b, false);
        Table t = dtz.get(key);
        if (t == null) throw new MissingTable("DTZ-Tabelle fehlt: " + key);
        return t.probeDtzTable(b, wdlv);
    }

    private int probeDtzNoEp(Board b) throws MissingTable {
        int[] r = probeAb(b, -2, 2);
        int wdlv = r[0], success = r[1];
        if (wdlv == 0) return 0;
        if (success == 2) return dtzBeforeZeroing(wdlv);
        if (wdlv > 0) {
            for (int m : legal(b)) {
                int from = Move.from(m);
                if (Piece.type(b.mailbox[from]) != Piece.PAWN) continue;
                if (b.mailbox[Move.to(m)] != Piece.NONE || Move.flag(m) == Move.EN_PASSANT) continue;
                b.makeMove(m);
                int v;
                try {
                    v = -probeWdlInternal(b);
                } finally {
                    b.unmakeMove();
                }
                if (v == wdlv) return v == 2 ? 1 : 101;
            }
        }
        int[] dr = probeDtzTable(b, wdlv);
        if (dr[1] >= 0) return dtzBeforeZeroing(wdlv) + (wdlv > 0 ? dr[0] : -dr[0]);

        if (wdlv > 0) {
            int best = 0xFFFF;
            for (int m : legal(b)) {
                if (Piece.type(b.mailbox[Move.from(m)]) == Piece.PAWN || b.mailbox[Move.to(m)] != Piece.NONE) continue;
                b.makeMove(m);
                try {
                    int v = -probeDtzInternal(b);
                    if (v == 1 && b.inCheck() && b.legalMoves().length == 0) best = 1;
                    else if (v > 0 && v + 1 < best) best = v + 1;
                } finally {
                    b.unmakeMove();
                }
            }
            return best;
        } else {
            int best = -1;
            for (int m : legal(b)) {
                b.makeMove(m);
                int v;
                try {
                    if (b.halfmove == 0) {
                        if (wdlv == -2) v = -1;
                        else {
                            int vv = probeAb(b, 1, 2)[0];
                            v = vv == 2 ? 0 : -101;
                        }
                    } else {
                        v = -probeDtzInternal(b) - 1;
                    }
                } finally {
                    b.unmakeMove();
                }
                if (v < best) best = v;
            }
            return best;
        }
    }

    private int probeDtzInternal(Board b) throws MissingTable {
        int v = probeDtzNoEp(b);
        if (b.epSquare < 0) return v;
        int v1 = -3;
        int[] moves = legal(b);
        for (int m : moves) {
            if (Move.flag(m) != Move.EN_PASSANT) continue;
            b.makeMove(m);
            try {
                int v0 = -probeAb(b, -2, 2)[0];
                if (v0 > v1) v1 = v0;
            } finally {
                b.unmakeMove();
            }
        }
        if (v1 > -3) {
            v1 = WDL_TO_DTZ[v1 + 2];
            if (v < -100) {
                if (v1 >= 0) v = v1;
            } else if (v < 0) {
                if (v1 >= 0 || v1 < -100) v = v1;
            } else if (v > 100) {
                if (v1 > 0) v = v1;
            } else if (v > 0) {
                if (v1 == 1) v = v1;
            } else if (v1 >= 0) {
                v = v1;
            } else {
                boolean allEp = true;
                for (int m : moves) if (Move.flag(m) != Move.EN_PASSANT) { allEp = false; break; }
                if (allEp) v = v1;
            }
        }
        return v;
    }

    // ------------------------------------------------------------------ Tabellendatei

    static final class PairsData {
        long indextable, sizetable, data, offset;
        int[] symlen;
        long sympat;
        int blocksize, idxbits, minLen;
        long[] base;
    }

    /** Memory-mapped Datei mit 1-GB-Segmenten (für Dateien > 2 GB). */
    static final class Data {
        private static final int SEG = 1 << 30;
        private final MappedByteBuffer[] segs;
        final long size;

        Data(File f) throws IOException {
            try (RandomAccessFile raf = new RandomAccessFile(f, "r"); FileChannel ch = raf.getChannel()) {
                size = ch.size();
                int n = (int) ((size + SEG - 1) / SEG);
                segs = new MappedByteBuffer[Math.max(1, n)];
                for (int i = 0; i < n; i++) {
                    long start = (long) i * SEG;
                    segs[i] = ch.map(FileChannel.MapMode.READ_ONLY, start, Math.min(SEG, size - start));
                    segs[i].order(ByteOrder.LITTLE_ENDIAN);
                }
            }
        }

        int u8(long p) { return segs[(int) (p >>> 30)].get((int) (p & (SEG - 1))) & 0xFF; }

        int u16(long p) {
            if ((p & (SEG - 1)) + 2 <= SEG) return segs[(int) (p >>> 30)].getShort((int) (p & (SEG - 1))) & 0xFFFF;
            return u8(p) | (u8(p + 1) << 8);
        }

        long u32(long p) {
            if ((p & (SEG - 1)) + 4 <= SEG) return segs[(int) (p >>> 30)].getInt((int) (p & (SEG - 1))) & 0xFFFFFFFFL;
            return u16(p) | ((long) u16(p + 2) << 16);
        }

        long u32be(long p) {
            return ((long) u8(p) << 24) | (u8(p + 1) << 16) | (u8(p + 2) << 8) | u8(p + 3);
        }

        long u64be(long p) {
            return (u32be(p) << 32) | u32be(p + 4);
        }
    }

    final class Table {
        final File file;
        final boolean isDtz;
        String key, mirroredKey;
        final boolean symmetric;
        final int num;
        final boolean hasPawns;
        int[] pawns = new int[2];
        int encType;
        private volatile boolean initialized;
        private Data data;

        // WDL
        long[] tbSize;
        long[] size;
        PairsData[] precompPieces;
        int[][] piecesPieces;
        long[][] factorPieces;
        int[][] normPieces;
        PawnFile[] files;
        // DTZ
        PairsData precompDtz;
        int[] piecesDtz;
        long[] factorDtz;
        int[] normDtz;
        int flagsDtz;
        int[] flagsDtzFiles;
        long pMap;
        long[][] mapIdx;

        private int nextPtr;
        private int lastFlags;

        Table(File f, boolean isDtz) {
            this.file = f;
            this.isDtz = isDtz;
            String name = f.getName();
            String tablename = name.substring(0, name.lastIndexOf('.'));
            key = normalize(tablename, false);
            mirroredKey = normalize(tablename, true);
            symmetric = key.equals(mirroredKey);
            num = tablename.length() - 1;
            hasPawns = tablename.contains("P");
            String[] parts = tablename.split("v");
            String blackPart = parts[0], whitePart = parts[1];
            if (hasPawns) {
                pawns[0] = countChar(whitePart, 'P');
                pawns[1] = countChar(blackPart, 'P');
                if (pawns[1] > 0 && (pawns[0] == 0 || pawns[1] < pawns[0])) {
                    int t = pawns[0]; pawns[0] = pawns[1]; pawns[1] = t;
                }
            } else {
                int j = 0;
                for (char pt : PCHR.toCharArray()) {
                    if (countChar(blackPart, pt) == 1) j++;
                    if (countChar(whitePart, pt) == 1) j++;
                }
                encType = j >= 3 ? 0 : 2;
            }
        }

        private static int countChar(String s, char c) {
            int n = 0;
            for (char x : s.toCharArray()) if (x == c) n++;
            return n;
        }

        private synchronized void init() throws MissingTable {
            if (initialized) return;
            try {
                data = new Data(file);
                if (data.size % 64 != 16) throw new IOException("ungültige Dateigröße");
                byte[] magic = isDtz ? DTZ_MAGIC : WDL_MAGIC;
                for (int i = 0; i < 4; i++) if ((byte) data.u8(i) != magic[i]) throw new IOException("ungültiger Header");
                if (isDtz) initDtz(); else initWdl();
                initialized = true;
            } catch (IOException | RuntimeException e) {
                synchronized (errors) { errors.add(file + ": " + e.getMessage()); }
                throw new MissingTable("Tabelle defekt: " + file + " (" + e.getMessage() + ")");
            }
        }

        // ---- Setup

        private PairsData setupPairs(int ptr, long tbSz, int sizeIdx, boolean wdlTable) {
            PairsData d = new PairsData();
            lastFlags = data.u8(ptr);
            if ((data.u8(ptr) & 0x80) != 0) {
                d.idxbits = 0;
                d.minLen = wdlTable ? data.u8(ptr + 1) : 0;
                nextPtr = ptr + 2;
                size[sizeIdx] = size[sizeIdx + 1] = size[sizeIdx + 2] = 0;
                return d;
            }
            d.blocksize = data.u8(ptr + 1);
            d.idxbits = data.u8(ptr + 2);
            long realNumBlocks = data.u32(ptr + 4);
            long numBlocks = realNumBlocks + data.u8(ptr + 3);
            int maxLen = data.u8(ptr + 8);
            int minLen = data.u8(ptr + 9);
            int h = maxLen - minLen + 1;
            int numSyms = data.u16(ptr + 10 + 2L * h);
            d.offset = ptr + 10;
            d.symlen = new int[h * 8 + numSyms];
            d.sympat = ptr + 12 + 2L * h;
            d.minLen = minLen;
            nextPtr = ptr + 12 + 2 * h + 3 * numSyms + (numSyms & 1);
            long numIndices = (tbSz + (1L << d.idxbits) - 1) >> d.idxbits;
            size[sizeIdx] = 6 * numIndices;
            size[sizeIdx + 1] = 2 * numBlocks;
            size[sizeIdx + 2] = (1L << d.blocksize) * realNumBlocks;
            boolean[] tmp = new boolean[numSyms];
            for (int i = 0; i < numSyms; i++) if (!tmp[i]) calcSymlen(d, i, tmp);
            d.base = new long[h];
            d.base[h - 1] = 0;
            for (int i = h - 2; i >= 0; i--)
                d.base[i] = (d.base[i + 1] + data.u16(d.offset + i * 2L) - data.u16(d.offset + i * 2L + 2)) / 2;
            for (int i = 0; i < h; i++) d.base[i] <<= 64 - (minLen + i);
            d.offset -= 2L * d.minLen;
            return d;
        }

        private void calcSymlen(PairsData d, int s, boolean[] tmp) {
            long w = d.sympat + 3L * s;
            int s2 = (data.u8(w + 2) << 4) | (data.u8(w + 1) >> 4);
            if (s2 == 0x0FFF) {
                d.symlen[s] = 0;
            } else {
                int s1 = ((data.u8(w + 1) & 0xF) << 8) | data.u8(w);
                if (!tmp[s1]) calcSymlen(d, s1, tmp);
                if (!tmp[s2]) calcSymlen(d, s2, tmp);
                d.symlen[s] = d.symlen[s1] + d.symlen[s2] + 1;
            }
            tmp[s] = true;
        }

        private void setNormPiece(int[] norm, int[] pieces) {
            norm[0] = encType == 0 ? 3 : encType == 2 ? 2 : encType - 1;
            int i = norm[0];
            while (i < num) {
                int j = i;
                while (j < num && pieces[j] == pieces[i]) { norm[i]++; j++; }
                i += norm[i];
            }
        }

        private long calcFactorsPiece(long[] factor, int order, int[] norm) {
            int[] pivfac = {31332, 28056, 462};
            int n = 64 - norm[0];
            long f = 1;
            int i = norm[0], k = 0;
            while (i < num || k == order) {
                if (k == order) {
                    factor[0] = f;
                    f *= encType < 4 ? pivfac[encType] : MFACTOR[encType - 2];
                } else {
                    factor[i] = f;
                    f *= subfactor(norm[i], n);
                    n -= norm[i];
                    i += norm[i];
                }
                k++;
            }
            return f;
        }

        private long calcFactorsPawn(long[] factor, int order, int order2, int[] norm, int file) {
            int i = norm[0];
            if (order2 < 0x0F) i += norm[i];
            int n = 64 - i;
            long fac = 1;
            int k = 0;
            while (i < num || k == order || k == order2) {
                if (k == order) {
                    factor[0] = fac;
                    fac *= PFACTOR[norm[0] - 1][file];
                } else if (k == order2) {
                    factor[norm[0]] = fac;
                    fac *= subfactor(norm[norm[0]], 48 - norm[0]);
                } else {
                    factor[i] = fac;
                    fac *= subfactor(norm[i], n);
                    n -= norm[i];
                    i += norm[i];
                }
                k++;
            }
            return fac;
        }

        private void setNormPawn(int[] norm, int[] pieces) {
            norm[0] = pawns[0];
            if (pawns[1] != 0) norm[pawns[0]] = pawns[1];
            int i = pawns[0] + pawns[1];
            while (i < num) {
                int j = i;
                while (j < num && pieces[j] == pieces[i]) { norm[i]++; j++; }
                i += norm[i];
            }
        }

        private void initWdl() {
            tbSize = new long[8];
            size = new long[8 * 3];
            precompPieces = new PairsData[2];
            piecesPieces = new int[2][];
            factorPieces = new long[2][TBPIECES];
            normPieces = new int[2][num];
            files = new PawnFile[4];
            for (int i = 0; i < 4; i++) files[i] = new PawnFile();
            int split = data.u8(4) & 0x01;
            int nfiles = (data.u8(4) & 0x02) != 0 ? 4 : 1;
            int ptr = 5;
            if (!hasPawns) {
                piecesPieces[0] = new int[num];
                piecesPieces[1] = new int[num];
                for (int i = 0; i < num; i++) piecesPieces[0][i] = data.u8(ptr + i + 1) & 0x0F;
                int order = data.u8(ptr) & 0x0F;
                setNormPiece(normPieces[0], piecesPieces[0]);
                tbSize[0] = calcFactorsPiece(factorPieces[0], order, normPieces[0]);
                for (int i = 0; i < num; i++) piecesPieces[1][i] = data.u8(ptr + i + 1) >> 4;
                order = data.u8(ptr) >> 4;
                setNormPiece(normPieces[1], piecesPieces[1]);
                tbSize[1] = calcFactorsPiece(factorPieces[1], order, normPieces[1]);
                ptr += num + 1;
                ptr += ptr & 1;
                precompPieces[0] = setupPairs(ptr, tbSize[0], 0, true);
                ptr = nextPtr;
                if (split != 0) {
                    precompPieces[1] = setupPairs(ptr, tbSize[1], 3, true);
                    ptr = nextPtr;
                }
                long p = ptr;
                precompPieces[0].indextable = p;
                p += size[0];
                if (split != 0) { precompPieces[1].indextable = p; p += size[3]; }
                precompPieces[0].sizetable = p;
                p += size[1];
                if (split != 0) { precompPieces[1].sizetable = p; p += size[4]; }
                p = (p + 0x3F) & ~0x3FL;
                precompPieces[0].data = p;
                p += size[2];
                if (split != 0) {
                    p = (p + 0x3F) & ~0x3FL;
                    precompPieces[1].data = p;
                }
                key = recalcKey(piecesPieces[0], false);
                mirroredKey = recalcKey(piecesPieces[0], true);
            } else {
                int s = 1 + (pawns[1] > 0 ? 1 : 0);
                for (int f = 0; f < 4; f++) {
                    setupPiecesPawnWdl(ptr, 2 * f, f);
                    ptr += num + s;
                }
                ptr += ptr & 1;
                for (int f = 0; f < nfiles; f++) {
                    files[f].precomp[0] = setupPairs(ptr, tbSize[2 * f], 6 * f, true);
                    ptr = nextPtr;
                    if (split != 0) {
                        files[f].precomp[1] = setupPairs(ptr, tbSize[2 * f + 1], 6 * f + 3, true);
                        ptr = nextPtr;
                    }
                }
                long p = ptr;
                for (int f = 0; f < nfiles; f++) {
                    files[f].precomp[0].indextable = p;
                    p += size[6 * f];
                    if (split != 0) { files[f].precomp[1].indextable = p; p += size[6 * f + 3]; }
                }
                for (int f = 0; f < nfiles; f++) {
                    files[f].precomp[0].sizetable = p;
                    p += size[6 * f + 1];
                    if (split != 0) { files[f].precomp[1].sizetable = p; p += size[6 * f + 4]; }
                }
                for (int f = 0; f < nfiles; f++) {
                    p = (p + 0x3F) & ~0x3FL;
                    files[f].precomp[0].data = p;
                    p += size[6 * f + 2];
                    if (split != 0) {
                        p = (p + 0x3F) & ~0x3FL;
                        files[f].precomp[1].data = p;
                        p += size[6 * f + 5];
                    }
                }
            }
        }

        private void setupPiecesPawnWdl(int p, int pTbSize, int f) {
            int j = 1 + (pawns[1] > 0 ? 1 : 0);
            int order = data.u8(p) & 0x0F;
            int order2 = pawns[1] != 0 ? data.u8(p + 1) & 0x0F : 0x0F;
            files[f].pieces[0] = new int[num];
            for (int i = 0; i < num; i++) files[f].pieces[0][i] = data.u8(p + i + j) & 0x0F;
            files[f].norm[0] = new int[num];
            setNormPawn(files[f].norm[0], files[f].pieces[0]);
            files[f].factor[0] = new long[TBPIECES];
            tbSize[pTbSize] = calcFactorsPawn(files[f].factor[0], order, order2, files[f].norm[0], f);

            order = data.u8(p) >> 4;
            order2 = pawns[1] != 0 ? data.u8(p + 1) >> 4 : 0x0F;
            files[f].pieces[1] = new int[num];
            for (int i = 0; i < num; i++) files[f].pieces[1][i] = data.u8(p + i + j) >> 4;
            files[f].norm[1] = new int[num];
            setNormPawn(files[f].norm[1], files[f].pieces[1]);
            files[f].factor[1] = new long[TBPIECES];
            tbSize[pTbSize + 1] = calcFactorsPawn(files[f].factor[1], order, order2, files[f].norm[1], f);
        }

        private void initDtz() {
            factorDtz = new long[TBPIECES];
            normDtz = new int[num];
            tbSize = new long[4];
            size = new long[12];
            files = new PawnFile[4];
            for (int i = 0; i < 4; i++) files[i] = new PawnFile();
            int nfiles = (data.u8(4) & 0x02) != 0 ? 4 : 1;
            int p = 5;
            if (!hasPawns) {
                mapIdx = new long[1][4];
                piecesDtz = new int[num];
                for (int i = 0; i < num; i++) piecesDtz[i] = data.u8(p + i + 1) & 0x0F;
                int order = data.u8(p) & 0x0F;
                setNormPiece(normDtz, piecesDtz);
                tbSize[0] = calcFactorsPiece(factorDtz, order, normDtz);
                p += num + 1;
                p += p & 1;
                precompDtz = setupPairs(p, tbSize[0], 0, false);
                flagsDtz = lastFlags;
                p = nextPtr;
                pMap = p;
                if ((flagsDtz & 2) != 0) {
                    if ((flagsDtz & 16) == 0) {
                        for (int i = 0; i < 4; i++) {
                            mapIdx[0][i] = p + 1 - pMap;
                            p += 1 + data.u8(p);
                        }
                    } else {
                        for (int i = 0; i < 4; i++) {
                            mapIdx[0][i] = (p + 2 - pMap) / 2;
                            p += 2 + 2 * data.u16(p);
                        }
                    }
                }
                p += p & 1;
                long q = p;
                precompDtz.indextable = q;
                q += size[0];
                precompDtz.sizetable = q;
                q += size[1];
                q = (q + 0x3F) & ~0x3FL;
                precompDtz.data = q;
                key = recalcKey(piecesDtz, false);
                mirroredKey = recalcKey(piecesDtz, true);
            } else {
                int s = 1 + (pawns[1] > 0 ? 1 : 0);
                for (int f = 0; f < 4; f++) {
                    int j = 1 + (pawns[1] > 0 ? 1 : 0);
                    int order = data.u8(p) & 0x0F;
                    int order2 = pawns[1] != 0 ? data.u8(p + 1) & 0x0F : 0x0F;
                    files[f].dtzPieces = new int[num];
                    for (int i = 0; i < num; i++) files[f].dtzPieces[i] = data.u8(p + i + j) & 0x0F;
                    files[f].dtzNorm = new int[num];
                    setNormPawn(files[f].dtzNorm, files[f].dtzPieces);
                    files[f].dtzFactor = new long[TBPIECES];
                    tbSize[f] = calcFactorsPawn(files[f].dtzFactor, order, order2, files[f].dtzNorm, f);
                    p += num + s;
                }
                p += p & 1;
                flagsDtzFiles = new int[nfiles];
                for (int f = 0; f < nfiles; f++) {
                    files[f].dtzPrecomp = setupPairs(p, tbSize[f], 3 * f, false);
                    p = nextPtr;
                    flagsDtzFiles[f] = lastFlags;
                }
                mapIdx = new long[nfiles][4];
                pMap = p;
                for (int f = 0; f < nfiles; f++) {
                    if ((flagsDtzFiles[f] & 2) != 0) {
                        if ((flagsDtzFiles[f] & 16) == 0) {
                            for (int i = 0; i < 4; i++) {
                                mapIdx[f][i] = p + 1 - pMap;
                                p += 1 + data.u8(p);
                            }
                        } else {
                            p += p & 1;
                            for (int i = 0; i < 4; i++) {
                                mapIdx[f][i] = (p + 2 - pMap) / 2;
                                p += 2 + 2 * data.u16(p);
                            }
                        }
                    }
                }
                p += p & 1;
                long q = p;
                for (int f = 0; f < nfiles; f++) { files[f].dtzPrecomp.indextable = q; q += size[3 * f]; }
                for (int f = 0; f < nfiles; f++) { files[f].dtzPrecomp.sizetable = q; q += size[3 * f + 1]; }
                for (int f = 0; f < nfiles; f++) {
                    q = (q + 0x3F) & ~0x3FL;
                    files[f].dtzPrecomp.data = q;
                    q += size[3 * f + 2];
                }
            }
        }

        // ---- Kodierung

        private int pawnFile(int[] pos) {
            for (int i = 1; i < pawns[0]; i++) {
                if (FLAP[pos[0]] > FLAP[pos[i]]) { int t = pos[0]; pos[0] = pos[i]; pos[i] = t; }
            }
            return FILE_TO_FILE[pos[0] & 7];
        }

        private long encodePiece(int[] norm, int[] pos, long[] factor) {
            int n = num;
            long idx;
            int i;
            if (encType < 3) {
                if ((pos[0] & 0x04) != 0) for (i = 0; i < n; i++) pos[i] ^= 0x07;
                if ((pos[0] & 0x20) != 0) for (i = 0; i < n; i++) pos[i] ^= 0x38;
                for (i = 0; i < n; i++) if (offdiag(pos[i]) != 0) break;
                if (i == n) i = n - 1; // Python-Schleifenvariable bleibt auf letztem Index
                if (i < (encType == 0 ? 3 : 2) && offdiag(pos[i]) > 0)
                    for (int k = 0; k < n; k++) pos[k] = flipdiag(pos[k]);
            }
            if (encType == 0) {
                int a = pos[1] > pos[0] ? 1 : 0;
                int b = (pos[2] > pos[0] ? 1 : 0) + (pos[2] > pos[1] ? 1 : 0);
                if (offdiag(pos[0]) != 0)
                    idx = (long) TRIANGLE[pos[0]] * 63 * 62 + (pos[1] - a) * 62L + (pos[2] - b);
                else if (offdiag(pos[1]) != 0)
                    idx = 6L * 63 * 62 + DIAG[pos[0]] * 28L * 62 + LOWER[pos[1]] * 62L + pos[2] - b;
                else if (offdiag(pos[2]) != 0)
                    idx = 6L * 63 * 62 + 4L * 28 * 62 + DIAG[pos[0]] * 7L * 28 + (DIAG[pos[1]] - a) * 28L + LOWER[pos[2]];
                else
                    idx = 6L * 63 * 62 + 4L * 28 * 62 + 4L * 7 * 28 + DIAG[pos[0]] * 7L * 6 + (DIAG[pos[1]] - a) * 6L + (DIAG[pos[2]] - b);
                i = 3;
            } else {
                idx = KK_IDX[TRIANGLE[pos[0]]][pos[1]];
                i = 2;
            }
            idx *= factor[0];
            while (i < n) {
                int t = norm[i];
                for (int j = i; j < i + t; j++)
                    for (int k = j + 1; k < i + t; k++)
                        if (pos[j] > pos[k]) { int tmp = pos[j]; pos[j] = pos[k]; pos[k] = tmp; }
                long s = 0;
                for (int m = i; m < i + t; m++) {
                    int p = pos[m];
                    int j = 0;
                    for (int l = 0; l < i; l++) j += p > pos[l] ? 1 : 0;
                    s += binom(p - j, m - i + 1);
                }
                idx += s * factor[i];
                i += t;
            }
            return idx;
        }

        private long encodePawn(int[] norm, int[] pos, long[] factor) {
            int n = num;
            if ((pos[0] & 0x04) != 0) for (int i = 0; i < n; i++) pos[i] ^= 0x07;
            for (int i = 1; i < pawns[0]; i++)
                for (int j = i + 1; j < pawns[0]; j++)
                    if (PTWIST[pos[i]] < PTWIST[pos[j]]) { int t = pos[i]; pos[i] = pos[j]; pos[j] = t; }
            int t = pawns[0] - 1;
            long idx = PAWNIDX[t][FLAP[pos[0]]];
            for (int i = t; i > 0; i--) idx += binom(PTWIST[pos[i]], t - i + 1);
            idx *= factor[0];
            int i = pawns[0];
            t = i + pawns[1];
            if (t > i) {
                for (int j = i; j < t; j++)
                    for (int k = j + 1; k < t; k++)
                        if (pos[j] > pos[k]) { int tmp = pos[j]; pos[j] = pos[k]; pos[k] = tmp; }
                long s = 0;
                for (int m = i; m < t; m++) {
                    int p = pos[m];
                    int j = 0;
                    for (int k = 0; k < i; k++) j += p > pos[k] ? 1 : 0;
                    s += binom(p - j - 8, m - i + 1);
                }
                idx += s * factor[i];
                i = t;
            }
            while (i < n) {
                int tt = norm[i];
                for (int j = i; j < i + tt; j++)
                    for (int k = j + 1; k < i + tt; k++)
                        if (pos[j] > pos[k]) { int tmp = pos[j]; pos[j] = pos[k]; pos[k] = tmp; }
                long s = 0;
                for (int m = i; m < i + tt; m++) {
                    int p = pos[m];
                    int j = 0;
                    for (int k = 0; k < i; k++) j += p > pos[k] ? 1 : 0;
                    s += binom(p - j, m - i + 1);
                }
                idx += s * factor[i];
                i += tt;
            }
            return idx;
        }

        private int decompressPairs(PairsData d, long idx) {
            if (d.idxbits == 0) return d.minLen;
            long mainidx = idx >>> d.idxbits;
            long litidx = (idx & ((1L << d.idxbits) - 1)) - (1L << (d.idxbits - 1));
            long block = data.u32(d.indextable + 6 * mainidx);
            int idxOffset = data.u16(d.indextable + 6 * mainidx + 4);
            litidx += idxOffset;
            if (litidx < 0) {
                while (litidx < 0) {
                    block--;
                    litidx += data.u16(d.sizetable + 2 * block) + 1;
                }
            } else {
                while (litidx > data.u16(d.sizetable + 2 * block)) {
                    litidx -= data.u16(d.sizetable + 2 * block) + 1;
                    block++;
                }
            }
            long ptr = d.data + (block << d.blocksize);
            int m = d.minLen;
            int baseIdx = -m;
            long code = data.u64be(ptr);
            ptr += 8;
            int bitcnt = 0;
            int sym;
            while (true) {
                int l = m;
                while (Long.compareUnsigned(code, d.base[baseIdx + l]) < 0) l++;
                sym = data.u16(d.offset + l * 2L);
                sym += (int) ((code - d.base[baseIdx + l]) >>> (64 - l));
                if (litidx < d.symlen[sym] + 1) break;
                litidx -= d.symlen[sym] + 1;
                code <<= l;
                bitcnt += l;
                if (bitcnt >= 32) {
                    bitcnt -= 32;
                    code |= data.u32be(ptr) << bitcnt;
                    ptr += 4;
                }
            }
            long sympat = d.sympat;
            while (d.symlen[sym] != 0) {
                long w = sympat + 3L * sym;
                int s1 = ((data.u8(w + 1) & 0xF) << 8) | data.u8(w);
                if (litidx < d.symlen[s1] + 1) {
                    sym = s1;
                } else {
                    litidx -= d.symlen[s1] + 1;
                    sym = (data.u8(w + 2) << 4) | (data.u8(w + 1) >> 4);
                }
            }
            long w = sympat + 3L * sym;
            if (isDtz) return ((data.u8(w + 1) & 0x0F) << 8) | data.u8(w);
            return data.u8(w);
        }

        // ---- Abfragen

        private int[] mirrorParams(Board b) {
            int cmirror, mirror, bside;
            boolean white = b.side == Piece.WHITE;
            if (!symmetric) {
                if (!calcKey(b, false).equals(key)) {
                    cmirror = 8; mirror = 0x38; bside = white ? 1 : 0;
                } else {
                    cmirror = 0; mirror = 0; bside = white ? 0 : 1;
                }
            } else {
                cmirror = white ? 0 : 8;
                mirror = white ? 0 : 0x38;
                bside = 0;
            }
            return new int[]{cmirror, mirror, bside};
        }

        int probeWdlTable(Board b) throws MissingTable {
            init();
            int[] mp = mirrorParams(b);
            int cmirror = mp[0], mirror = mp[1], bside = mp[2];
            int[] p = new int[TBPIECES];
            int res;
            if (!hasPawns) {
                int i = 0;
                while (i < num) {
                    int pc = piecesPieces[bside][i];
                    long bb = piecesMask(b, pc & 7, ((pc ^ cmirror) >> 3));
                    while (bb != 0) { p[i++] = Long.numberOfTrailingZeros(bb); bb &= bb - 1; }
                }
                long idx = encodePiece(normPieces[bside], p, factorPieces[bside]);
                res = decompressPairs(precompPieces[bside], idx);
            } else {
                int i = 0;
                int k = files[0].pieces[0][0] ^ cmirror;
                long bb = piecesMask(b, k & 7, k >> 3);
                while (bb != 0) { p[i++] = Long.numberOfTrailingZeros(bb) ^ mirror; bb &= bb - 1; }
                int f = pawnFile(p);
                int[] pc = files[f].pieces[bside];
                while (i < num) {
                    long bb2 = piecesMask(b, pc[i] & 7, (pc[i] ^ cmirror) >> 3);
                    while (bb2 != 0) { p[i++] = Long.numberOfTrailingZeros(bb2) ^ mirror; bb2 &= bb2 - 1; }
                }
                long idx = encodePawn(files[f].norm[bside], p, files[f].factor[bside]);
                res = decompressPairs(files[f].precomp[bside], idx);
            }
            return res - 2;
        }

        int[] probeDtzTable(Board b, int wdlv) throws MissingTable {
            init();
            int[] mp = mirrorParams(b);
            int cmirror = mp[0], mirror = mp[1], bside = mp[2];
            int[] p = new int[TBPIECES];
            int res;
            if (!hasPawns) {
                if ((flagsDtz & 1) != bside && !symmetric) return new int[]{0, -1};
                int i = 0;
                while (i < num) {
                    int pc = piecesDtz[i];
                    long bb = piecesMask(b, pc & 7, (pc ^ cmirror) >> 3);
                    while (bb != 0) { p[i++] = Long.numberOfTrailingZeros(bb); bb &= bb - 1; }
                }
                long idx = encodePiece(normDtz, p, factorDtz);
                res = decompressPairs(precompDtz, idx);
                if ((flagsDtz & 2) != 0) {
                    if ((flagsDtz & 16) == 0) res = data.u8(pMap + mapIdx[0][WDL_TO_MAP[wdlv + 2]] + res);
                    else res = data.u16(pMap + 2 * (mapIdx[0][WDL_TO_MAP[wdlv + 2]] + res));
                }
                if ((flagsDtz & PA_FLAGS[wdlv + 2]) == 0 || (wdlv & 1) != 0) res *= 2;
            } else {
                int k = files[0].dtzPieces[0] ^ cmirror;
                long bb = piecesMask(b, k & 7, k >> 3);
                int i = 0;
                while (bb != 0) { p[i++] = Long.numberOfTrailingZeros(bb) ^ mirror; bb &= bb - 1; }
                int f = pawnFile(p);
                if ((flagsDtzFiles[f] & 1) != bside) return new int[]{0, -1};
                int[] pc = files[f].dtzPieces;
                while (i < num) {
                    long bb2 = piecesMask(b, pc[i] & 7, (pc[i] ^ cmirror) >> 3);
                    while (bb2 != 0) { p[i++] = Long.numberOfTrailingZeros(bb2) ^ mirror; bb2 &= bb2 - 1; }
                }
                long idx = encodePawn(files[f].dtzNorm, p, files[f].dtzFactor);
                res = decompressPairs(files[f].dtzPrecomp, idx);
                if ((flagsDtzFiles[f] & 2) != 0) {
                    if ((flagsDtzFiles[f] & 16) == 0) res = data.u8(pMap + mapIdx[f][WDL_TO_MAP[wdlv + 2]] + res);
                    else res = data.u16(pMap + 2 * (mapIdx[f][WDL_TO_MAP[wdlv + 2]] + res));
                }
                if ((flagsDtzFiles[f] & PA_FLAGS[wdlv + 2]) == 0 || (wdlv & 1) != 0) res *= 2;
            }
            return new int[]{res, 1};
        }
    }

    static final class PawnFile {
        final PairsData[] precomp = new PairsData[2];
        final long[][] factor = new long[2][];
        final int[][] pieces = new int[2][];
        final int[][] norm = new int[2][];
        PairsData dtzPrecomp;
        long[] dtzFactor;
        int[] dtzPieces;
        int[] dtzNorm;
    }
}
