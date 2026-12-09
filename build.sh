#!/usr/bin/env bash
# Build ohne Maven: benötigt nur ein JDK 21 (javac, jar).
# Erzeugt dist/steinitz.jar (Engine + GUI) und dist/steinitz-engine.jar (headless).
# Tests laufen mit Maven: mvn verify
set -euo pipefail
cd "$(dirname "$0")"
rm -rf build dist
mkdir -p build/classes dist
javac --release 21 -encoding UTF-8 -d build/classes $(find src/main/java -name '*.java')
cp -r src/main/resources/. build/classes/
mkdir -p build/classes/META-INF && cp NOTICE build/classes/META-INF/NOTICE
jar --create --manifest scripts/manifest.txt --file dist/steinitz.jar --main-class at.steinitz.Steinitz -C build/classes .
mkdir -p build/engine
cp -r build/classes/. build/engine/
rm -rf build/engine/at/steinitz/gui
jar --create --manifest scripts/manifest.txt --file dist/steinitz-engine.jar --main-class at.steinitz.Steinitz -C build/engine .
cp scripts/steinitz-uci.sh scripts/steinitz-uci.bat dist/
chmod +x dist/steinitz-uci.sh
echo "Fertig: dist/steinitz.jar, dist/steinitz-engine.jar"
