@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\run.ps1" -TestOnly
set "RESULT=%errorlevel%"
echo.
echo Test command finished with exit code %RESULT%.
pause
exit /b %RESULT%
