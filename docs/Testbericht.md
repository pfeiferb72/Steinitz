# Testbericht – STEINITZ 1.4.1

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
Elo-2000 gegen Elo-1400 8/8. Bis 1.3 war die Elo-Skala nicht kalibriert; Kalibrierung ab 1.4 siehe Abschnitt 10.

## 10. Spielstärke (Version 1.4)

Referenz: **Stockfish 11** (klassische Bewertung, aus dem Quellcode gebaut), dessen `UCI_Elo` auf die CCRL-Skala geeicht ist.
Stockfish wird nur als externes Messwerkzeug und als Lehrer für die Trainingsdaten verwendet, nicht mitgeliefert.
Bedenkzeit 10 s + 0,1 s (A/B-Tests 8 s + 0,08 s), 1 Thread, 40 Eröffnungen mit Farbwechsel, 2 Partien parallel.

**Ausgangslage 1.3:** volle Stärke 2674 ± 94 (gegen SF 2850) bzw. 2359 ± 83 (gegen SF 2400); Einstellung „1500“ spielte
wie ca. 1260 (−241 gegen SF 1500, 20 Partien). Der Eindruck des Auftraggebers, die Stufen seien zu schwach, war richtig.

**Verbesserungen (A/B, 200 Partien je Test):**

| Test | Ergebnis | Elo |
|---|---|---|
| 1.4 gegen 1.3 | +119 =48 −33 (71,5 %) | **+160 ± 45** |
| 1.4 gegen 1.4 mit alter Suche | +63 =104 −33 (57,5 %) | **+53 ± 33** (Anteil der Suche) |

- *Bewertung:* 588 Parameter (Material, Figurentabellen, Mobilitätstabellen, Freibauern, Königssicherheit, Drohungen,
  hängende Figuren, Vorposten, sichere Schachs, Raum …) mit Texel-Tuning abgestimmt: 395 000 ruhige Stellungen aus
  Selbstpartien, Zielwert 0,75 · σ(Stockfish-11-Bewertung, Tiefe 9) + 0,25 · Partieergebnis, Adam, Glättung der Tabellen.
  Validierungsfehler 0,0292 → 0,0233.
- *Suche:* singuläre Erweiterung (mit Multi-Cut) und Fortsetzungs-History (1 und 2 Halbzüge zurück) für Zugsortierung und LMR.

**Rochade (1.4.1):** Rückmeldung des Auftraggebers „rochiert nicht mehr so gerne“. Befund: getunte Königstabelle e1 (+29) > g1 (+24).
Korrektur: Königstabelle im Mittelspiel handgesetzt, übrige Parameter neu getunt (Validierungsfehler 0,02325 statt 0,02330).
Selbstpartien aus 40 Eröffnungen (Anteil der Seiten, die in den ersten 30 Zügen rochieren / bis Zug 10):

| Stufe | 1.3 | 1.4.0 | 1.4.1 |
|---|---|---|---|
| volle Stärke (20 000 Knoten/Zug) | 71 % / 44 % | 85 % / 61 % | 88 % / 61 % |
| Elo 1800 | – | 64 % / 31 % | 77 % / 44 % |
| Elo 1500 | – | 50 % / 19 % | 51 % / 28 % |

Spielstärke 1.4.1 gegen 1.4.0: +47 =100 −53 in 200 Partien (48,5 %, −10 ± 34 Elo) – kein messbarer Unterschied.

**Kalibrierung der Stufen** (je 60 Partien):

| Einstellung (Elo) | interne Stufe | gemessen gegen Stockfish 11 (UCI_Elo) |
|---|---|---|
| 900–1000 | −1 … −0,25 | Anfängerbereich, ca. 950 (Kette über Stufe 0) |
| 1270 | 0 | 1286 ± 91 (60 Partien gegen SF 1350) |
| 1450 | 0,3 | 1451 ± 94 (gegen SF 1350) |
| 1770 | 0,5 | 1770 ± 90 (gegen SF 1700) |
| 2120 | 0,7 | 2117 ± 83 (gegen SF 2100) |
| 2400 | 0,8 | 2460 ± 116 (gegen SF 2200) |
| 2550 | 0,9 | 2527 ± 88 (gegen SF 2400) |
| 2600 = volle Stärke | 1 | 2527 ± 86 (gegen SF 2400), 2708 ± 67 (gegen SF 2850) |

## 8. Reinforcement Learning

### Version 1.0 (Befund aus einem Lauf des Auftraggebers)
9 Generationen × 200 Partien: alle Kandidaten deutlich schwächer (−120 bis −708 Elo), korrekt verworfen.
Ursachen: unbegrenzte Netzkorrektur (mehrere Bauerneinheiten), Netz ohne Information „Seite am Zug“, Prüfdaten aus
denselben Partien wie die Trainingsdaten (Prüffehler zu optimistisch, Early Stopping wirkungslos), Zufallszüge am
Partieanfang (einseitige, kurze Partien, nur ~15 Stellungen je Partie).

### Version 1.1 (Korrektur)
Netzkorrektur per tanh auf ±50 cp begrenzt, Merkmal „Weiß am Zug“, Aufteilung Training/Prüfung nach Partien,
Early Stopping, AdamW (Gewichtsdämpfung 1e-3), λ = 0,5, Exploration nur unter fast gleich guten Zügen, nur ruhige
Stellungen, Gating mit LOS ≥ 75 %.

Konfigurationsvergleich (256 Partien Selbstspiel, Gating 200 Partien gegen klassische Bewertung), vor der Aufteilung nach
Partien: je stärker die Korrektur und je höher der Anteil Suchbewertung im Ziel, desto schwächer (bis −117 Elo).
Nach der Aufteilung nach Partien stoppt das Training früh und die Korrektur bleibt < 1 cp – das Netz lernt nur, was
sich auf neue Partien übertragen lässt.

End-to-End-Lauf (4 Generationen × 64 Partien, 2 000 Knoten/Zug, Gating 100 Partien, 71 s):

| Gen | Stellungen | Valid-Loss vorher → nachher | Gating | Entscheidung |
|---|---|---|---|---|
| 1 | 1 765 | 0,0385 → 0,0383 | −3,5 ± 59,6 | verworfen |
| 2 | 1 691 | 0,0484 → 0,0484 | ±0,0 ± 61,5 | verworfen |
| 3 | 1 885 | 0,0479 → 0,0476 | +77,7 ± 61,1 (LOS 99 %) | übernommen |
| 4 | 2 071 | 0,0509 → 0,0505 | −31,4 ± 58,9 | verworfen |

Nachprüfung des übernommenen Netzes gegen die klassische Bewertung mit 400 Partien: **−4,3 ± 28,8 Elo** – neutral.
Die +77,7 aus dem Gating waren Zufall (100 Partien sind zu wenig).

Bewertung: Das Training **schadet nicht mehr**. Ein messbarer Stärkegewinn (Pflichtenheft 6.5) ist mit diesen
Datenmengen nicht zu erwarten; Empfehlung: ≥ 200 Gating-Partien, ≥ 20 Generationen × 512 Partien, danach
`--validate … --games 1000`.

## 9. GUI

Smoke-Tests unter Xvfb mit Bildschirmfotos (2D, 3D, Analysemodus, Partie Mensch gegen Engine: Zug per simulierter
Mauseingabe, Engine antwortet, Uhren/Zugliste/Status korrekt). TestFX entfällt, da Swing statt JavaFX.
Version 1.3: Trainings-Smoke-Tests (Eröffnungsabfrage mit richtigem und falschem Zug, Endspielaufgabe Bauer gegen König mit
Syzygy, Pondern nach Engine-Zug) per Bildschirmfoto geprüft; Unit-Tests `TrainingTest` (Legalität aller ECO-Linien,
Prüflogik, Stellungserzeugung mit/ohne Tabellen).
**Offen:** manueller Plattformtest unter Windows und macOS.
