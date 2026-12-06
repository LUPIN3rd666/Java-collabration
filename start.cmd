@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\run.ps1" %*
if errorlevel 1 (
  echo.
  echo Startup failed. Read the error above or the application log in logs\.
  pause
  exit /b 1
)
