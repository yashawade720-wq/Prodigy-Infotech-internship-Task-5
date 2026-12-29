@echo off
setlocal
cd /d "%~dp0"

if not exist out mkdir out
echo Compiling Java source files...
javac -encoding UTF-8 -d out src\com\scraper\*.java
if errorlevel 1 (
    echo Compilation failed.
    pause
    exit /b 1
)

echo Starting server on http://localhost:8080 ...
java -cp out com.scraper.Main %*
