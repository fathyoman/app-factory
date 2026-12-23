@echo off
chcp 65001 >nul
set PYTHONIOENCODING=utf-8
cd /d "%~dp0"
if exist "%~dp0runtime\python.exe" (
  "%~dp0runtime\python.exe" "%~dp0nova_desktop.py" selftest
) else (
  python "%~dp0nova_desktop.py" selftest
)
echo.
pause
