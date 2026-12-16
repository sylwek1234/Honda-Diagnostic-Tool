@echo off
title Honda VFR800F RC79 Diagnostic Tool - REAL BIKE
echo.
echo  BEFORE RUNNING:
echo   - KKL adapter in USB, Honda 4-pin adapter in the bike DLC
echo   - ignition ON, engine OFF
echo   - laptop on BATTERY (unplug the charger - ground loop!)
echo.
pause
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0sync.ps1" -Run
pause
