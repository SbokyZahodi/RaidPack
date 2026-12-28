@echo off
cd /d "%~dp0"
echo Starting Project Y Armor Studio at http://127.0.0.1:8771 ...
start "" "http://127.0.0.1:8771"
node server.mjs
pause
