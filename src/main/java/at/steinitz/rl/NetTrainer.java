package at.steinitz.rl;

import at.steinitz.eval.Network;

import java.util.List;
import java.util.SplittableRandom;

/**
 * Gradientenabstieg (AdamW: Adam mit entkoppelter Gewichtsdämpfung, Mini-Batches) für das {@link Network}.
 * Das Netz lernt eine begrenzte Korrektur der klassischen Bewertung:
 * p = sigmoid((klassisch + outScale·tanh(roh)) / K), Verlust = MSE(p, Ziel).
 */
public final class NetTrainer {
    public static final double K = 400.0;

    private final Network net;
    private final float lr;
    private final float weightDecay;
    private final float[] mW1, vW1, mB1, vB1, mW2, vW2;
    private float mB2, vB2;
    private int step;
    private static final float BETA1 = 0.9f, BETA2 = 0.999f, EPS = 1e-8f;

    public NetTrainer(Network net, float lr) { this(net, lr, 1e-4f); }

    public NetTrainer(Network net, float lr, float weightDecay) {
        this.net = net;
        this.lr = lr;
        this.weightDecay = weightDecay;
        mW1 = new float[net.w1.length];
        vW1 = new float[net.w1.length];
        mB1 = new float[net.hidden];
        vB1 = new float[net.hidden];
        mW2 = new float[net.hidden];
        vW2 = new float[net.hidden];
    }

    static double sigmoid(double x) { return 1 / (1 + Math.exp(-x)); }

    /** Mittlerer Verlust über einen Datensatz (ohne Training). */
    public double loss(List<Sample> data, float lambda) {
        if (data.isEmpty()) return 0;
        double sum = 0;
        for (Sample s : data) {
            double p = predict(s);
            double d = p - s.target(lambda);
            sum += d * d;
        }
        return sum / data.size();
    }

    public double predict(Sample s) {
        float raw = net.forwardRaw(s.features(), s.features().length, null, null);
        return sigmoid((s.classical() + net.correction(raw)) / K);
    }

    /** Trainiert eine Epoche, liefert den mittleren Trainingsverlust. */
    public double epoch(List<Sample> data, float lambda, int batchSize, SplittableRandom rnd) {
        int n = data.size();
        int[] idx = new int[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        for (int i = n - 1; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            int t = idx[i]; idx[i] = idx[j]; idx[j] = t;
        }
        int h = net.hidden;
        float[] gW1 = new float[net.w1.length];
        float[] gB1 = new float[h];
        float[] gW2 = new float[h];
        float[] pre = new float[h];
        float[] act = new float[h];
        boolean[] touched = new boolean[net.inputs];
        double total = 0;
        for (int start = 0; start < n; start += batchSize) {
            int end = Math.min(n, start + batchSize);
            float gB2 = 0;
            java.util.Arrays.fill(gB1, 0);
            java.util.Arrays.fill(gW2, 0);
            java.util.Arrays.fill(touched, false);
            for (int k = start; k < end; k++) {
                Sample s = data.get(idx[k]);
                int[] f = s.features();
                float raw = net.forwardRaw(f, f.length, pre, act);
                double p = sigmoid((s.classical() + net.correction(raw)) / K);
                double t = s.target(lambda);
                double d = p - t;
                total += d * d;
                // dL/draw
                float g = (float) (2 * d * p * (1 - p) * net.correctionGrad(raw) / K);
                gB2 += g;
                for (int j = 0; j < h; j++) {
                    gW2[j] += g * act[j];
                    if (pre[j] > 0 && pre[j] < 1) {
                        float gh = g * net.w2[j];
                        gB1[j] += gh;
                        for (int fi : f) if (fi < net.inputs) gW1[fi * h + j] += gh;
                    }
                }
                for (int fi : f) if (fi < net.inputs) touched[fi] = true;
            }
            float inv = 1f / (end - start);
            step++;
            float bc1 = 1 - (float) Math.pow(BETA1, step), bc2 = 1 - (float) Math.pow(BETA2, step);
            for (int fi = 0; fi < net.inputs; fi++) {
                if (!touched[fi]) continue;
                int base = fi * h;
                for (int j = 0; j < h; j++) {
                    int i = base + j;
                    float gr = gW1[i] * inv;
                    gW1[i] = 0;
                    mW1[i] = BETA1 * mW1[i] + (1 - BETA1) * gr;
                    vW1[i] = BETA2 * vW1[i] + (1 - BETA2) * gr * gr;
                    net.w1[i] -= lr * ((mW1[i] / bc1) / ((float) Math.sqrt(vW1[i] / bc2) + EPS) + weightDecay * net.w1[i]);
                }
            }
            for (int j = 0; j < h; j++) {
                float gr = gB1[j] * inv;
                mB1[j] = BETA1 * mB1[j] + (1 - BETA1) * gr;
                vB1[j] = BETA2 * vB1[j] + (1 - BETA2) * gr * gr;
                net.b1[j] -= lr * (mB1[j] / bc1) / ((float) Math.sqrt(vB1[j] / bc2) + EPS);
                gr = gW2[j] * inv;
                mW2[j] = BETA1 * mW2[j] + (1 - BETA1) * gr;
                vW2[j] = BETA2 * vW2[j] + (1 - BETA2) * gr * gr;
                net.w2[j] -= lr * ((mW2[j] / bc1) / ((float) Math.sqrt(vW2[j] / bc2) + EPS) + weightDecay * net.w2[j]);
            }
            float gr = gB2 * inv;
            mB2 = BETA1 * mB2 + (1 - BETA1) * gr;
            vB2 = BETA2 * vB2 + (1 - BETA2) * gr * gr;
            net.b2 -= lr * (mB2 / bc1) / ((float) Math.sqrt(vB2 / bc2) + EPS);
        }
        return n == 0 ? 0 : total / n;
    }
}
