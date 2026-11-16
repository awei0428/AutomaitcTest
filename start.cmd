@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-all.ps1"
if errorlevel 1 (
  echo.
  echo Start failed. Check the message above and data\runtime\logs.
  pause
  exit /b 1
)
echo.
echo Services will keep running after this window closes.
pause
