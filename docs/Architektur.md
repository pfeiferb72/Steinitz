# Architektur – STEINITZ

## Komponenten

```mermaid
flowchart TB
    subgraph Frontend
        GUI[gui: Swing/Java2D<br/>2D/3D-Brett, Partie, Analyse, Dialoge]
    end
    subgraph Core
        CORE[core: Bitboards, Zuggenerator,<br/>SAN/FEN, Perft, Remisregeln]
        SEARCH[search: PVS + Lazy SMP,<br/>TT, Zeitmanagement, MultiPV]
        EVAL[eval: klassisch + Netz,<br/>Plugins]
        RL[rl: Selbstspiel, Training,<br/>Gating, Dashboard]
        BOOK[book: Polyglot]
        EGTB[egtb: Syzygy WDL/DTZ]
    end
    subgraph Integration
        UCI[uci: stdin/stdout + TCP]
        IO[io: PGN/FEN, Partie]
        TOOLS[tools: Turnier, Match, Analyse, Bench]
    end
    GUI --> SEARCH
    GUI --> IO
    GUI --> TOOLS
    UCI --> SEARCH
    SEARCH --> CORE
    SEARCH --> EVAL
    SEARCH --> BOOK
    SEARCH --> EGTB
    RL --> SEARCH
    RL --> EVAL
    RL --> TOOLS
    TOOLS --> SEARCH
```

Die GUI spricht die Suche direkt über die Java-API an (keine Prozessgrenze); externe Frontends nutzen UCI.
Damit ist die Engine auch als Bibliothek einbettbar (Pflichtenheft 3.3, Punkt 3):

```java
Search engine = new Search(new Evaluator(), 256);   // Hash in MB
engine.setThreads(4);
Search.SearchResult r = engine.search(new Board(fen), SearchLimits.movetime(1000));
String best = Move.uci(r.bestMove());
```

## Pakete

| Paket | Klassen (Auswahl) | Aufgabe |
|---|---|---|
| `core` | `Board`, `Bits`, `Move`, `Piece`, `San`, `Perft`, `GameStatus` | Brett (12 Bitboards + Mailbox), Magic Bitboards (zur Laufzeit mit festem Seed gesucht), legaler Generator mit Fesselungs-/Schachmasken, Make/Unmake mit Undo-Stapel, Polyglot-Zobrist |
| `search` | `Search`, `Worker`, `TranspositionTable`, `See`, `TbRoot` | Steuerung, Lazy-SMP-Worker, lock-freie TT (XOR-Verfahren, 2er-Cluster, Segmente bis 64 GB), SEE, DTZ-Wurzelauswahl |
| `eval` | `Evaluator`, `Network`, `EvalPlugin` | Tapered Eval (Material, PST, Mobilität, Bauernstruktur, Freibauern, Königssicherheit, Läuferpaar, Türme), Netz-Korrektur, Plugins |
| `book` | `PolyglotBook` | memory-mapped, binäre Suche, Rochade-Umkodierung |
| `egtb` | `Syzygy`, `Tablebase` | WDL/DTZ-Prober, Dateien > 2 GB in 1-GB-Segmenten |
| `uci` | `UciSession`, `UciTcpServer` | Protokoll, Optionen, TCP mit Loopback-/Passwortschutz |
| `io` | `Game`, `Pgn` | Partie mit Cursor (Undo/Redo), PGN-Parser/Writer |
| `rl` | `Trainer`, `SelfPlay`, `NetTrainer`, `Sample`, `MetricsServer` | RL-Pipeline |
| `tools` | `Match`, `Tournament`, `EloStats`, `Analysis`, `Bench`, `EnginePlayer`, `UciEnginePlayer`, `Openings` | Matches, Turniere, Statistik, Partieanalyse |
| `gui` | `SteinitzApp`, `Board2D`, `Board3D`, `Dialogs`, `EvalGraph`, `Theme`, `PieceRenderer` | Oberfläche |

## Suche im Detail

- **Iterative Deepening** mit Aspiration Windows ab Tiefe 5; Tiefe 1 wird immer vollständig gerechnet (sinnvoller Zug auch bei sofortigem `stop`).
- **Lazy SMP:** Jeder Thread hat eine eigene Brettkopie, Killer-/History-/Countermove-Tabellen und durchsucht dieselbe Wurzel; Diversifizierung über versetzte Starttiefen und übersprungene Tiefen. Gemeinsam ist nur die TT. Ergebnis: Haupt-Thread, außer ein Helfer hat eine tiefere Iteration mit mindestens gleich guter Bewertung abgeschlossen.
- **Pruning/Reduktionen:** Nullzug (R = 3 + d/4 + …), Reverse Futility (d ≤ 6), Razoring (d ≤ 2), Late Move Pruning, Futility, SEE-Pruning, LMR (logarithmische Tabelle), IIR. Schachgebende Züge werden nie beschnitten; Matt-Drohung aus dem Nullzug verringert die Reduktion.
- **Ruhesuche:** Schläge/Umwandlungen nach MVV-LVA, Delta- und SEE-Pruning, im Schach alle Ausweichzüge.
- **Endspieldatenbank:** WDL-Abfrage im Baum (nach Schlag/Bauernzug, ohne Rochaderechte), an der Wurzel DTZ-basierte Zugwahl unter Beachtung der 50-Züge-Regel.
- **Zeitmanagement:** weiches Limit `Zeit/30 + 0,75·Inkrement` (bzw. `movestogo`), hartes Limit ≤ 40 % der Restzeit; Verlängerung bei instabilem besten Zug oder Bewertungsabfall.
- **Spielstärke-Begrenzung:** Knoten- und Tiefenlimit abhängig von `UCI_Elo`, intern MultiPV 4, Zugwahl per Softmax mit Elo-abhängiger Temperatur und maximalem Verlust.

## Neuronales Netz und RL

Netz: 768 Eingaben (12 Figurtypen × 64 Felder, Sicht Weiß) → H Neuronen (Clipped ReLU) → 1 Ausgabe, multipliziert mit
`outScale` (400) als Centipawn-Korrektur zur klassischen Bewertung. Dateiformat `.snn` (Magic `SNN1`, Big-Endian Floats).

Training: Ziel `λ · Ausgang + (1 − λ) · sigmoid(Suchbewertung/400)`, Vorhersage `sigmoid((klassisch + Netz)/400)`,
MSE-Verlust, Adam, Mini-Batches, Replay-Puffer der letzten Generationen. Gating: Match Kandidat gegen Champion bei festen
Knoten; Übernahme, wenn die Elo-Differenz den Schwellwert überschreitet. Alle Seeds sind pro Partie abgeleitet,
dadurch reproduzierbar unabhängig von der Parallelität.

## Nebenläufigkeit und Thread-Sicherheit

- `Board` ist nicht thread-sicher; jede Suche/jeder Worker arbeitet auf Kopien.
- `Evaluator`, `Network` (nach dem Laden), `PolyglotBook`, `Syzygy` (Initialisierung je Tabelle synchronisiert) sind von mehreren Threads nutzbar.
- `TranspositionTable` ist lock-frei; zerrissene Einträge werden per XOR-Prüfung verworfen.
- UCI-Ausgaben sind über den Ausgabestrom synchronisiert; GUI-Aktualisierungen laufen über `SwingUtilities.invokeLater`.
