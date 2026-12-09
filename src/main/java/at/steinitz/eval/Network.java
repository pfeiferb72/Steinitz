package at.steinitz.eval;

import at.steinitz.core.Board;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.SplittableRandom;

/**
 * Kleines NNUE-artiges Netz (768 sparse Eingaben → H versteckte Neuronen (Clipped ReLU) → 1 Ausgabe).
 * Eingabe: Figur (12) × Feld (64) aus Sicht von Weiß. Ausgabe: Bewertungs-Korrektur in Centipawns (Weiß-Sicht).
 * <p>Die Korrektur ist begrenzt: {@code korrektur = outScale · tanh(roh)}, d. h. höchstens ±outScale Centipawns
 * (Standard 100 = ein Bauer). So kann ein mit wenigen Daten trainiertes Netz die klassische Bewertung nur
 * nachjustieren, aber nicht überstimmen.
 * <p>Natives Dateiformat ".snn" (Steinitz Neural Net), Big-Endian:
 * Magic "SNN2" (begrenzt) bzw. "SNN1" (alt, unbegrenzt linear), int H, float[768*H] W1, float[H] b1, float[H] W2,
 * float b2, float outScale. Unveränderlich nach dem Laden und daher thread-sicher lesbar.
 */
public final class Network {
    /** Eingaben: 768 Figur-Feld-Merkmale + 1 Merkmal "Weiß am Zug" (nur SNN2). */
    public static final int INPUTS = 769;
    /** Merkmalsindex "Weiß am Zug". */
    public static final int STM_FEATURE = 768;
    /** Anzahl Eingaben dieses Netzes (768 bei alten SNN1-Netzen, sonst 769). */
    public final int inputs;
    public final int hidden;
    public final float[] w1;   // [input * hidden + h]
    public final float[] b1;
    public final float[] w2;
    public float b2;
    public float outScale = 100f;
    /** true = tanh-begrenzte Korrektur (SNN2), false = alte lineare Ausgabe (SNN1). */
    public boolean bounded = true;

    public Network(int hidden) { this(hidden, INPUTS); }

    public Network(int hidden, int inputs) {
        this.hidden = hidden;
        this.inputs = inputs;
        w1 = new float[inputs * hidden];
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
        Network n = new Network(hidden, inputs);
        System.arraycopy(w1, 0, n.w1, 0, w1.length);
        System.arraycopy(b1, 0, n.b1, 0, hidden);
        System.arraycopy(w2, 0, n.w2, 0, hidden);
        n.b2 = b2;
        n.outScale = outScale;
        n.bounded = bounded;
        return n;
    }

    public static int featureIndex(int piece, int sq) { return piece * 64 + sq; }

    /** Aktive Merkmale einer Stellung (Feld der Länge ≥ 33), Rückgabe Anzahl. */
    public static int features(Board b, int[] out) {
        int n = 0;
        if (b.side == 0) out[n++] = STM_FEATURE;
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
            if (feats[i] >= inputs) continue; // altes Netz ohne Zugrecht-Merkmal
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

    /** Korrektur in Centipawns aus der Rohausgabe. */
    public float correction(float raw) {
        return bounded ? outScale * (float) Math.tanh(raw) : raw * outScale;
    }

    /** Ableitung der Korrektur nach der Rohausgabe (für das Training). */
    public float correctionGrad(float raw) {
        if (!bounded) return outScale;
        float t = (float) Math.tanh(raw);
        return outScale * (1 - t * t);
    }

    /** Bewertung in Centipawns aus Sicht von Weiß. */
    public int evaluateWhite(Board b) {
        int[] feats = new int[33];
        int nf = features(b, feats);
        float raw = forwardRaw(feats, nf, null, null);
        return Math.round(correction(raw));
    }

    // ------------------------------------------------------------------ Persistenz

    public void save(File f) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            out.write((bounded ? "SNN2" : "SNN1").getBytes(StandardCharsets.US_ASCII));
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
            String m = new String(magic, StandardCharsets.US_ASCII);
            if (!m.equals("SNN1") && !m.equals("SNN2"))
                throw new IOException("Kein Steinitz-Netz (Magic fehlt): " + f);
            int h = in.readInt();
            if (h <= 0 || h > 4096) throw new IOException("Ungültige Netzgröße: " + h);
            Network n = new Network(h, m.equals("SNN2") ? INPUTS : 768);
            for (int i = 0; i < n.w1.length; i++) n.w1[i] = in.readFloat();
            for (int i = 0; i < h; i++) n.b1[i] = in.readFloat();
            for (int i = 0; i < h; i++) n.w2[i] = in.readFloat();
            n.b2 = in.readFloat();
            n.outScale = in.readFloat();
            n.bounded = m.equals("SNN2");
            if (!Float.isFinite(n.outScale) || n.outScale < 0 || n.outScale > 2000) throw new IOException("Ungültiger Skalierungsfaktor im Netz: " + f);
            return n;
        }
    }

}
