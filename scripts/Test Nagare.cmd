@echo off
setlocal
rem Double-click to run what CI runs: unit tests, Android lint and a debug build.
cd /d "%~dp0.."
rem PowerShell 7 (pwsh) if installed, else the built-in Windows PowerShell 5.1.
set "PS=powershell"
where pwsh >nul 2>nul && set "PS=pwsh"
%PS% -NoProfile -ExecutionPolicy Bypass -File "%~dp0run.ps1" test %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Tests failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
