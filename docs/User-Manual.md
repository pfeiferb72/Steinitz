# User manual – STEINITZ 1.4.1

[![HNP DataTech Consulting GmbH](img/hnp-logo.png)](https://hnp-datatech.at)

*Software by Bernhard Pfeifer · [HNP DataTech Consulting GmbH](https://hnp-datatech.at) · © 2026 Bernhard Pfeifer, HNP DataTech Consulting GmbH*

## Install and run

Requires **Java 21**. Build with `mvn verify` (output in `target/`) or `./build.sh` / `build.bat` (output in `dist/`).
Start the GUI with `java -jar steinitz.jar`; switch the language under *Ansicht → Sprache → English*.

## GUI

- **New game** (Ctrl+N): mode (human–engine, engine–engine, human–human), colour, time control (game time + increment,
  time per move, fixed depth, node limit), strength per side (Elo 800 – full strength), optional start FEN.
- **Moves:** drag & drop, click piece then target, keyboard (arrows + Space/Enter) or type SAN/UCI below the move list.
- **Navigation:** bar below the board (|◀ ◀ ▶ ▶|), arrow keys ←/→ (move back/forward), ↑/↓ (start/end), move list, Home/End,
  Ctrl+Z / Ctrl+Y – during and after the game. Playing from an earlier position replaces the continuation.
- **Change time / continue** (Ctrl+T): new time for both sides; after a time loss Steinitz offers to continue with new time.
- **Strength display:** each clock shows the engine strength or your own Elo and whether the game is rated.
- **Your Elo rating** (Tools → *My Elo rating…*): start 1500, K = 40 for the first 20 games, then 20; rated are
  human-vs-engine games from the initial position without takebacks, analysis or time changes. Stored in `~/.steinitz/elo.csv`.
  The engine Elo scale is not calibrated against humans.
- **View:** flip (Ctrl+F), 3D (Ctrl+3; drag to rotate, wheel to zoom), dark/light theme, font size, language,
  piece set (Colin M. L. Burnett – default – or Unicode symbols).
- **Analysis mode** (Ctrl+Shift+A): infinite multi-line analysis, best-move arrow, evaluation graph, WDL/DTZ with tablebases.
- **Pondering:** after its move the engine keeps thinking on your time and fills the hash table. Switch off under
  Engine → Settings → *Pondering*; disabled automatically when the engine strength is limited.
- **Training** menu (never rated):
  - *Opening training* (Ctrl+E): search a line of the built-in ECO list by name or code or pick a random one; *Quiz* — you
    play your colour, wrong moves are rejected and counted, Ctrl+H shows the move; *Demonstrate* — step through with →/←.
    Afterwards continue against the engine or take the next line.
  - *Endgame training* (Ctrl+G): KQvK, KRvK, KBBvK, KBNvK (no tables needed); KPvK, KvKP (draw), KQvKR, KQvKP, Lucena and
    Philidor (need Syzygy). With tables every move is checked ("win thrown away", Ctrl+Z to retry), DTZ is shown and
    the engine defends perfectly.
- **Analyse game** (Tools): marks inaccuracies (?!), mistakes (?) and blunders (??), shows a report.
- **PGN/FEN:** load/save PGN, copy PGN/FEN, paste FEN.

## Opening book and tablebases

Engine → *Load opening book…* (Polyglot `.bin`). Engine → *Choose Syzygy folder…* (`.rtbw`/`.rtbz`, 3–7 pieces).
UCI: `BookFile`, `OwnBook`, `SyzygyPath` (several folders separated by `;` on Windows or `:` elsewhere), `SyzygyProbeDepth`.

Opening display: above the move list Steinitz shows the ECO code and name (e.g. "B20 · Sicilian Defense"), marks
book moves ("book move", italic in the move list) and writes `ECO`/`Opening` tags when saving PGN. Names come from a
built-in ECO list (about 3,400 lines), matched by position so transpositions are recognised.

## UCI

Use `steinitz-uci.bat` / `steinitz-uci.sh` as the engine command in Arena, Cute Chess, Banksia etc., or run
`java -jar steinitz-engine.jar --uci`. TCP: `--tcp --port 7777` (loopback only; LAN requires `--bind <lan-ip> --password <pw>`,
first client line `auth <pw>`).

Options: `Hash`, `Threads`, `MultiPV`, `Ponder`, `OwnBook`, `BookFile`, `SyzygyPath`, `SyzygyProbeDepth`, `EvalFile`,
`EvalFileWeight`, `UCI_LimitStrength`, `UCI_Elo` (900–2600, calibrated against Stockfish 11 – see the German manual, section 2c), `Move Overhead`, `Clear Hash`.
Extra commands: `d`, `eval`, `perft N`, `bench [depth]`.

## Reinforcement learning

```
java -jar steinitz.jar --train --out training --generations 20 --games 256 --nodes 3000 --gate-games 200 --dashboard 8787
java -jar steinitz.jar --train --validate training/best.snn classical --games 1000
```

Each generation: self-play → training (target mixes game result and search score, `--lambda`) → gating match →
accept or reject. Output: `best.snn`, per-generation nets and PGNs, `metrics.csv`, `report.md`; live dashboard at
http://127.0.0.1:8787/. Load a net with `setoption name EvalFile value training/best.snn`.

## Tournaments and tools

```
java -jar steinitz.jar --tournament --engine "name=Steinitz" --engine "name=S1800,elo=1800" \
     --engine "name=SF,cmd=/usr/local/bin/stockfish,option.Threads=1" --games 20 --tc 10+0.1
java -jar steinitz.jar --analyze game.pgn --depth 12 --out report.md
java -jar steinitz.jar --perft 6 | --bench 10 | --smp 11
```

Custom evaluation terms: implement `at.steinitz.eval.EvalPlugin`, register it in
`META-INF/services/at.steinitz.eval.EvalPlugin`, put the jar on the classpath.
