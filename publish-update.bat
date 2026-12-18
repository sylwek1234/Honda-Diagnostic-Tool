@echo off
title Honda Diagnostic Tool - build + publish update
cd /d C:\HVFR
echo.
echo === 1/2 BUILD EXE (sync W: -^> C:, tests, PyInstaller) ===
call build-exe.bat < NUL
if not exist dist\HondaDiagnosticTool.exe (
  echo BUILD FAILED - not publishing.
  pause
  exit /b 1
)
echo.
echo === 2/2 PUBLISH TO UPDATE SERVER (88.156.223.110) ===
.venv\Scripts\python.exe tools\publish_update.py %*
if errorlevel 1 (
  echo.
  echo PUBLISH FAILED.
  pause
  exit /b 1
)
echo.
echo PUBLISHED - installed apps will offer the update on next start.
pause
