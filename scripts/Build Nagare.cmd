@echo off
setlocal
rem Double-click to build Nagare: asks Release or Debug (Enter = Release), builds the APK into dist\, then installs it
rem on a phone connected over USB or offers to send it over Wi-Fi. "Build Nagare.cmd debug" (or release) skips the question.
cd /d "%~dp0.."
rem PowerShell 7 (pwsh) if installed, else the built-in Windows PowerShell 5.1.
set "PS=powershell"
where pwsh >nul 2>nul && set "PS=pwsh"
rem Gets the latest commits from GitHub first, then runs this file again so its new version is used. All in one
rem block: cmd reads a batch file as it goes, and the pull may change this file.
if not defined NAGARE_PULLED (
  %PS% -NoProfile -ExecutionPolicy Bypass -File "%~dp0run.ps1" pull
  set "NAGARE_PULLED=1"
  call "%~f0" %*
  exit /b
)
%PS% -NoProfile -ExecutionPolicy Bypass -File "%~dp0run.ps1" build %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Build failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
