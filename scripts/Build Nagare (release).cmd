@echo off
setlocal
rem Double-click to build Nagare (release, signed with your release key) and install it on a phone connected over USB, or send it over Wi-Fi.
cd /d "%~dp0.."
rem Gets the latest commits from GitHub first, then runs this file again so its new version is used. All in one
rem block: cmd reads a batch file as it goes, and the pull may change this file.
if not defined NAGARE_PULLED (
  powershell -NoProfile -ExecutionPolicy Bypass -Command ". .\scripts\lib.ps1; Update-FromGitHub"
  set "NAGARE_PULLED=1"
  call "%~f0" %*
  exit /b
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build-release.ps1" %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Build failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
