@echo off
cd /d "%~dp0"
node "%~dp0nova-desktop.mjs" stop
echo.
pause
