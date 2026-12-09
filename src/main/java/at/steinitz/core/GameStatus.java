package at.steinitz.core;

/** Partiestatus einer Stellung inklusive aller Remisregeln. */
public enum GameStatus {
    ONGOING("*"), WHITE_MATES("1-0"), BLACK_MATES("0-1"), STALEMATE("1/2-1/2"),
    FIFTY_MOVES("1/2-1/2"), THREEFOLD("1/2-1/2"), INSUFFICIENT("1/2-1/2");

    public final String result;

    GameStatus(String result) { this.result = result; }

    public boolean isOver() { return this != ONGOING; }

    public static GameStatus of(Board b) {
        int[] buf = new int[256];
        if (b.generateLegal(buf) == 0) {
            if (b.inCheck()) return b.side == Piece.WHITE ? BLACK_MATES : WHITE_MATES;
            return STALEMATE;
        }
        if (b.isInsufficientMaterial()) return INSUFFICIENT;
        if (b.isFiftyMoveDraw()) return FIFTY_MOVES;
        if (b.isRepetition(2)) return THREEFOLD;
        return ONGOING;
    }

    public String describeDe() {
        return switch (this) {
            case ONGOING -> "Partie läuft";
            case WHITE_MATES -> "Schachmatt – Weiß gewinnt";
            case BLACK_MATES -> "Schachmatt – Schwarz gewinnt";
            case STALEMATE -> "Patt – Remis";
            case FIFTY_MOVES -> "50-Züge-Regel – Remis";
            case THREEFOLD -> "Dreifache Stellungswiederholung – Remis";
            case INSUFFICIENT -> "Tote Stellung (ungenügendes Material) – Remis";
        };
    }

    public String describeEn() {
        return switch (this) {
            case ONGOING -> "Game in progress";
            case WHITE_MATES -> "Checkmate – White wins";
            case BLACK_MATES -> "Checkmate – Black wins";
            case STALEMATE -> "Stalemate – draw";
            case FIFTY_MOVES -> "Fifty-move rule – draw";
            case THREEFOLD -> "Threefold repetition – draw";
            case INSUFFICIENT -> "Dead position (insufficient material) – draw";
        };
    }
}
