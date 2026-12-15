@echo off
setlocal
cd /d "%~dp0"

if "%~1"=="" (
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-all.ps1" -Action Menu
) else (
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-all.ps1" %*
)
set "code=%errorlevel%"

if not "%code%"=="0" (
  echo.
  echo Command failed. Check the message above and data\runtime\logs.
)
echo.
pause
exit /b %code%
