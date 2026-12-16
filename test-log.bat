@echo off
title Honda VFR800F RC79 Diagnostic Tool - test log
cd /d C:\HVFR
echo Running tests, saving log to W: ...
.venv\Scripts\python.exe -m pytest tests -q --tb=short > "W:\BACKUP\Honda VFR800F Diagnostic\test-log.txt" 2>&1
echo Done. Log written to W:\BACKUP\Honda VFR800F Diagnostic\test-log.txt
pause
