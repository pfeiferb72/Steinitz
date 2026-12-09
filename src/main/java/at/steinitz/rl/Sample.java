package at.steinitz.rl;

import at.steinitz.core.Board;
import at.steinitz.eval.Evaluator;
import at.steinitz.eval.Network;

/**
 * Trainingsbeispiel: aktive Netzmerkmale, klassische Bewertung (Weiß-Sicht, cp),
 * Suchbewertung (Weiß-Sicht, cp, Bootstrapping-Signal) und Partieausgang (Weiß-Sicht: 1 / 0.5 / 0).
 */
public record Sample(int[] features, int classical, int searchScore, float outcome) {

    public static Sample of(Board b, Evaluator classicalEval, int searchScoreWhite, float outcomeWhite) {
        int[] f = new int[33];
        int n = Network.features(b, f);
        return new Sample(java.util.Arrays.copyOf(f, n), classicalEval.classicalWhite(b), searchScoreWhite, outcomeWhite);
    }

    /** Zielwert im Wahrscheinlichkeitsraum: λ·Ausgang + (1-λ)·sigmoid(Suche). */
    public float target(float lambda) {
        float s = (float) NetTrainer.sigmoid(Math.max(-2000, Math.min(2000, searchScore)) / NetTrainer.K);
        return lambda * outcome + (1 - lambda) * s;
    }
}
