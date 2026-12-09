package at.steinitz.eval;

import at.steinitz.core.Board;

/**
 * Plugin-Schnittstelle für eigene Bewertungsterme (Pflichtenheft K-03).
 * Implementierungen werden per {@link java.util.ServiceLoader} gefunden: Jar mit
 * {@code META-INF/services/at.steinitz.eval.EvalPlugin} in den Klassenpfad legen, z. B.
 * {@code java -cp steinitz.jar:mein-plugin.jar at.steinitz.Steinitz --uci}.
 * Implementierungen müssen zustandslos bzw. thread-sicher sein (Aufruf aus allen Such-Threads).
 */
public interface EvalPlugin {
    /** Anzeigename (erscheint in "info string"). */
    String name();

    /** Zusätzlicher Bewertungsbeitrag in Centipawns aus Sicht von Weiß. */
    int evaluateWhite(Board board);
}
