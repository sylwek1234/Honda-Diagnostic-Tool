@echo off
title Honda Diagnostic Tool - build standalone EXE
cd /d C:\HVFR
echo.
echo  1/3  Sync code from W: (source of truth)...
robocopy "W:\BACKUP\Honda VFR800F Diagnostic" "C:\HVFR" /E /XD .venv __pycache__ /NFL /NDL /NJH /NJS /NP
if errorlevel 8 (
  echo  ERROR: sync from W: failed ^(robocopy code %errorlevel%^) - check the mapped drive.
  pause
  exit /b 1
)
echo.
echo  2/3  Dependencies...
.venv\Scripts\pip install --quiet -e ".[gui]"
.venv\Scripts\pip install --quiet pyinstaller
echo.
rem  Auto-close a running app (it locks the EXE; sessions auto-save in DB)
taskkill /IM HondaDiagnosticTool.exe /F >nul 2>&1
taskkill /IM HondaVFR800FRC79DiagnosticTool.exe /F >nul 2>&1
rem  Lock probe: fail fast with a clear message if something still holds it
powershell -NoProfile -Command "if (-not (Test-Path 'C:\HVFR\dist\HondaDiagnosticTool.exe')) { exit 0 }; try { [IO.File]::Open('C:\HVFR\dist\HondaDiagnosticTool.exe','Open','ReadWrite','None').Close(); exit 0 } catch { exit 1 }" >nul 2>&1
if errorlevel 1 (
  echo  ERROR: EXE jest uruchomiony/blokowany - zamknij aplikacje i uruchom build ponownie.
  pause
  exit /b 1
)
del dist\HondaDiagnosticTool.exe 2>nul
del dist\HondaVFR800FRC79DiagnosticTool.exe 2>nul
echo  3/3  Building EXE (2-5 minutes)...
.venv\Scripts\pyinstaller --noconfirm --clean --onefile --windowed ^
  --name HondaDiagnosticTool ^
  --icon "src\honda_vfr800f_diagnostic\ui\hvfr.ico" ^
  --add-data "src\honda_vfr800f_diagnostic\ui\hvfr.ico;honda_vfr800f_diagnostic\ui" ^
  --collect-all honda_vfr800f_diagnostic ^
  --collect-all pyqtgraph ^
  --hidden-import serial.tools.list_ports ^
  launcher_gui.py

if exist dist\HondaDiagnosticTool.exe (
  copy /y "%~dp0SIM.bat" dist\SIM.bat >nul
copy /y "%~dp0INSTRUKCJA.txt" dist\INSTRUKCJA.txt >nul
  echo.
  echo  BUILD OK:
  echo    C:\HVFR\dist\HondaDiagnosticTool.exe   ^(real ECU^)
  echo    C:\HVFR\dist\SIM.bat                              ^(simulator^)
  echo  Copy both anywhere ^(pendrive, garage laptop^) - no Python needed.
) else (
  echo  BUILD FAILED - check messages above.
)
echo.
pause
