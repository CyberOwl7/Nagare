@echo off
setlocal
rem Double-click to rebuild Nagare from scratch: stops Gradle, deletes all build outputs and caches, refreshes the
rem dependencies, runs the unit tests and builds the debug and (if the release key exists) release APKs into dist\.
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
%PS% -NoProfile -ExecutionPolicy Bypass -File "%~dp0run.ps1" rebuild %*
set "RC=%ERRORLEVEL%"
if "%RC%"=="2" (echo. & echo Debug build done; the release build was skipped, see the message above.)
if not "%RC%"=="0" if not "%RC%"=="2" (echo. & echo Rebuild failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
