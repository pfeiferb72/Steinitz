# Pflichtenheft-Abgleich – STEINITZ 1.1.0

Bezug: Pflichtenheft „Deep Java Chess“ v1.0 vom 09.12.2026 (Produktname nach Auftraggeber-Entscheidung: **Steinitz**).
Stand: 09.12.2026 (Version 1.1). Legende: ✅ erfüllt und getestet · ⚠️ umgesetzt, aber Nachweis offen oder mit Abweichung · ❌ nicht umgesetzt.

## Musskriterien

| ID | Status | Umsetzung / Nachweis | Offen / Abweichung |
|---|---|---|---|
| M-01 Regeln | ✅ | `core.Board`, `GameStatus`; Perft 21 Stellungen bis Tiefe 6 exakt, Regeltests (Rochade, e.p. inkl. Fesselung, Umwandlung, 50 Züge, Wiederholung, Patt, Matt) | „Tote Stellung“ = Standardfälle ungenügenden Materials (K–K, K+L/S–K, gleichfarbige Läufer). Blockierte Bauernstellungen werden nicht als tot erkannt. |
| M-02 Spielmodi | ✅ | GUI: Mensch–Engine, Engine–Engine (getrennte Elo je Seite), Mensch–Mensch | – |
| M-03 GUI | ⚠️ | 2D-Brett, Drag & Drop, Klick, Tastatur, SAN-Zugliste, Brett drehen, Undo/Redo | **Swing/Java2D statt JavaFX** (siehe Abweichungen). |
| M-04 Eröffnungsbuch | ✅ | `book.PolyglotBook`, memory-mapped, gewichtete Auswahl, Fehlertoleranz (Tests); real geprüft mit `performance.bin` (92 954 Einträge) | – |
| M-05 Endspieldatenbank | ⚠️ | `egtb.Syzygy` WDL+DTZ 3–7 Steine, memory-mapped (Segmente > 2 GB); 1 403 Stellungen identisch zu Referenz | Verifiziert nur mit 3- und 4-Steiner-Tabellen; 5–7-Steiner-Pfade ungetestet (Tabellen hier nicht verfügbar). |
| M-06 Multiprozessor | ⚠️ | Lazy SMP, `Threads` 1–256, Stresstest ohne Deadlock; CI-Runner mit 4 Kernen: NPS 2,8×, **Zeit-Speedup 1,68× bei 4 Threads** | **Skalierungsziel ≥ 2,0× (4.5) nicht erreicht**; Optimierung und Messung auf Referenzhardware offen (Testbericht 5). |
| M-07 UCI | ⚠️ | `uci.UciSession` (stdin/stdout), `UciTcpServer`; alle Pflichtbefehle und -optionen; automatisierte Protokolltests | Konformitätslauf mit **Cute Chess** noch nicht durchgeführt (Werkzeug hier nicht verfügbar). |
| M-08 Zeiteinteilung | ✅ | Partie-Festzeit, Zeit pro Zug, Fischer-Inkrement, Tiefe, Knoten (UCI + GUI), Test `movetimeRespected` | – |
| M-09 PGN/FEN | ✅ | `io.Pgn` (Kommentare, Varianten, NAGs, mehrere Partien, Zeilenumbruch 80), FEN import/export, Tests | – |
| M-10 KI/RL | ⚠️ | `rl.Trainer`: Selbstspiel, Training, Persistenz (`.snn`), Laden per `EvalFile`, reproduzierbar (Seed), Test End-to-End. Version 1.1: begrenzte Netzkorrektur, Aufteilung nach Partien, Early Stopping – Kandidaten jetzt neutral statt −100 bis −700 Elo (Testbericht 8) | **Stärkegewinn noch nicht nachgewiesen**; dafür sind deutlich längere Trainingsläufe nötig. |

## Sollkriterien

| ID | Status | Umsetzung / Nachweis | Offen / Abweichung |
|---|---|---|---|
| S-01 Analyse-UCI | ✅ | `go infinite`, `MultiPV`, `Hash`, `Threads`, `Ponder`/`ponderhit`, `searchmoves`, `mate` | – |
| S-02 NN-Bewertung | ⚠️ | Hybrid: klassische Tapered Eval + Netz 768→H→1, Gewicht einstellbar | **Reines Java statt ONNX Runtime/DJL**; keine inkrementellen NNUE-Akkumulatoren (Netz wird je Stellung voll berechnet). |
| S-03 Spielstärke | ✅ | `UCI_LimitStrength`/`UCI_Elo` 900–2600, ab 1.4 gegen Stockfish 11 (UCI_Elo) kalibriert, Messwerte im Testbericht | Unsicherheit je Stufe ± 80–120 Elo; Engine-Skala, nicht FIDE. |
| S-04 3D-Ansicht | ✅ | `gui.Board3D` (eigene Projektion, Beleuchtung, drehen/zoomen, Zugeingabe per Klick/Tastatur) | Figuren als einfache Rotationskörper. |
| S-05 RL-Pipeline | ⚠️ | RL-Feintuning der Bewertung (Ausgang + Suchbewertung als Bootstrapping-Signal), A/B-Gating, Web-Dashboard (`--dashboard`, nur 127.0.0.1), GUI-Dialog | AlphaZero-Variante (MCTS + Policy-Kopf) **nicht umgesetzt** (laut Pflichtenheft optional). |
| S-06 Turniermodus | ✅ | `tools.Tournament`/`Match` (CLI + GUI): Rundenturnier, Kreuztabelle, Elo (ML-Schätzung), 95-%-Intervall, LOS, SPRT; externe UCI-Engines | „SRS“ nicht separat implementiert (Elo-Fit statt SRS). |
| S-07 Blunder-Erkennung | ✅ | `tools.Analysis` (CLI + GUI): Ungenauigkeit/Fehler/grober Fehler, ACPL, Markdown-Bericht, Markierung in Zugliste und Graph | – |

## Kannkriterien

| ID | Status | Anmerkung |
|---|---|---|
| K-01 XBoard/WinBoard | ❌ | nicht umgesetzt |
| K-02 Remote-Analyse | ✅ | UCI über TCP, Standard 127.0.0.1; LAN nur mit Passwort, öffentliche Adressen werden abgelehnt |
| K-03 Bewertungs-Plugins | ✅ | `eval.EvalPlugin` via `ServiceLoader`, Test vorhanden |
| K-04 Chess960 | ❌ | nicht umgesetzt (Rochade-Logik ist auf Standardschach festgelegt) |
| K-05 i18n | ✅ | Deutsch/Englisch umschaltbar (ResourceBundles) |

## Nichtfunktionale Anforderungen

| ID | Status | Messwert / Anmerkung |
|---|---|---|
| N-01 Performance | ✅/⚠️ | Zuggenerator **62–155 Mio. Blätter/s** (Perft mit Bulk-Counting), Perft(6) Grundstellung **0,77–1,9 s** (< 10 s). Suchgeschwindigkeit ca. 0,4–0,5 Mio. Knoten/s je Thread (Bewertung dominiert). |
| N-02 Skalierung | ✅ | bis 256 Threads konfigurierbar; Stresstest (8 Threads, 20 Start/Stop-Zyklen) ohne Deadlock |
| N-03 Speicher | ⚠️ | Hash 1 MB–64 GB (UCI-Spanne 1–65536 MB, segmentiert), Standard 256 MB. Off-Heap-TT nicht umgesetzt (Heap-Arrays ohne Objekte → GC-neutral). |
| N-04 Zuverlässigkeit | ✅ | Tests für defektes Buch, defekte/fehlende Syzygy-Dateien, ungültige PGN/FEN/Netzdateien → Klartext, Weiterbetrieb |
| N-05 Sicherheit | ✅ | Netzwerk nur Loopback bzw. LAN mit Passwort; Dashboard nur Loopback; keine Telemetrie, keine Uploads |
| N-06 Usability | ⚠️ | Dunkel/Hell, vektorielle (DPI-scharfe) Darstellung, Kernfunktionen über Menü/Tastenkürzel. „≤ 3 Klicks“ nicht formal geprüft. |
| N-07 Portabilität | ✅/⚠️ | Reines Java 21; Build, 47 Tests, Perft, UCI-Test grün auf Linux, Windows und macOS (CI); deterministischer Single-Thread-Modus getestet. GUI unter Windows/macOS noch nicht manuell geprüft. |
| N-08 Wartbarkeit | ✅ | Modulare Pakete, 47 JUnit-5-Tests, Perft-Regression, GitHub-Actions-CI (3 Betriebssysteme, grün) |
| N-09 Lizenzen | ⚠️ | Keine Laufzeit-Abhängigkeiten; Syzygy-Dateien nicht ausgeliefert (nur 5 kleine Testtabellen). **Lizenzfrage Syzygy-Prober offen**, siehe [Lizenzhinweise](Lizenzhinweise.md). |
| N-10 Barrierefreiheit | ✅ | Brett per Tastatur bedienbar (Feld-Cursor, Pfeiltasten-Navigation), kontrastreiche Themes, Schriftgröße einstellbar |

## Erweiterungen nach Auftraggeber-Wunsch (Version 1.1)

| Wunsch | Umsetzung |
|---|---|
| Figurensatz Colin M. L. Burnett, wählbar | Standard-Figurensatz (eigener SVG-Renderer, keine Zusatzbibliothek); Ansicht → Figurensatz |
| Nach Zeitverlust mit neuer Zeit weiterspielen | Dialog nach Zeitüberschreitung; jederzeit Partie → Bedenkzeit ändern (Strg+T) |
| Anzeige der Engine-Elo | Unterzeile der Uhr: „Engine · Elo 1800“ bzw. „volle Stärke (2600)“ |
| Elo-Wertung des Benutzers | `tools.PlayerRating` (Elo-Formel, K = 40/20, Verlauf in `~/.steinitz/elo.csv`), Anzeige an der Uhr, Dialog mit Diagramm |
| Durch die Züge navigieren | Navigationsleiste unter dem Brett, Pfeiltasten, auch nach Partieende |
| Name der Eröffnung beim Buchspiel | ECO-Klassifikation (`io.Eco`, lichess-Daten CC0) über der Zugliste, Buchzüge markiert, PGN-Tags ECO/Opening, UCI-Meldung |

### Version 1.3

| Wunsch | Umsetzung |
|---|---|
| Menü für Eröffnungstraining | `tools.OpeningDrill` + Training → Eröffnungstraining: ECO-Linie suchen/zufällig, Abfragen (falsche Züge abgelehnt, Fehler/Hinweise gezählt) oder Vorführen, danach gegen Engine weiterspielen |
| Menü für Endspieltraining | `tools.EndgameTrainer`: 10 Aufgaben, Zufallsstellungen (mit Syzygy garantiert gewonnen/remis und nicht trivial), Zugprüfung per Tabelle, DTZ-Anzeige, Erfolgszähler |
| Engine nutzt die Bedenkzeit des Menschen | Pondern in der GUI (Ergebnisse in der Hash-Tabelle), abschaltbar, bei begrenzter Stärke aus |

### Version 1.4

| Wunsch | Umsetzung |
|---|---|
| Elo-Stufen sollen der eingestellten Stärke entsprechen | Kalibrierung aller Stufen gegen Stockfish 11 (`UCI_Elo`), natürlichere Schwächung (weniger Rechentiefe statt grober Zufallsfehler) |
| Programm generell stärker | Texel-Tuning der Bewertung (588 Parameter, neue Terme: Drohungen, hängende Figuren, Vorposten, sichere Schachs, Königslinie, Raum u. a.): **+107 Elo**; Suche: singuläre Erweiterung, Fortsetzungs-History: **+53 Elo**; zusammen **+160 ± 45 Elo** gegen 1.3 |

## Abnahmekriterien (7.2)

| Kriterium | Status |
|---|---|
| Alle Musskriterien demonstrierbar | ⚠️ funktional ja; offen: M-06 Skalierungsziel (1,68× statt ≥ 2,0×), M-07 Cute-Chess-Lauf, M-10 Stärkegewinn |
| Match gegen Stockfish 8 mit ≥ 60 % | ❌ **nicht erreicht und mit diesem Ansatz nicht realistisch** (Stockfish 8 spielt in Engine-Ranglisten über 3000 Elo; Steinitz liegt deutlich darunter). Das Match lässt sich mit `--tournament … cmd=/pfad/stockfish` durchführen. Empfehlung: Kriterium ändern, z. B. auf einen Elo-Zielwert gegen eine schwächere Referenz-Engine. |

## Abweichungen von der Architekturvorgabe (3.1)

1. **GUI mit Swing/Java2D statt JavaFX.** Grund: In der Entwicklungsumgebung war Maven Central gesperrt, JavaFX also nicht verfügbar und nicht testbar. Swing ist Teil des JDK, braucht keine plattformspezifischen Jars und wurde unter Xvfb geprüft. Eine JavaFX-Portierung betrifft nur das Paket `gui`.
2. **Neuronales Netz in reinem Java statt ONNX Runtime/DJL** – gleiche Begründung; außerdem keine nativen Bibliotheken nötig (N-07, N-09).
3. Module als **Java-Pakete** eines Maven-Moduls (`core`, `search`, `eval`, `uci`, `book`, `egtb`, `rl`, `gui`, `io`, `tools`) statt getrennter Maven-Module.

## Offene Entscheidungen des Auftraggebers (7.4 + neu)

- Frontend für den UCI-Abnahmetest (Cute Chess vs. Arena).
- Referenzhardware (≥ 4 Kerne) für die SMP-Messung.
- RL-Verfahren: Feintuning (umgesetzt) oder volle AlphaZero-Pipeline.
- **Neu:** Lizenzmodell (GPL-3.0 oder Neuportierung des Syzygy-Probers aus MIT-Quelle).
- **Neu:** Ersatz für das Stockfish-8-Abnahmekriterium.
