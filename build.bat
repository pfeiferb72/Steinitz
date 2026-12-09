@echo off
rem Build ohne Maven (Windows): benoetigt JDK 21. Erzeugt dist\steinitz.jar und dist\steinitz-engine.jar.
setlocal
cd /d "%~dp0"
if exist build rmdir /s /q build
if exist dist rmdir /s /q dist
mkdir build\classes dist
dir /s /b src\main\java\*.java > build\sources.txt
javac --release 21 -encoding UTF-8 -d build\classes @build\sources.txt || exit /b 1
xcopy /e /q /y src\main\resources build\classes\ >nul
mkdir build\classes\META-INF
copy NOTICE build\classes\META-INF\NOTICE >nul
jar --create --manifest scripts\manifest.txt --file dist\steinitz.jar --main-class at.steinitz.Steinitz -C build\classes . || exit /b 1
xcopy /e /q /y build\classes build\engine\ >nul
rmdir /s /q build\engine\at\steinitz\gui
jar --create --manifest scripts\manifest.txt --file dist\steinitz-engine.jar --main-class at.steinitz.Steinitz -C build\engine . || exit /b 1
copy scripts\steinitz-uci.bat dist\ >nul
copy scripts\steinitz-uci.sh dist\ >nul
echo Fertig: dist\steinitz.jar, dist\steinitz-engine.jar
