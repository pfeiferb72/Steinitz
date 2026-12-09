@echo off
rem UCI-Wrapper fuer Schach-Frontends (Arena, Cute Chess, Banksia, ...): als Engine-Befehl eintragen.
set "DIR=%~dp0"
set "JAR=%DIR%steinitz-engine.jar"
if not exist "%JAR%" set "JAR=%DIR%steinitz.jar"
java -XX:+UseParallelGC -Xss8m -jar "%JAR%" --uci %*
