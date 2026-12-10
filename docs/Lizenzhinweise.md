# Lizenzhinweise

**Urheber:** © 2026 Bernhard Pfeifer, HNP DataTech Consulting GmbH – Software by Bernhard Pfeifer.
Das Logo von HNP DataTech Consulting GmbH (`gui/img/hnp-logo*.png`) ist Eigentum der Firma und nicht Teil einer Open-Source-Lizenz.
Stockfish 11 (GPL-3.0) wurde nur als externes Werkzeug benutzt (Bewertung der Trainingsstellungen, Kalibrierung der Elo-Stufen) und ist nicht Teil von Steinitz.
Das Copyright gilt für den eigenen Code von Steinitz; die unten genannten Bestandteile Dritter behalten ihre Lizenzen.

Steinitz hat **keine Laufzeit-Abhängigkeiten** außer dem JDK 21. Für Tests wird JUnit 5 (EPL-2.0) verwendet.

## Wichtig: Syzygy-Prober (Entscheidung erforderlich)

`src/main/java/at/steinitz/egtb/Syzygy.java` und `SyzygyTables.java` sind eine Java-Portierung der Syzygy-Abfragelogik
von Ronald de Man in der Fassung von **python-chess** (Niklas Fiekas), die unter der **GPL-3.0** steht.
Eine Übersetzung in eine andere Programmiersprache gilt als abgeleitetes Werk.

Folgen und Optionen:

1. **Steinitz unter GPL-3.0 veröffentlichen.** Dann ist die Nutzung unproblematisch (wie bei Stockfish). Weitergabe der
   Jar-Dateien nur zusammen mit dem Quellcode bzw. einem Angebot dazu.
2. **Syzygy-Prober aus einer MIT-lizenzierten Quelle neu portieren** (z. B. *Fathom*, MIT) und die beiden Dateien
   ersetzen. Die Schnittstelle `egtb.Tablebase` bleibt gleich; die vorhandenen Tests prüfen das Ergebnis.
3. Nur interne Nutzung ohne Weitergabe – dann greift die GPL-Pflicht zur Quellcodeweitergabe nicht.

Bis zur Entscheidung enthält das Repository bewusst **keine LICENSE-Datei**.

## Weitere Quellen

| Bestandteil | Herkunft | Anmerkung |
|---|---|---|
| Polyglot-Zufallszahlen (`core/PolyglotRandom.java`) | Polyglot-Buchformat (Fabien Letouzey), Werte aus python-chess extrahiert | Reine Konstanten eines Dateiformats; nötig für Buchkompatibilität |
| Figuren-Feld-Tabellen (`eval/Evaluator.java`) | „Simplified Evaluation Function“ (Tomasz Michniewski, Chess Programming Wiki), Materialwerte nach PeSTO | Allgemein verwendete Zahlenwerte |
| Testtabellen `src/test/resources/syzygy` (KQvK, KRvK, KPvK, KBvK, KNvK) | Syzygy-Tabellen aus den Testdaten von python-chess | Nur Testdaten, nicht Teil der Auslieferung |
| Figurensatz „Colin M. L. Burnett“ (`gui/BurnettPieces.java`) | Colin M. L. Burnett, Wikimedia Commons (SVG, über python-chess) | Lizenz laut Wikimedia Commons: GFDL, BSD und GPL (wahlweise); hier unter BSD mit Namensnennung verwendet |
| ECO-Eröffnungsnamen (`src/main/resources/at/steinitz/io/openings.tsv`) | lichess-org/chess-openings | CC0 1.0 (gemeinfrei) |
| Alternativer Figurensatz | Unicode-Glyphen der installierten Systemschrift | keine eingebetteten Grafiken |

## Endspieldatenbanken und Eröffnungsbücher

Syzygy-Dateien werden **nicht ausgeliefert** (N-09). Bezugsquelle z. B. https://tablebase.lichess.ovh/tables/standard/ oder
http://tablebase.sesse.net/syzygy/. 3–5 Steine ≈ 1 GB, 6 Steine ≈ 150 GB, 7 Steine ≈ 17 TB.
Polyglot-Bücher sind ebenfalls nicht enthalten; jedes `.bin`-Buch im Polyglot-Format funktioniert.
