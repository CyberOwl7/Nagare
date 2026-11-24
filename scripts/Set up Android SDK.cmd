@echo off
setlocal
rem Double-click to install the Android SDK pieces Nagare needs (the build files also do this by themselves).
cd /d "%~dp0.."
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-sdk.ps1" %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Setup failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
