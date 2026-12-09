package at.steinitz.io;

import at.steinitz.core.Board;
import at.steinitz.core.San;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** ECO-Klassifikation: bekannte Eröffnungen, Zugumstellung, deutsche Namen. */
class EcoTest {

    private static Board play(String san) {
        Board b = new Board();
        for (String t : san.trim().split("\\s+")) b.makeMove(San.parse(b, t));
        return b;
    }

    @Test
    void tableLoads() {
        assertTrue(Eco.table().size() > 3000, "Einträge: " + Eco.table().size());
    }

    @Test
    void classifiesKnownOpenings() {
        Eco.Entry kg = Eco.classify(play("e4 e5 f4"));
        assertEquals("C30", kg.eco());
        assertEquals("King's Gambit", kg.name());
        assertEquals("Königsgambit", kg.name("de"));
        Eco.Entry qg = Eco.classify(play("d4 d5 c4"));
        assertEquals("D06", qg.eco());
        assertEquals("Damengambit", qg.name("de"));
        Eco.Entry ruy = Eco.classify(play("e4 e5 Nf3 Nc6 Bb5"));
        assertEquals("C60", ruy.eco());
        assertTrue(ruy.name("de").startsWith("Spanische Partie"));
    }

    @Test
    void lastKnownPositionAndTransposition() {
        // nach dem Verlassen der Datenbank bleibt die zuletzt benannte Eröffnung erhalten
        Eco.Entry deep = Eco.classify(play("e4 e5 f4 a6 a3 a5 a4"));
        assertEquals("C30", deep.eco());
        // Zugumstellung: 1.c4 e6 2.d4 d5 3.Nc3 = Damengambit-Stellung
        Eco.Entry tr = Eco.classify(play("c4 e6 d4 d5 Nc3"));
        assertTrue(tr.eco().startsWith("D3"), "erwartet Abgelehntes Damengambit, war " + tr.eco() + " " + tr.name());
        assertNull(Eco.classify(new Board()));
    }
}
