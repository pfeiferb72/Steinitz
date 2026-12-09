#!/usr/bin/env sh
# UCI-Wrapper für Schach-Frontends (Arena, Cute Chess, Banksia, …): als Engine-Befehl eintragen.
DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="$DIR/steinitz-engine.jar"
[ -f "$JAR" ] || JAR="$DIR/steinitz.jar"
exec java -XX:+UseParallelGC -Xss8m -jar "$JAR" --uci "$@"
