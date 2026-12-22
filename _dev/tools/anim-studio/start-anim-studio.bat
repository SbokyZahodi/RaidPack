@echo off
setlocal
cd /d "%~dp0"
echo Starting Project Y Animation Studio on http://127.0.0.1:8770 ...
start "" "http://127.0.0.1:8770"
node server.mjs
pause
