@echo off
setlocal
rem Double-click to rebuild Nagare from scratch: deletes all build outputs, then builds the debug and release APKs into dist\.
cd /d "%~dp0.."
rem Gets the latest commits from GitHub first, then runs this file again so its new version is used. All in one
rem block: cmd reads a batch file as it goes, and the pull may change this file.
if not defined NAGARE_PULLED (
  powershell -NoProfile -ExecutionPolicy Bypass -Command ". .\scripts\lib.ps1; Update-FromGitHub"
  set "NAGARE_PULLED=1"
  call "%~f0" %*
  exit /b
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0rebuild.ps1" %*
set "RC=%ERRORLEVEL%"
if "%RC%"=="2" (echo. & echo Debug build done; the release build was skipped, see the message above.)
if not "%RC%"=="0" if not "%RC%"=="2" (echo. & echo Build failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
