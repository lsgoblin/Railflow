@echo off
setlocal
cd /d "%~dp0..\.."
echo RailFlow cab demo: http://127.0.0.1:18766/
echo Leave this window open. Press Ctrl+C to stop.
java demos/cab/Serve.java
if errorlevel 1 pause
