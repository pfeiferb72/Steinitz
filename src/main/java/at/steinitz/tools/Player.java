package at.steinitz.tools;

import at.steinitz.io.Game;

/** Spieler in Matches/Turnieren: interne Engine-Konfiguration oder externe UCI-Engine. */
public interface Player extends AutoCloseable {
    /** Zug + Bewertung aus Sicht des Ziehenden in cp ({@link Integer#MIN_VALUE} wenn unbekannt). */
    record MoveResult(int move, int score) { }

    String name();

    void newGame();

    /** Liefert den Zug für die aktuelle Stellung der Partie. Zeiten in ms (-1 = keine Uhr). */
    MoveResult think(Game game, long wtime, long btime, long winc, long binc);

    @Override default void close() { }
}
