@echo off
setlocal
rem Double-click to publish a release built on this PC: asks for the version, bumps it, tags it, builds the signed APKs here with your release key, pushes and publishes the GitHub Release with the GitHub CLI (gh).
cd /d "%~dp0.."
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0release.ps1" -Local %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Release failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
