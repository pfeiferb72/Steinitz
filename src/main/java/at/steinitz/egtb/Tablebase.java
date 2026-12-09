package at.steinitz.egtb;

import at.steinitz.core.Board;

/** Abstraktion einer Endspieldatenbank für die Suche. */
public interface Tablebase {
    int FAIL = Integer.MIN_VALUE;

    /** Größte Steinzahl (inkl. Könige), für die Tabellen geladen sind; 0 = keine. */
    int maxPieces();

    /** WDL aus Sicht der Partei am Zug: -2 Verlust, -1 "blessed loss", 0 Remis, 1 "cursed win", 2 Gewinn; {@link #FAIL} wenn nicht verfügbar. */
    int probeWdl(Board b);

    /** DTZ (Distance to Zeroing, in Halbzügen, mit Vorzeichen); {@link #FAIL} wenn nicht verfügbar. */
    int probeDtz(Board b);

    /** Anzahl erfolgreicher Abfragen (für UCI tbhits). */
    long hits();
}
