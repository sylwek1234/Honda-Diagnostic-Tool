@echo off
title Honda VFR800F RC79 Diagnostic Tool - SIMULATOR
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0sync.ps1" -Sim
pause
