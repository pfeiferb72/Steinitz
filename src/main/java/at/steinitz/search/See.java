package at.steinitz.search;

import at.steinitz.core.Board;
import at.steinitz.core.Move;

import static at.steinitz.core.Bits.*;
import static at.steinitz.core.Piece.*;

/** Static Exchange Evaluation: Materialbilanz der Schlagfolge auf dem Zielfeld. */
public final class See {
    private See() {}

    public static final int[] VALUE = {100, 320, 330, 500, 950, 20000};

    public static int see(Board b, int m) {
        if (Move.flag(m) == Move.CASTLE) return 0;
        int from = Move.from(m), to = Move.to(m);
        int[] gain = new int[34];
        int d = 0;
        int target = b.mailbox[to];
        int side = b.side;
        long occ = b.all;
        if (Move.flag(m) == Move.EN_PASSANT) {
            target = make(side ^ 1, PAWN);
            occ ^= bit(to + (side == WHITE ? -8 : 8));
        }
        gain[0] = target == NONE ? 0 : VALUE[type(target)];
        int aPiece = type(b.mailbox[from]);
        if (Move.isPromo(m)) {
            gain[0] += VALUE[Move.promo(m)] - VALUE[PAWN];
            aPiece = Move.promo(m);
        }
        long bishopsQueens = b.pieces[make(WHITE, BISHOP)] | b.pieces[make(BLACK, BISHOP)]
                | b.pieces[make(WHITE, QUEEN)] | b.pieces[make(BLACK, QUEEN)];
        long rooksQueens = b.pieces[make(WHITE, ROOK)] | b.pieces[make(BLACK, ROOK)]
                | b.pieces[make(WHITE, QUEEN)] | b.pieces[make(BLACK, QUEEN)];
        long attadef = b.attackersTo(to, occ);
        long fromSet = bit(from);
        do {
            d++;
            gain[d] = VALUE[aPiece] - gain[d - 1];
            if (Math.max(-gain[d - 1], gain[d]) < 0) break;
            attadef &= ~fromSet;
            occ &= ~fromSet;
            attadef |= (bishopAttacks(to, occ) & bishopsQueens) | (rookAttacks(to, occ) & rooksQueens);
            attadef &= occ;
            side ^= 1;
            fromSet = 0;
            long mine = attadef & b.occ[side];
            for (int t = PAWN; t <= KING; t++) {
                long bb = mine & b.pieces[make(side, t)];
                if (bb != 0) {
                    fromSet = bb & -bb;
                    aPiece = t;
                    break;
                }
            }
        } while (fromSet != 0 && d < 32);
        while (--d > 0) gain[d - 1] = -Math.max(-gain[d - 1], gain[d]);
        return gain[0];
    }
}
