# ♚ STEINITZ

**Austrian Chess Engine** · *Inspired by the first. Built to be the best.* · EST. 2026 · AUSTRIA

<a href="https://hnp-datatech.at"><img src="docs/img/hnp-logo.png" alt="HNP DataTech Consulting GmbH" height="48"></a>

Software by **Bernhard Pfeifer** · **[HNP DataTech Consulting GmbH](https://hnp-datatech.at)** · © 2026 Bernhard Pfeifer, HNP DataTech Consulting GmbH

Steinitz ist ein Schachprogramm in Java 21: spielstarke UCI-Engine, Desktop-Oberfläche mit 2D- und 3D-Brett,
Eröffnungsbuch (Polyglot), Endspieldatenbank (Syzygy), Multiprozessor-Suche (Lazy SMP) und eine
Reinforcement-Learning-Pipeline (Selbstspiel → Training → A/B-Gating). Benannt nach Wilhelm Steinitz (1836–1900),
dem ersten offiziellen Schachweltmeister.

![Steinitz – 2D-Brett mit Analysemodus](docs/img/steinitz-2d-analyse.png)

Umgesetzt nach dem Pflichtenheft „Deep Java Chess“ v1.0 (09.12.2026). Den Erfüllungsgrad jeder Anforderung
zeigt [docs/Pflichtenheft-Abgleich.md](docs/Pflichtenheft-Abgleich.md).

## Schnellstart

Voraussetzung: **JDK 21** (keine weiteren Laufzeit-Abhängigkeiten).

```bash
mvn verify                      # Build + 46 JUnit-5-Tests → target/steinitz.jar, target/steinitz-engine.jar
# oder ohne Maven:
./build.sh                      # Windows: build.bat → dist/steinitz.jar, dist/steinitz-engine.jar

java -jar target/steinitz.jar               # Oberfläche
java -jar target/steinitz-engine.jar --uci  # UCI-Engine (stdin/stdout)
```

In Arena, Cute Chess, Banksia o. Ä. als UCI-Engine `scripts/steinitz-uci.sh` bzw. `scripts/steinitz-uci.bat` eintragen
(neben der Jar-Datei ablegen).

## Funktionsumfang

| Bereich | Inhalt |
|---|---|
| Regeln | Bitboards (Magic), legaler Zuggenerator, Rochade, en passant, Umwandlung, 50-Züge-Regel, dreifache Wiederholung, tote Stellung; Perft-verifiziert |
| Suche | PVS/Alpha-Beta, Iterative Deepening, Aspiration Windows, lock-freie Transpositionstabelle (bis 64 GB), Nullzug, LMR, LMP, Futility, Razoring, IIR, SEE, Killer/History/Countermove, Ruhesuche, MultiPV, Pondern |
| Parallelität | Lazy SMP, 1–256 Threads, deterministischer Single-Thread-Modus |
| Bewertung | Klassisch (Tapered Eval) + NNUE-artiges Netz (768→H→1, natives `.snn`-Format) |
| Spielstärke | volle Stärke ca. 2600 (Stockfish-11-Skala); `UCI_LimitStrength`/`UCI_Elo` 900–2600, **gegen Stockfish 11 kalibriert** |
| Bewertung | klassisch, 588 Parameter per Texel-Tuning abgestimmt (+107 Elo), Suche mit singulärer Erweiterung und Fortsetzungs-History (+53 Elo) |
| Eröffnungsbuch | Polyglot `.bin` (memory-mapped, gewichtete Zufallsauswahl); Anzeige der Eröffnung mit ECO-Code und Namen (ca. 3 400 Varianten) |
| Endspieldatenbank | Syzygy WDL/DTZ bis 7 Steine, memory-mapped, tabellenperfektes Spiel an der Wurzel |
| Protokoll | UCI über stdin/stdout und TCP (Loopback, LAN nur mit Passwort) |
| Dateiformate | PGN (Import/Export, Kommentare, Varianten), FEN |
| Oberfläche | Swing/Java2D: 2D- und 3D-Brett, Figurensatz Colin M. L. Burnett (wählbar), Drag & Drop, Klick, Tastatur, SAN-Eingabe, Zugliste mit Navigationsleiste, Uhren mit Stärkeanzeige, Bedenkzeit ändern/fortsetzen, eigene Elo-Wertung, Pondern in der Bedenkzeit des Menschen, Undo/Redo, Analysemodus mit MultiPV und DTZ, Bewertungsgraph, Dunkel/Hell, Deutsch/Englisch |
| Training | Eröffnungstraining (ECO-Linien abfragen/vorführen, Fehlerzählung, Hinweis) und Endspieltraining (10 Aufgaben von Grundmatts bis Lucena/Philidor, Zugprüfung mit Syzygy) |
| Werkzeuge | Partieanalyse (Fehler-/Blunder-Bericht), Engine-Turnier mit Elo, externe UCI-Engines als Gegner, Benchmark, SMP-Messreihe |
| KI | Selbstspiel, Training (Adam, Ausgang + Suchbewertung als Bootstrapping-Signal), A/B-Gating, Persistenz, Web-Dashboard |

![Steinitz – 3D-Ansicht](docs/img/steinitz-3d.png)

## Kommandozeile

```
java -jar steinitz.jar --uci
java -jar steinitz.jar --tcp --port 7777 [--bind 192.168.1.10 --password geheim]
java -jar steinitz.jar --perft 6 [fen]
java -jar steinitz.jar --bench 10 [threads]
java -jar steinitz.jar --smp 11
java -jar steinitz.jar --analyze partie.pgn --depth 12 --out bericht.md
java -jar steinitz.jar --tournament --engine "name=Steinitz" --engine "name=S1800,elo=1800" --games 20 --tc 10+0.1
java -jar steinitz.jar --train --generations 10 --games 128 --dashboard 8787
java -jar steinitz.jar --train --validate training/best.snn classical --games 1000
```

## Dokumentation

- [Benutzerhandbuch (Deutsch)](docs/Benutzerhandbuch.md) · [User manual (English)](docs/User-Manual.md)
- [Architektur](docs/Architektur.md) · [Testbericht](docs/Testbericht.md) · [Pflichtenheft-Abgleich](docs/Pflichtenheft-Abgleich.md)
- [Lizenzhinweise](docs/Lizenzhinweise.md) – **bitte vor einer Veröffentlichung lesen** (Syzygy-Prober)

## English summary

Steinitz is a dependency-free Java 21 chess engine and GUI: UCI (stdin/TCP), Lazy SMP, Polyglot books, Syzygy
tablebases (WDL/DTZ, up to 7 pieces), NNUE-style evaluation with a self-play reinforcement-learning pipeline,
2D/3D board, PGN/FEN, game analysis and engine tournaments. Build with `mvn verify` or `./build.sh`.

## Copyright

© 2026 Bernhard Pfeifer, [HNP DataTech Consulting GmbH](https://hnp-datatech.at). Software by Bernhard Pfeifer.
Bestandteile Dritter (Figurensatz Colin M. L. Burnett, Syzygy-Prober nach python-chess, ECO-Liste von lichess)
unterliegen ihren eigenen Lizenzen – siehe [Lizenzhinweise](docs/Lizenzhinweise.md).
