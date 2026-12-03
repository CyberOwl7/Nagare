@echo off
setlocal
rem Double-click to send the newest built APK to the phone over Wi-Fi (open the link it prints on the phone).
rem Without a built APK it offers to build one first.
cd /d "%~dp0.."
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0send-apk.ps1" %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Sending failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
