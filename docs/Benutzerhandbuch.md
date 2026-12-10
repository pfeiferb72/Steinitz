# Benutzerhandbuch – STEINITZ 1.4.0

[![HNP DataTech Consulting GmbH](img/hnp-logo.png)](https://hnp-datatech.at)

*Software by Bernhard Pfeifer · [HNP DataTech Consulting GmbH](https://hnp-datatech.at) · © 2026 Bernhard Pfeifer, HNP DataTech Consulting GmbH*

## 1. Installation

1. **Java 21** installieren (z. B. Eclipse Temurin 21).
2. Programm bauen: `mvn verify` (Ergebnis in `target/`) oder ohne Maven `./build.sh` bzw. `build.bat` (Ergebnis in `dist/`).
3. Starten: Doppelklick auf `steinitz.jar` oder `java -jar steinitz.jar`.

Empfehlung: mindestens 4 GB RAM; für große Hash-Tabellen `java -Xmx8g -jar steinitz.jar`.

## 2. Oberfläche

- **Neue Partie** (Strg+N): Modus (Mensch–Engine, Engine–Engine, Mensch–Mensch), eigene Farbe, Zeitkontrolle
  (Festzeit + Inkrement, Zeit pro Zug, feste Tiefe, Knotenlimit), Spielstärke je Seite (Elo 900 bis volle Stärke 2600, kalibriert – siehe Abschnitt 2c),
  optional eine Startstellung als FEN.
- **Züge eingeben:** Figur ziehen (Drag & Drop), nacheinander Figur und Zielfeld anklicken, per Tastatur
  (Pfeiltasten + Leertaste/Enter) oder als Text im Feld unter der Zugliste (`Nf3`, `e2e4`, `O-O`).
  Bei Umwandlungen erscheint eine Auswahl.
- **Navigation:** Leiste unter dem Brett (|◀ ◀ ▶ ▶|), Pfeiltasten ←/→ (Zug zurück/vor) und ↑/↓ (Anfang/Ende),
  Zugliste anklicken, Pos1/Ende, Strg+Z/Strg+Y. Das funktioniert während und nach der Partie.
  Wird in einer früheren Stellung gezogen, ersetzt der neue Zug die Fortsetzung.
- **Bedenkzeit ändern / weiterspielen** (Strg+T): neue Zeit für Weiß und Schwarz plus Inkrement. Nach einer
  Zeitüberschreitung fragt Steinitz automatisch, ob mit neuer Zeit weitergespielt werden soll.
- **Stärkeanzeige:** Unter jeder Uhr steht die Stärke der Engine („Engine · Elo 1800“ bzw. „volle Stärke“) und beim
  Menschen die eigene Elo-Wertung samt Hinweis, ob die laufende Partie gewertet wird.
- **Eigene Elo-Wertung** (Werkzeuge → *Meine Elo-Wertung…*): siehe Abschnitt 2a.
- **Ansicht:** Brett drehen (Strg+F), 3D-Ansicht (Strg+3; mit der Maus drehen, Mausrad zoomt), dunkles/helles Design,
  Schriftgröße, Sprache Deutsch/Englisch, **Figurensatz** (Colin M. L. Burnett – Standard – oder Unicode-Symbole).
- **Analysemodus** (Strg+Umschalt+A): unendliche Analyse mit mehreren Varianten (MultiPV, Einstellungen), grüner Pfeil
  für den besten Zug, Bewertungsgraph, bei geladener Endspieldatenbank WDL und DTZ.
- **Pondern:** Nach ihrem Zug rechnet die Engine in deiner Bedenkzeit weiter („rechnet in deiner Bedenkzeit mit …“).
  Die Ergebnisse landen in der Hash-Tabelle; nach deinem Zug antwortet sie dadurch stärker bzw. schneller. Abschaltbar unter
  Engine → Einstellungen → *Pondern*. Bei begrenzter Spielstärke (Elo-Einstellung) pondert die Engine nicht.
- **Sofort ziehen** (Strg+M): Engine bricht die Rechnung ab und zieht; in der eigenen Zugphase übernimmt die Engine die Seite.
- **Partie analysieren** (Werkzeuge): bewertet jeden Zug, markiert Ungenauigkeiten (?!), Fehler (?) und grobe Fehler (??)
  in der Zugliste und zeigt einen Bericht, der als Markdown gespeichert werden kann.
- **PGN/FEN:** Partie → PGN laden/speichern, PGN kopieren, FEN kopieren/einfügen.

## 2a. Eigene Elo-Wertung

Steinitz führt eine Elo-Zahl für dich, sobald du gegen die Engine spielst.

- **Gewertet** wird eine Partie *Mensch gegen Engine* aus der Grundstellung, wenn sie regulär endet (Matt, Patt, Remisregel,
  Zeit, Aufgabe) und du **keinen Zug zurückgenommen**, nicht die Seite gewechselt, den Analysemodus nicht benutzt und die
  Bedenkzeit nicht geändert hast. Die Uhr zeigt jeweils „gewertet“ oder „ungewertet“.
- **Berechnung:** Startwert 1500. Erwartung E = 1/(1+10^((Engine-Elo − deine Elo)/400)), neue Wertung = alt + K·(Ergebnis − E).
  In den ersten 20 Partien K = 40 (vorläufig, angezeigt mit „?“), danach K = 20.
- **Gegnerstärke:** die eingestellte Engine-Elo; volle Stärke zählt als 2600.
- **Verlauf:** Werkzeuge → *Meine Elo-Wertung…* zeigt Diagramm, Tabelle und Bilanz; dort lässt sich die Wertung auch zurücksetzen.
  Gespeichert wird in `~/.steinitz/elo.csv`.
- **Hinweis:** Die Engine-Stufen sind gegen Stockfish 11 kalibriert (Engine-Skala ähnlich CCRL, Abschnitt 2c). Deine Zahl zeigt
  zuverlässig deinen Fortschritt; mit einer FIDE- oder Online-Wertung ist sie nur grob vergleichbar.

## 2c. Spielstärke-Stufen (ab Version 1.4)

Die Elo-Einstellung ist **gemessen**: Jede Stufe hat Partien (10 s + 0,1 s) gegen Stockfish 11 mit `UCI_LimitStrength`/`UCI_Elo`
gespielt; Zwischenwerte werden interpoliert. Bis Version 1.3 war die Skala nur geschätzt – „1500“ spielte damals etwa wie 1260.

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

So wird geschwächt: In den unteren Stufen rechnet die Engine nur wenige Knoten bzw. Halbzüge tief und wählt zufällig unter den
besten Kandidaten (umso breiter, je schwächer), dadurch übersieht sie vor allem tiefere Taktik statt grundlos Figuren einzustellen.
Ab Stufe 0,8 wird nur noch das Knotenbudget begrenzt. Die Messungen haben je ± 80–120 Elo Unsicherheit (95 %).

## 2b. Training

Menü **Training**. Trainingspartien zählen nie für die Elo-Wertung; Bedenkzeit und Stärke werden danach wiederhergestellt.

**Eröffnungstraining** (Strg+E): Aus der eingebauten ECO-Liste (ca. 3 400 Varianten) eine Linie suchen – nach Namen
(„Sizilianisch“, „Najdorf“, „Queen's Gambit“) oder ECO-Code („B90“) – oder eine *zufällige Linie* wählen und die eigene Farbe festlegen.

- *Abfragen:* Du spielst deine Farbe, Steinitz die Gegenzüge der Linie. Falsche Züge werden **nicht ausgeführt**, sondern
  als Fehler gezählt (mit Hinweis, wenn der Zug laut geladenem Eröffnungsbuch zwar Theorie ist, aber nicht zu dieser Linie gehört).
  Strg+H zeigt den richtigen Zug als Pfeil. Am Ende: Auswertung (gefundene Züge, Fehler, Hinweise) und die Wahl
  *Gegen die Engine weiterspielen*, *Nächste Linie* oder *Fertig*.
- *Vorführen:* Die Linie wird geladen und kann mit → / ← Zug für Zug durchgegangen werden.

**Endspieltraining** (Strg+G): Zufällige Übungsstellungen, Weiß am Zug, die Engine verteidigt mit voller Stärke.

| Aufgabe | Ziel | Syzygy nötig |
|---|---|---|
| Dame gegen König, Turm gegen König, zwei Läufer, Läufer + Springer | Matt setzen | nein |
| Bauer gegen König | gewinnen | ja (3 Steine) |
| König gegen Bauer | Remis halten | ja (3 Steine) |
| Dame gegen Turm, Dame gegen Bauer | gewinnen | ja (4 Steine) |
| Lucena (Turm + Bauer gegen Turm) | gewinnen | ja (5 Steine) |
| Philidor (Turm gegen Turm + Bauer) | Remis halten | ja (5 Steine) |

Mit geladenen Syzygy-Tabellen ist jede Stellung garantiert gewonnen bzw. remis, die Engine verteidigt perfekt, und **jeder
deiner Züge wird geprüft**: „Gewinn verspielt!“ bzw. „Stellung jetzt verloren!“ erscheint sofort – Strg+Z nimmt den Zug zurück.
Bei Gewinnaufgaben zeigt die Leiste den DTZ-Wert (Züge bis zur nächsten Bauernumwandlung/zum Schlagzug bzw. Matt). Remisaufgaben
sind nach 15 gehaltenen Zügen gelöst. Strg+H zeigt den besten Zug. Gelöste Aufgaben werden im Auswahldialog mitgezählt.
Ohne Tabellen sind nur die Grundmatts verfügbar.

## 3. Eröffnungsbuch

Engine → *Eröffnungsbuch laden…* und eine Polyglot-Datei (`.bin`) wählen. Die Engine wählt Buchzüge gewichtet zufällig,
danach rechnet sie selbst.

**Eröffnungsanzeige:** Über der Zugliste steht die erkannte Eröffnung mit ECO-Code und Namen, z. B.
„B20 · Sizilianische Verteidigung“ oder „D06 · Damengambit“. Hat die Engine den letzten Zug aus dem Buch gespielt, steht
dahinter „Buchzug“; Buchzüge erscheinen in der Zugliste kursiv. Nach dem Verlassen der bekannten Theorie bleibt die zuletzt
erkannte Eröffnung stehen. Die Erkennung arbeitet über die Stellung, Zugumstellungen werden also richtig zugeordnet.
Die Namen stammen aus einer eingebauten ECO-Liste mit rund 3 400 Varianten; die Eröffnungsfamilie wird auf Deutsch
angezeigt, Variantennamen bleiben englisch. Beim Speichern als PGN werden die Tags `ECO` und `Opening` gesetzt; per UCI
meldet die Engine Buchzüge als `info string Buchzug e7e5 (C20 King's Pawn Game)`.

Hinweis: Polyglot-Bücher selbst enthalten keine Eröffnungsnamen – die Bezeichnung kommt aus der ECO-Liste. Defekte Dateien werden mit einer Meldung abgelehnt; die Engine spielt ohne Buch weiter.
Per UCI: `setoption name BookFile value C:\Buecher\buch.bin` und `setoption name OwnBook value true`.

## 4. Endspieldatenbank (Syzygy)

Syzygy-Dateien (`.rtbw` und `.rtbz`) herunterladen (siehe [Lizenzhinweise](Lizenzhinweise.md)) und das Verzeichnis
über Engine → *Syzygy-Verzeichnis wählen…* eintragen. Mehrere Verzeichnisse per UCI mit `;` (Windows) bzw. `:` trennen:
`setoption name SyzygyPath value /tb/345;/tb/6`.
Mit ≤ N Steinen (N = größte geladene Tabelle) spielt die Engine tabellenperfekt; im Analysemodus werden WDL und DTZ angezeigt.
`SyzygyProbeDepth` legt fest, ab welcher Resttiefe in der Suche abgefragt wird (Standard 1).

## 5. Einsatz als Engine in anderen Programmen (UCI)

- **Arena / Cute Chess / Banksia:** neue UCI-Engine anlegen, Befehl `steinitz-uci.bat` (Windows) bzw. `steinitz-uci.sh`.
- **Kommandozeile:** `java -jar steinitz-engine.jar --uci`.
- **Netzwerk (TCP):** `java -jar steinitz.jar --tcp --port 7777` (nur 127.0.0.1). Für das lokale Netz:
  `--bind 192.168.1.10 --password geheim`; der Client sendet zuerst `auth geheim`. Öffentliche Adressen werden abgelehnt.

UCI-Optionen:

| Option | Standard | Bedeutung |
|---|---|---|
| Hash | 256 | Transpositionstabelle in MB (1–65536) |
| Threads | 1 | Such-Threads (Lazy SMP, bis 256) |
| MultiPV | 1 | Anzahl ausgegebener Varianten |
| Ponder | false | Rechnen in der gegnerischen Bedenkzeit |
| OwnBook / BookFile | true / leer | Polyglot-Buch |
| SyzygyPath / SyzygyProbeDepth | leer / 1 | Endspieldatenbank |
| EvalFile / EvalFileWeight | leer / 100 | Netzdatei (`.snn`) und Gewicht in % |
| UCI_LimitStrength / UCI_Elo | false / 2600 | Spielstärke begrenzen (900–2600, kalibriert) |
| Move Overhead | 30 | Sicherheitspuffer je Zug in ms |
| Clear Hash | – | Hash-Tabelle leeren |

Zusätzliche Befehle (nicht UCI-Standard): `d` (Brett anzeigen), `eval`, `perft N`, `bench [Tiefe]`.

## 6. Reinforcement Learning

GUI: Werkzeuge → *Reinforcement Learning…* – Generationen, Partien je Generation, Knoten je Zug, Gating-Partien,
Ausgabeverzeichnis, Dashboard-Port. Nach dem Lauf „Bestes Netz aktivieren“.

Kommandozeile:

```
java -jar steinitz.jar --train --out training --generations 20 --games 256 --nodes 3000 \
     --gate-games 200 --concurrency 8 --dashboard 8787
```

Schutzmechanismen (seit Version 1.1):
- **Ab Version 1.4** wurde die klassische Bewertung neu abgestimmt. Ein früher trainiertes Netz ist eine Korrektur zur *alten* Bewertung und sollte neu trainiert (oder abgeschaltet) werden.
- Das Netz darf die klassische Bewertung nur um höchstens ±50 Centipawns korrigieren (`--max-correction`).
- Training und Prüfung werden **nach Partien** getrennt; das Training stoppt, sobald der Prüffehler nicht mehr sinkt
  (Early Stopping). Findet das Netz nichts Verallgemeinerbares, bleibt seine Korrektur nahe 0.
- Exploration nur unter fast gleich guten Zügen (Abstand ≤ 25 cp) in den ersten 10 Halbzügen, keine Zufallszüge.
- Gelernt wird nur aus ruhigen Stellungen (kein Schach, kein Schlag als bester Zug).
- Übernahme nur bei positivem Gating-Ergebnis mit LOS ≥ 75 % (`--gate-los`).

Ablauf je Generation: Selbstspiel mit dem aktuellen Netz → Training auf den letzten Generationen
(Ziel: Mischung aus Partieausgang und Suchbewertung, `--lambda`) → Match Kandidat gegen Champion → Übernahme oder Verwerfen.
Ergebnisse in `training/`: `best.snn`, `genNNN.snn`, `selfplay-genNNN.pgn`, `metrics.csv`, `report.md`, `training.log`.
Das Dashboard (http://127.0.0.1:8787/) zeigt Verlust- und Elo-Verlauf live.

- Mit einem eigenen Partiekorpus starten: `--pgn korpus.pgn` (reproduzierbar mit `--seed`).
- Stärke nachweisen: `--train --validate training/best.snn classical --games 1000` (Ausgabe mit 95-%-Intervall).
- Netz verwenden: UCI `setoption name EvalFile value training/best.snn` oder GUI Engine → *Neuronales Netz laden…*.

Hinweis: Spürbare Verbesserungen brauchen sehr viele Daten (Richtwert: über 100 000 Stellungen, also tausende Partien).
Bei kurzen Läufen werden die Kandidaten meist verworfen – das ist erwartetes Verhalten und schadet der Engine nicht.

## 7. Turniere und Matches

GUI: Werkzeuge → *Engine-Match / Turnier…*: Teilnehmer zeilenweise, z. B.

```
name=Steinitz
name=Steinitz-1800,elo=1800
name=Steinitz-NN,eval=training/best.snn
name=Stockfish,cmd=/usr/local/bin/stockfish,option.Threads=1,option.Hash=64
```

Kommandozeile: `--tournament --engine "…" --engine "…" --games 20 --tc 10+0.1 --concurrency 2 --pgn turnier.pgn`.
Ausgabe: Kreuztabelle, relative Elo, je Paarung Score, Elo ± 95 %, LOS.

## 8. Weitere Werkzeuge

- `--analyze partie.pgn --depth 12 --out bericht.md` – Fehleranalyse aller Partien einer PGN-Datei.
- `--perft 6 [FEN]`, `--bench 10 [Threads]`, `--smp 11` (Skalierungsbericht 1/2/4/8 Threads).
- Eigene Bewertungsterme als Plugin: `at.steinitz.eval.EvalPlugin` implementieren, in
  `META-INF/services/at.steinitz.eval.EvalPlugin` eintragen, Jar in den Klassenpfad legen.

## 9. Fehlerbehebung

| Problem | Lösung |
|---|---|
| „Syzygy-Verzeichnis nicht gefunden“ | Pfad prüfen; Dateien müssen direkt im Verzeichnis liegen |
| Engine meldet „spiele ohne Buch“ | Datei ist kein Polyglot-Buch oder beschädigt |
| Hohe Hash-Werte → OutOfMemoryError | Java-Speicher erhöhen: `java -Xmx16g -jar …` |
| Figuren als Buchstaben | Nur beim Figurensatz „Unicode-Symbole“: Systemschrift ohne Schachsymbole – auf „Colin M. L. Burnett“ umstellen |
| Pfeiltasten bewegen ein blaues Kästchen statt zu blättern | Feld-Cursor ist aktiv (Leertaste/Enter) – Esc drücken oder ins Brett klicken |
