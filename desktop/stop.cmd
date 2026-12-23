@echo off
chcp 65001 >nul
set PYTHONIOENCODING=utf-8
cd /d "%~dp0"
if exist "%~dp0runtime\python.exe" (
  "%~dp0runtime\python.exe" "%~dp0nova_desktop.py" stop
) else (
  python "%~dp0nova_desktop.py" stop
)
echo.
pause
