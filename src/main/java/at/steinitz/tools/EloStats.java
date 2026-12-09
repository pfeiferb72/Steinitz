package at.steinitz.tools;

import java.util.Locale;

/** Elo-Statistik eines Matches (Sicht von Spieler A): Elo-Differenz, 95-%-Konfidenzintervall, LOS, SPRT. */
public record EloStats(int wins, int draws, int losses) {

    public int games() { return wins + draws + losses; }

    public double score() { return games() == 0 ? 0.5 : (wins + 0.5 * draws) / games(); }

    public static double eloFromScore(double s) {
        s = Math.max(1e-6, Math.min(1 - 1e-6, s));
        return -400 * Math.log10(1 / s - 1);
    }

    public static double scoreFromElo(double elo) { return 1 / (1 + Math.pow(10, -elo / 400)); }

    public double elo() { return eloFromScore(score()); }

    /** Varianz des Partieergebnisses (trinomial). */
    public double variance() {
        int n = games();
        if (n == 0) return 0.25;
        double s = score();
        double w = wins / (double) n, d = draws / (double) n, l = losses / (double) n;
        return w * Math.pow(1 - s, 2) + d * Math.pow(0.5 - s, 2) + l * Math.pow(s, 2);
    }

    /** Halbe Breite des 95-%-Konfidenzintervalls in Elo. */
    public double errorMargin95() {
        int n = games();
        if (n == 0) return Double.POSITIVE_INFINITY;
        double se = Math.sqrt(variance() / n);
        double s = score();
        return (eloFromScore(s + 1.959964 * se) - eloFromScore(s - 1.959964 * se)) / 2;
    }

    /** Untergrenze des 95-%-Konfidenzintervalls. */
    public double eloLower95() {
        int n = games();
        if (n == 0) return Double.NEGATIVE_INFINITY;
        return eloFromScore(score() - 1.959964 * Math.sqrt(variance() / n));
    }

    /** Likelihood of Superiority. */
    public double los() {
        if (wins + losses == 0) return 0.5;
        return 0.5 * (1 + erf((wins - losses) / Math.sqrt(2.0 * (wins + losses))));
    }

    /** Log-Likelihood-Ratio für SPRT(elo0, elo1) (Normal-Approximation). */
    public double llr(double elo0, double elo1) {
        int n = games();
        double var = variance();
        if (n == 0 || var <= 0) return 0;
        double s0 = scoreFromElo(elo0), s1 = scoreFromElo(elo1);
        return n * (s1 - s0) * (2 * score() - s0 - s1) / (2 * var);
    }

    /** SPRT-Entscheidung: +1 H1 angenommen, -1 H0 angenommen, 0 offen. */
    public int sprt(double elo0, double elo1, double alpha, double beta) {
        double llr = llr(elo0, elo1);
        if (llr >= Math.log((1 - beta) / alpha)) return 1;
        if (llr <= Math.log(beta / (1 - alpha))) return -1;
        return 0;
    }

    static double erf(double x) {
        double t = 1 / (1 + 0.3275911 * Math.abs(x));
        double y = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-x * x);
        return x >= 0 ? y : -y;
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "+%d =%d -%d (%d Partien), Score %.1f%%, Elo %+.1f ± %.1f, LOS %.1f%%",
                wins, draws, losses, games(), 100 * score(), elo(), errorMargin95(), 100 * los());
    }
}
