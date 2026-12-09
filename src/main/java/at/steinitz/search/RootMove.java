package at.steinitz.search;

/** Wurzelzug mit aktueller und vorheriger Bewertung sowie Hauptvariante. */
final class RootMove {
    final int move;
    int score = -Search.INF;
    int prevScore = -Search.INF;
    int selDepth;
    int[] pv;

    RootMove(int move) {
        this.move = move;
        this.pv = new int[]{move};
    }
}
