package at.steinitz.eval;

import at.steinitz.core.Board;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.SplittableRandom;

/**
 * Kleines NNUE-artiges Netz (768 sparse Eingaben → H versteckte Neuronen (Clipped ReLU) → 1 Ausgabe).
 * Eingabe: Figur (12) × Feld (64) aus Sicht von Weiß. Ausgabe: Bewertungs-Korrektur in Centipawns (Weiß-Sicht).
 * Natives Dateiformat ".snn" (Steinitz Neural Net), versioniert, Big-Endian:
 * Magic "SNN1", int H, float[768*H] W1, float[H] b1, float[H] W2, float b2, float outScale.
 * Unveränderlich nach dem Laden und daher thread-sicher lesbar.
 */
public final class Network {
    public static final int INPUTS = 768;
    public final int hidden;
    public final float[] w1;   // [input * hidden + h]
    public final float[] b1;
    public final float[] w2;
    public float b2;
    public float outScale = 400f;

    public Network(int hidden) {
        this.hidden = hidden;
        w1 = new float[INPUTS * hidden];
        b1 = new float[hidden];
        w2 = new float[hidden];
    }

    /** Netz mit kleinen Zufallsgewichten (Ausgabe ≈ 0), Startpunkt für RL-Training. */
    public static Network random(int hidden, long seed) {
        Network n = new Network(hidden);
        SplittableRandom r = new SplittableRandom(seed);
        float s1 = (float) Math.sqrt(2.0 / 32.0);
        for (int i = 0; i < n.w1.length; i++) n.w1[i] = (float) (r.nextGaussian() * s1 * 0.5);
        for (int i = 0; i < hidden; i++) {
            n.b1[i] = 0.05f;
            n.w2[i] = (float) (r.nextGaussian() * 0.01);
        }
        return n;
    }

    public Network copy() {
        Network n = new Network(hidden);
        System.arraycopy(w1, 0, n.w1, 0, w1.length);
        System.arraycopy(b1, 0, n.b1, 0, hidden);
        System.arraycopy(w2, 0, n.w2, 0, hidden);
        n.b2 = b2;
        n.outScale = outScale;
        return n;
    }

    public static int featureIndex(int piece, int sq) { return piece * 64 + sq; }

    /** Aktive Merkmale einer Stellung, Rückgabe Anzahl. */
    public static int features(Board b, int[] out) {
        int n = 0;
        long occ = b.all;
        while (occ != 0) {
            int sq = Long.numberOfTrailingZeros(occ);
            occ &= occ - 1;
            out[n++] = featureIndex(b.mailbox[sq], sq);
        }
        return n;
    }

    /** Rohe Netzausgabe (≈ tanh-Raum, Weiß-Sicht) — für Training. hiddenOut darf null sein. */
    public float forwardRaw(int[] feats, int nf, float[] hiddenPre, float[] hiddenOut) {
        float[] acc = hiddenPre != null ? hiddenPre : new float[hidden];
        System.arraycopy(b1, 0, acc, 0, hidden);
        for (int i = 0; i < nf; i++) {
            int base = feats[i] * hidden;
            for (int h = 0; h < hidden; h++) acc[h] += w1[base + h];
        }
        float out = b2;
        for (int h = 0; h < hidden; h++) {
            float a = acc[h];
            a = a < 0 ? 0 : (a > 1 ? 1 : a);
            if (hiddenOut != null) hiddenOut[h] = a;
            out += a * w2[h];
        }
        return out;
    }

    /** Bewertung in Centipawns aus Sicht von Weiß. */
    public int evaluateWhite(Board b) {
        int[] feats = new int[32];
        int nf = features(b, feats);
        float raw = forwardRaw(feats, nf, null, null);
        return Math.round(raw * outScale);
    }

    // ------------------------------------------------------------------ Persistenz

    public void save(File f) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            out.write("SNN1".getBytes(StandardCharsets.US_ASCII));
            out.writeInt(hidden);
            for (float v : w1) out.writeFloat(v);
            for (float v : b1) out.writeFloat(v);
            for (float v : w2) out.writeFloat(v);
            out.writeFloat(b2);
            out.writeFloat(outScale);
        }
    }

    public static Network load(File f) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            byte[] magic = new byte[4];
            in.readFully(magic);
            if (!"SNN1".equals(new String(magic, StandardCharsets.US_ASCII)))
                throw new IOException("Kein Steinitz-Netz (Magic fehlt): " + f);
            int h = in.readInt();
            if (h <= 0 || h > 4096) throw new IOException("Ungültige Netzgröße: " + h);
            Network n = new Network(h);
            for (int i = 0; i < n.w1.length; i++) n.w1[i] = in.readFloat();
            for (int i = 0; i < h; i++) n.b1[i] = in.readFloat();
            for (int i = 0; i < h; i++) n.w2[i] = in.readFloat();
            n.b2 = in.readFloat();
            n.outScale = in.readFloat();
            return n;
        }
    }

}
