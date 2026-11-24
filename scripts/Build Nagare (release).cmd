@echo off
setlocal
rem Double-click to build Nagare (release, signed with your release key) and install it on a phone connected over USB, or send it over Wi-Fi.
cd /d "%~dp0.."
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build-release.ps1" %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Build failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
