@echo off
setlocal
rem Double-click to send the newest built APK to the phone over Wi-Fi (open the link it prints on the phone).
rem Builds one first if there is none or it is older than the latest changes.
cd /d "%~dp0.."
rem PowerShell 7 (pwsh) if installed, else the built-in Windows PowerShell 5.1.
set "PS=powershell"
where pwsh >nul 2>nul && set "PS=pwsh"
%PS% -NoProfile -ExecutionPolicy Bypass -File "%~dp0run.ps1" send-apk %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Sending failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
