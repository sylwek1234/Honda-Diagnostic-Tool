@echo off
title Honda VFR800F RC79 Diagnostic Tool - installation
echo.
echo  This will: create Python venv + install dependencies + create desktop shortcuts
echo  Requires Python 3.9+ installed on this computer (python.org, "Add to PATH").
echo.
where py >nul 2>nul
if errorlevel 1 (
  echo ERROR: Python launcher "py" not found. Install Python first: https://www.python.org/downloads/
  pause
  exit /b 1
)
py -3 -m venv .venv
.venv\Scripts\pip install --quiet -e ".[gui]"
if errorlevel 1 (
  echo ERROR: pip install failed - check internet connection and Python version.
  pause
  exit /b 1
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0make-shortcut.ps1"
echo.
echo DONE. Start the app from the desktop icon: "Honda VFR800F RC79 Diagnostic Tool"
pause
