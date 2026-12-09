# Pflichtenheft: Schachprogramm „Deep Java Chess" (DJC)

**Version:** 1.0 · **Datum:** 09.12.2026 · **Status:** Entwurf zur Abnahme
**Auftraggeber:** Bernhard Pfeifer · **Autor:** Vibe (im Auftrag des Auftraggebers)

---

## 1. Zielbestimmung

### 1.1 Musskriterien (Muss)

| ID | Anforderung |
|----|-------------|
| M-01 | Vollständige Schachregeln inkl. Rochade, en passant, Bauernumwandlung, 50-Züge-Regel, dreifacher Stellungswiederholung und toter Stellung (Remis-Erkennung) |
| M-02 | Spielmodi: Mensch vs. Engine, Engine vs. Engine, Mensch vs. Mensch |
| M-03 | Grafische Benutzeroberfläche (GUI) mit 2D-Brett, legaler Zugeingabe per Drag & Drop und Klick, Zugliste in Notation (SAN), Brett Flip, Undo/Redo |
| M-04 | Ladbare **Eröffnungsbuch**-Datenbank (Opening Book, z. B. im Polyglot-`.bin`-Format) |
| M-05 | Ladbare **Endspieldatenbank** (Syzygy-Format, 3–7 Steiner; lokale Dateien, wahlweise auf Datenträger/Memory-Mapped) |
| M-06 | **Multiprozessorfähigkeit:** parallele Suche über mehrere Threads/Kerne (Lazy-SMP oder vergleichbar), konfigurierbare Thread-Anzahl |
| M-07 | **Engine-Schnittstelle:** Einsatz als Engine in Fremdsystemen über das **UCI-Protokoll** (Universal Chess Interface); TCP- und stdin/stdout-Betrieb |
| M-08 | Zeiteinteilung: Festzeit pro Partie, Zeit pro Zug, Inkrement (Fischer), Tiefe, Knotenlimit |
| M-09 | Speichern/Laden von Partien im **PGN**-Format, Import/Export von Stellungen im **FEN**-Format |
| M-10 | **KI/Reinforcement-Learning-Fähigkeit:** Selbstspiel-Training (self-play) zur Bewertungsfunktions- bzw. Policy-Optimierung; Trainingsergebnisse persistierbar und ladbar |

### 1.2 Sollkriterien (Soll)

| ID | Anforderung |
|----|-------------|
| S-01 | UCI-Unterstützung für Analyse-Modus (`go infinite`, MultiPV, Hash-Größe, Threads, Pondering) |
| S-02 | Bewertung mit kombinierter klassischer Evaluierung + Neuronalem Netz (NNUE-artig, in Java via ONNX Runtime oder DJL) |
| S-03 | Konfigurierbare Spielstärke (Elo-Bereich ~800 bis >2800) durch Suchlimitierung und bewusste Fehler |
| S-04 | 3D-Ansicht des Bretts zusätzlich zur 2D-Ansicht |
| S-05 | Training via Reinforcement Learning: AlphaZero-artige Pipeline (MCTS + Netz, optional) oder RL-Feintuning einer bestehenden Bewertung; Weboberfläche für Trainingsmetriken |
| S-06 | Engine-Turnier-Modus mit Rating-Berechnung (Elo/SRS) |
| S-07 | Automatische Erkennung von Blunders in gespielten Partien (Analyse-Report) |

### 1.3 Kannkriterien (Kann)

| ID | Anforderung |
|----|-------------|
| K-01 | Unterstützung weiterer Protokolle (XBoard/Winboard) |
| K-02 | Remote-Analyse über Netzwerk (UCI über TCP, nur Loopback/lokales Netz, kein öffentlicher Dienst) |
| K-03 | Plugin-Schnittstelle für eigene Bewertungsfunktionen |
| K-04 | Unterstützung von Chess960 (Fischer-Random) |
| K-05 | Sprache der GUI umschaltbar (mind. Deutsch/Englisch), i18n |

### 1.4 Abgrenzungskriterien (nicht Bestandteil)

- Keine Online-Multiplayer-Plattform, kein Cloud-Dienst, kein Account-System.
- Kein öffentlicher Server-Betrieb; Netzwerkfunktionen nur lokal/lokal beschränkt.
- Keine mobilen Apps (iOS/Android) in dieser Ausbaustufe.
- Keine eigenen Syzygy-Generierung; es werden existierende Dateien geladen.

---

## 2. Produkteinsatz

- **Anwendungsgebiete:** Spielen und Analysieren auf dem Desktop; Einsatz als Engine in Schach-Frontends (z. B. Arena, Cute Chess, Banksia, ChessGUI, eigene Integrationen); Engine-Turniere; RL-Forschung/Selbstverbesserung.
- **Zielgruppen:** Hobbyspieler, Vereinsspieler, Engine-Entwickler, Integratoren, die eine Engine in eigene Systeme einbetten.
- **Betriebsbedingungen:** Desktop-OS Windows/Linux/macOS; Java 21 LTS (Project Loom Virtual Threads optional für Nebenläufigkeit); min. 4 GB RAM, empfohlen 8+ GB, Multi-Core-CPU (4+ Kerne empfohlen).

---

## 3. Produktumgebung und Architektur

### 3.1 Technologieentscheidung: Java

Die Implementierung erfolgt **in Java** (Begründung: Plattformunabhängigkeit, exzellente Nebenläufigkeits-API, mature ML-Bindungen via DJL/ONNX Runtime für den KI-Teil, gute GUI-Optionen). Folgende Komponentenarchitektur wird verbindlich:

```mermaid
flowchart TB
    subgraph Frontend
        GUI[JavaFX GUI<br/>2D/3D-Brett, Partie, Analyse]
    end
    subgraph Core
        MOVE[Regel-Engine<br/>Move-Generator, Legalität]
        SEARCH[Suche<br/>Alpha-Beta + Lazy-SMP<br/>Multiprozessor]
        EVAL[Bewertung<br/>klassisch + NNUE/NN]
        RL[RL-Modul<br/>Self-Play, Training]
        BOOK[Eröffnungsbuch<br/>Polyglot .bin]
        EGTB[Endspieldatenbank<br/>Syzygy 3-7]
    end
    subgraph Integration
        UCI[UCI-Adapter<br/>stdin/stdout + TCP]
        PGNF[PGN/FEN<br/>Import/Export]
    end
    GUI <--> UCI
    UCI <--> SEARCH
    SEARCH <--> MOVE
    SEARCH <--> EVAL
    SEARCH <--> BOOK
    SEARCH <--> EGTB
    RL <--> EVAL
    RL <--> SEARCH
    GUI <--> PGNF
```

### 3.2 Module

| Modul | Aufgabe |
|-------|---------|
| `core` | Schachregeln, Board-Repräsentation (Bitboards via `long`), Move-Generator, Perft-Tests |
| `search` | Alpha-Beta mit Iterative Deepening, Transpositionstabelle (thread-sicher, Lock-less oder gelockt), Lazy-SMP/Nested-Suche, Nullmove, LMR, Quiescence |
| `eval` | Hybride Bewertung: Hand-tuned Terme + neuronales Netz (DJL/ONNX) |
| `uci` | UCI-Protokoll-Adapter, TCP-Listener (nur lokal konfigurierbar) |
| `book` | Polyglot-Eröffnungsbuch-Lader (Zobrist-Hashing) |
| `egtb` | Syzygy-Client (DTZ/DTM/WDL-Abfragen pro Stellung, Memory-mapped I/O) |
| `rl` | Self-Play-Pipeline, Trainingsdaten-Erzeugung, RL-Training (Policy/Value), Export trainierter Netze |
| `gui` | JavaFX-Oberfläche, Themes, Figurensätze, Zugdarstellung, Analyse-Chart (Bewertungsgraph) |
| `io` | PGN/FEN, Persistenz, Konfiguration |

### 3.3 Schnittstellen (verbindlich)

1. **UCI** (`uci`, `isready`, `setoption`, `position`, `go`, `stop`, `quit`), Optionen mind.: `Hash`, `Threads`, `MultiPV`, `OwnBook`, `SyzygyPath`, `EvalFile`, `UCI_LimitStrength`/`UCI_Elo`.
2. **Dateiformate:** Polyglot `.bin` (Eröffnungen), Syzygy `.rtbw/.rtbz` (Endspiele), PGN, FEN/EPD, natives Netz-Format (ONNX oder eigenes).
3. **Programmatische API:** Engine als Java-Bibliothek (Core + Engine-Loop) nutzbar, damit Dritt-/Systeme die Engine auch eingebettet (ohne Prozessgrenze) verwenden können.
4. **CLI:** Headless-Betrieb (`java -jar djc.jar --uci`) für Frontend-Integration.

---

## 4. Funktionale Anforderungen (Auszug der wichtigsten Use-Cases)

### 4.1 Use-Case: Partie spielen
Akteur: Spieler. Der Spieler startet eine Partie, wählt Farbe, Bedenkzeit und Spielstärke. Die GUI zeigt legale Züge, führt die Partie, erkennt Matt/Patt/Remis und speichert die Partie als PGN.

### 4.2 Use-Case: Eröffnungsbuch laden
Akteur: Benutzer/Integration. Über GUI oder `setoption name OwnBook / BookFile` wird eine Polyglot-Datei geladen. Die Engine wählt Eröffnungszüge gewichtete Zufallsauswahl aus dem Buch; bei Verlassen der Buchvarianten greift die Suche. Fehlerhafte/fehlende Dateien führen zu klarer Fehlermeldung, das Programm läuft ohne Buch weiter.

### 4.3 Use-Case: Endspieldatenbank laden
Akteur: Benutzer/Integration. Über `SyzygyPath` (Verzeichnis) werden Syzygy-Dateien eingebunden. In Endspielen mit ≤7 Steinen fragt die Suche WDL/DTZ ab und spielt tabellenperfekt. Zusätzlich Anzeige der DTZ in der GUI-Analyse.

### 4.4 Use-Case: Als Engine in Fremdsystemen
Akteur: Fremdes Frontend. DJC wird als Prozess gestartet (`--uci`) oder per TCP verbunden und verhält sich vollständig UCI-konform inkl. `bestmove`, `info`-Zeilen (Depth, Score, Nodes, NPS, PV), Pondering, Hash- und Thread-Konfiguration. Der UCI-Konformitätstest (Chess Programming Wiki-Kompatibilität, Cute Chess) muss bestanden sein.

### 4.5 Use-Case: Multiprozessor-Suche
Akteur: Engine. Bei `Threads > 1` verteilt die Suche Arbeit auf N Kerne (Lazy-SMP: parallele Iterative-Deepening-Worker mit geteilter Transpositionstabelle). Skalierung: mind. Faktor 2,0 Beschleunigung bei 4 Threads auf einer Referenzmaschine (4-Kern-Referenz-CPU, definierte Teststellung), gegenüber 1 Thread.

### 4.6 Use-Case: KI-Training / Reinforcement Learning
Akteur: Benutzer. Der Benutzer startet Self-Play-Partien (Engine gegen sich oder gegeneinander trainierte Versionen), das System sammelt (Stellung, Move-Prioritäten, Wert)-Daten, trainiert die Bewertung bzw. Policy-Value-Netz (Reward: Spielausgang, ggf. Bootstrapping über Suchergebnisse als Reward-Signal) und exportiert ein neues Netz. Das trainierte Netz wird per `EvalFile` geladen und aktiviert; A/B-Gating prüft automatisch, ob die neue Version stärker ist (Sprungrating-Schwellwert), sonst wird sie verworfen. Trainingsfortschritt (Loss, Elo-Delta, Partien) wird als Report geloggt und in der GUI angezeigt.

---

## 5. Nichtfunktionale Anforderungen

| ID | Kategorie | Anforderung |
|----|-----------|-------------|
| N-01 | Performance | Move-Generator ≥ 50 Mio. NPS/s Kern (Bitboards, Java 21); Perft(6) von Startstellung < 10 s (Referenz-CPU) |
| N-02 | Skalierung | Skalierbare Suche bis 256 Threads konfigurierbar; keine Deadlocks (stress-getestet) |
| N-03 | Speicher | Hash-Tabellengröße 16 MB bis 64 GB konfigurierbar; Standard 256 MB; kein unnötiges Gc-Stottern (off-heap Caching für TT prüfbar) |
| N-04 | Zuverlässigkeit | Kein Absturz bei defekten Buch/EGTB/PGN-Dateien; Recovery mit Klartext-Fehlermeldung |
| N-05 | Sicherheit | Netzwerkmodus nur lokal/loopback oder passwortgeschützt im lokalen Netz; keine externen Uploader/Telemetrie |
| N-06 | Usability | GUI: alle Kernfunktionen ≤ 3 Klicks erreichbar; Dark/Light-Theme; DPI-scharfes Rendering |
| N-07 | Portabilität | Windows 10+, Linux (glibc), macOS 13+; identische Engine-Ergebnisse je Plattform bei gleicher Konfiguration (deterministischer Single-Thread-Modus) |
| N-08 | Wartbarkeit | Modularer Aufbau, Unit-Tests (JUnit 5): Regel-Engine, Buch, EGTB, UCI-Parsing, Suchkomponenten; Perft-Regressionstests; CI-Build (GitHub Actions) |
| N-09 | Lizenzen | Nur Lizenz-unkritische Abhängigkeiten; Syzygy-Dateien werden nicht ausgeliefert (Nutzer lädt selbst), Lizenz-Hinweise in Docs |
| N-10 | Barrierefreiheit | Tastaturbedienung des Bretts; kontrastreiche Themes; Schriftgrößen anpassbar (Kann) |

---

## 6. Qualitätskriterien und Tests

1. **Korrektheit:** Perft-Ergebnisse (Tiefe 1–6) für 20+ Standardstellungen müssen exakt stimmen; vollständige Regel-Test-Suite (Rochade-Rechte, en passant, Promotion-Edge-Cases).
2. **UCI-Konformität:** Automatisierter Protokolltest (Kommunikationsaufzeichnung mit Cute Chess), keine Timeouts bei `isready`.
3. **EGTB-Korrektheit:** Stichproben gegen Referenz-Engine (z. B. Stockfish mit identischen Syzygy-Dateien): identische WDL/DTZ-Antworten.
4. **SMP-Skalierung:** Benchmark-Suite (feste 12 Teststellungen, Tiefe/NPS-Messung) bei 1/2/4/8 Threads; Dokumentation der Messreihen im Projektarchiv.
5. **RL-Validierung:** Trainings-Pipeline muss auf Referenz-Daten (kleiner Partiekorpus) reproduzierbar laufen; Stärkegewinn nach Training durch Turnier (≥ 1000 Partien, Sprungrating 95-%-Konfidenz) nachgewiesen werden.
6. **GUI-Tests:** TestFx-Smoketests für Hauptdialoge; manueller Cross-Plattform-Screenshottest.

---

## 7. Ergänzende Bestimmungen

### 7.1 Lieferumfang
- Programmpaket: `djc.jar` (Engine + GUI), `djc-engine.jar` (headless)
- CLI-Wrapper für UCI-Frontends (`.bat`/`.sh`)
- Benutzerhandbuch (deutsch/englisch): Installation, Buch-/EGTB-Einbindung, UCI-Optionen, RL-Training
- Entwicklerdokumentation (Javadoc, Architekturdokument)
- Testberichte (Perft, SMP-Skalierung, UCI-Konformität, RL-Gating)

### 7.2 Acceptance-Kriterien
- Alle Musskriterien sind umgesetzt und testbar demonstrierbar.
- Die Engine gewinnt als Mindestnachweis der Spielstärke ein Match gegen eine definierte Referenz (z. B. Stockfish 8 auf 1 Thread, gleiche Bedenkzeit) mit ≥ 60 % Punkten (Neuimplementation klassische Suche) bzw. nach RL-Training gegen die eigene Vorgängerversion.
- Abnahmetest wird mit allen Testfällen aus Abschnitt 6 einmalig gemeinsam mit dem Auftraggeber durchgeführt.

### 7.3 Meilensteine (Vorschlag)

| Meilenstein | Inhalt | Ziel |
|---|---|---|
| MS 1 | Kern (Regeln, Perft bestanden), CLI-FEN/SAN | Regel-Korrektheit |
| MS 2 | Suche (1 Thread) + UCI-Adapter | Engine spielbar in Fremdfrontends |
| MS 3 | Lazy-SMP (Multi-Thread-Skalierung) | N-02/N-04 erfüllt |
| MS 4 | GUI v1 (2D, Partie, PGN) | Spielbar für Endbenutzer |
| MS 5 | Buch + Syzygy-Integration | M-04, M-05 erfüllt |
| MS 6 | NN-Bewertung + RL-Self-Play + Gating | M-10/S-02/S-05 erfüllt |
| MS 7 | GUI v2 (3D, Analyse, Turnier), Doku, Abnahme | Endabnahme |

### 7.4 Offene Punkte / Entscheidungen des Auftraggebers
- Bevorzugtes Frontend für den Abnahmetest der Engine (Cute Chess vs. Arena).
- Zielhardware (Zahl der Kerne) für die SMP-Referenzmessung.
- Gewünschtes RL-Verfahren: rein vorauszahlungs-basiertes Fine-Tuning oder volle AlphaZero-artige Pipeline (Kostenschwelle, siehe S-05).