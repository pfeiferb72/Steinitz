# Testbericht – STEINITZ 1.0.0

Datum: 09.12.2026 · Umgebung: Linux-VM, **2 CPU-Kerne**, 7 GB RAM, OpenJDK 21.0.13.
Die Tests liefen zweifach: lokal mit einem API-kompatiblen Runner (Maven Central war in der Entwicklungsumgebung gesperrt)
und mit **`mvn verify` in der GitHub-Actions-CI auf Ubuntu, Windows und macOS: 47/47 bestanden** (Lauf 48258927913).
Dort ebenfalls grün: Perft(6) (1,24 s, 96 Mio. Blätter/s), UCI-Rauchtest mit `steinitz-engine.jar`, SMP-Messreihe.

## 1. Unit- und Integrationstests (47/47 bestanden)

| Test | Laufzeit |
|---|---|
| PolyglotBookTest.lookupAndWeightedPick | 565 ms |
| PolyglotBookTest.castlingIsKingTakesRook | 1 ms |
| PolyglotBookTest.corruptFilesGiveClearErrors | 3 ms |
| PerftTest.perftSuite | 872 ms |
| PerftTest.perft6StartPosition | 1298 ms |
| RulesTest.castlingRightsLostAfterRookMove | 0 ms |
| RulesTest.cannotCastleThroughCheck | 0 ms |
| RulesTest.castlingMovesRook | 0 ms |
| RulesTest.enPassantCaptureAndPin | 0 ms |
| RulesTest.promotions | 5 ms |
| RulesTest.drawRules | 1 ms |
| RulesTest.sanRoundTripAndDisambiguation | 0 ms |
| RulesTest.fenRoundTripAndValidation | 1 ms |
| RulesTest.polyglotZobristVectors | 0 ms |
| SyzygyTest.wdlAndDtzMatchReference | 20 ms |
| SyzygyTest.missingTablesFailGracefully | 1 ms |
| SyzygyTest.corruptTableDoesNotCrash | 1 ms |
| PluginTest.pluginIsLoadedAndApplied | 7 ms |
| PgnTest.parseMultipleGamesWithCommentsAndVariations | 21 ms |
| PgnTest.roundTrip | 9 ms |
| PgnTest.illegalMoveIsReported | 6 ms |
| PgnTest.undoRedoAndBranching | 0 ms |
| PgnTest.checkmateSetsResult | 0 ms |
| RlTest.networkSaveLoadRoundTrip | 23 ms |
| RlTest.trainerReducesLoss | 71 ms |
| RlTest.selfPlayIsReproducible | 477 ms |
| RlTest.pipelineRunsEndToEnd | 1101 ms |
| SearchTest.movetimeRespected | 254 ms |
| SearchTest.ttPackingRoundTrip | 0 ms |
| SearchTest.deterministicSingleThread | 37 ms |
| SearchTest.stopIsResponsive | 210 ms |
| SearchTest.lazySmpStressNoDeadlock | 371 ms |
| SearchTest.findsMates | 58 ms |
| SearchTest.multiPvReportsDistinctLines | 8 ms |
| SearchTest.limitStrengthStillLegal | 8 ms |
| SearchTest.seeBasics | 0 ms |
| ToolsTest.matchPlaysAllGames | 199 ms |
| ToolsTest.eloStats | 0 ms |
| ToolsTest.fitEloOrdersPlayers | 4 ms |
| ToolsTest.detectsBlunder | 65 ms |
| UciSessionTest.handshakeAndOptions | 138 ms |
| UciSessionTest.positionAndGoDepth | 47 ms |
| UciSessionTest.fenPositionAndMate | 55 ms |
| UciSessionTest.infiniteRequiresStop | 37 ms |
| UciSessionTest.errorsAreReportedNotFatal | 36 ms |
| UciSessionTest.ponderAndPonderhit | 142 ms |
| UciSessionTest.tcpServerLoopbackOnly | 2 ms |

## 2. Perft (Korrektheit und Geschwindigkeit des Zuggenerators)

21 Stellungen (6 aus dem Chess Programming Wiki, 1 gespiegelte, 14 aus Zufallspartien mit python-chess als Referenz),
Tiefe 1–6: **alle exakt** (`PerftTest`). Nach jedem Lauf wird geprüft, dass Make/Unmake die Stellung unverändert zurücklässt.

| Messung | Ergebnis |
|---|---|
| Perft(6) Grundstellung = 119 060 324 | 0,77 s (unbelastet) bzw. 1,9 s (parallel zu anderen Messungen) |
| Zuggenerator-Durchsatz | 62–155 Mio. Blätter/s (Bulk-Counting, 1 Kern) |
| Zusätzlich: Polyglot-Zobrist | 2 414 Stellungen aus 200 Zufallspartien identisch zu python-chess; Testvektoren der Polyglot-Spezifikation |
| SAN | Erzeugen/Parsen für alle Züge derselben 200 Partien verlustfrei |

## 3. UCI-Konformität

Automatisierte Protokolltests (`UciSessionTest`): Handshake und Optionen, `position startpos/fen … moves`,
`go depth/mate/infinite/ponder`, `stop`, `ponderhit`, `isready` während der Suche, Fehlerfälle (fehlende Dateien,
illegale Züge, unbekannte Befehle) ohne Absturz, Ablehnung von LAN-Bindung ohne Passwort.
Manueller Durchlauf mit Eröffnungsbuch (`performance.bin`), Syzygy (3–4 Steine) und MultiPV erfolgreich.

**Offen:** Kommunikationsaufzeichnung mit Cute Chess (Werkzeug in der Umgebung nicht verfügbar).
Vorschlag: `cutechess-cli -engine cmd=scripts/steinitz-uci.sh proto=uci -engine cmd=… -each tc=10+0.1 -games 100 -debug`.

## 4. Endspieldatenbank (Syzygy)

Referenz: python-chess 2.0 (Implementierung von Ronald de Man) mit identischen Tabellendateien
(statt Stockfish, das in der Umgebung nicht verfügbar war).

| Prüfung | Ergebnis |
|---|---|
| Zufallsstellungen über alle 35 verfügbaren 3-/4-Steiner-Tabellen + e.p.-Sonderfälle | **1 403 / 1 403 identisch** (WDL und DTZ), 0,65 s |
| Unit-Test (25 Stellungen, 3-Steiner) | bestanden |
| Defekte/fehlende Tabellen | Klartextfehler, Engine spielt weiter |

**Offen:** 5- bis 7-Steiner (Tabellen nicht verfügbar). Der Code deckt die Kodierungspfade ab, sie sind aber ungetestet.

## 5. SMP-Skalierung (Lazy SMP)

Benchmark-Suite: 12 feste Stellungen, Tiefe 10, jede Stellung mit leerer Hash-Tabelle (`--smp 10`).

| 1 | 847 | 374850 | 442561 | 1.00 | 1.00 |
| 2 | 718 | 489027 | 681096 | 1.18 | 1.54 |
| 4 | 633 | 603044 | 952676 | 1.34 | 2.15 |
| 8 | 646 | 798656 | 1236309 | 1.31 | 2.79 |
Prozessorkerne verfügbar: 2, Java 21.0.13.1, Tiefe 10, 12 Stellungen
| Threads | Zeit (ms) | Knoten | NPS | Speedup (Zeit) | NPS-Faktor |
|---|---|---|---|---|---|
| 1 | 847 | 374850 | 442561 | 1.00 | 1.00 |
| 2 | 718 | 489027 | 681096 | 1.18 | 1.54 |
| 4 | 633 | 603044 | 952676 | 1.34 | 2.15 |
| 8 | 646 | 798656 | 1236309 | 1.31 | 2.79 |

Bewertung: Die Maschine hat nur 2 Kerne – Messwerte für 4 und 8 Threads sind daher nicht aussagekräftig.

Messung im **CI-Runner mit 4 Kernen** (ubuntu-latest, Tiefe 11, mit JIT-Aufwärmlauf, CI-Lauf 48259193673):

| Threads | Zeit (ms) | Knoten | NPS | Speedup (Zeit) | NPS-Faktor |
|---|---|---|---|---|---|
| 1 | 766 | 671388 | 876485 | 1.00 | 1.00 |
| 2 | 504 | 791580 | 1570595 | 1.52 | 1.79 |
| 4 | 455 | 1105204 | 2429019 | 1.68 | 2.77 |
| 8 | 450 | 1397026 | 3104502 | 1.70 | 3.54 |

Ergebnis: **1,68× bei 4 Threads – das Pflichtenheftziel (≥ 2,0×) ist nicht erreicht.** Die Knotenrate skaliert gut
(2,8×), aber Lazy SMP setzt die zusätzliche Rechenleistung noch nicht ausreichend in Zeitgewinn bis zur Zieltiefe um.
(Ein erster Lauf ohne Aufwärmen zeigte 2,58×; dieser Wert war durch die JIT-Kompilierung im 1-Thread-Lauf verfälscht.)
Ansatzpunkte: stärkere Diversifizierung der Helfer-Threads, Tiefenabstimmung über die TT, Messung bei größerer Tiefe
(Lazy SMP skaliert bei längeren Suchen typischerweise besser).

## 6. Suche und Taktik

Matt in 1–3 (u. a. Damenopfer `Qg6!!`, Matt in 2) werden gefunden. Im Test fiel auf, dass Late-Move-Pruning,
Futility- und Delta-Pruning schachgebende Züge verwerfen konnten; behoben (schachgebende Züge werden nie beschnitten),
zusätzlich Matt-Drohungs-Erkennung über den Nullzug. Danach wird das Damenopfer nach ca. 13 000 Knoten gefunden.

Durchsatz: ca. 0,37–0,50 Mio. Knoten/s je Thread (`--bench 10`: 374 850 Knoten, 12 Stellungen, ~1 s).

## 7. Turnier und Spielstärke-Begrenzung

Rundenturnier (je 8 Partien, 50 ms/Zug, 2 parallel): Steinitz (volle Stärke) 16/16 gegen Steinitz-Elo-2000 und -1400;
Elo-2000 gegen Elo-1400 8/8. Die Stärkeregelung wirkt in der richtigen Richtung, die Elo-Skala ist **nicht kalibriert**.

## 8. Reinforcement Learning

Lauf: 3 Generationen × 24 Selbstspielpartien, 1 500 Knoten/Zug, Gating 24 Partien, 2 Threads, Seed 7 (26 s):

| Gen | Partien | Stellungen | Train-Loss | Valid-Loss | Elo-Δ (±95 %) | Übernommen | Elo kumuliert |
|---|---|---|---|---|---|---|---|
| 1 | 24 | 1860 | 0.03957 | 0.03553 | -0.0 ± 125.6 | nein | +0.0 |
| 2 | 24 | 2044 | 0.03007 | 0.02387 | -279.6 ± 194.6 | nein | +0.0 |
| 3 | 24 | 2138 | 0.02443 | 0.02240 | -231.9 ± 217.7 | nein | +0.0 |

Bewertung: Die Pipeline läuft vollständig und reproduzierbar (Seed → identische Partien, Test `selfPlayIsReproducible`);
der Validierungsverlust sinkt; das Gating verwirft die mit sehr wenig Daten trainierten, schwächeren Kandidaten korrekt.
**Offen:** Nachweis eines Stärkegewinns nach Pflichtenheft 6.5 (≥ 1 000 Partien, 95 % Konfidenz). Dafür sind
deutlich längere Läufe nötig (Richtwert: ≥ 20 Generationen × 512 Partien), danach
`--train --validate training/best.snn classical --games 1000`.

## 9. GUI

Smoke-Tests unter Xvfb mit Bildschirmfotos (2D, 3D, Analysemodus, Partie Mensch gegen Engine: Zug per simulierter
Mauseingabe, Engine antwortet, Uhren/Zugliste/Status korrekt). TestFX entfällt, da Swing statt JavaFX.
**Offen:** manueller Plattformtest unter Windows und macOS.
