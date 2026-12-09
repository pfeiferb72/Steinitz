package at.steinitz.search;

/** Rückmeldungen der Suche (UCI-Ausgabe, GUI-Anzeige). Aufrufe erfolgen aus dem Such-Thread. */
public interface SearchListener {
    /** Fortschrittsinformation (entspricht einer UCI-"info"-Zeile). */
    default void onInfo(SearchInfo info) { }

    /** Freitext (UCI "info string"). */
    default void onString(String s) { }

    /** Suche beendet. ponder darf {@code Move.NONE} sein. */
    default void onBestMove(int best, int ponder) { }
}
