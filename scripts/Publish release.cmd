@echo off
setlocal
rem Double-click to publish a release built on this PC: suggests the next version (Enter takes it), checks everything,
rem asks to go ahead, then bumps the version, builds the signed APK here and uploads it to a GitHub Release with gh.
rem Run it again after a failed push or upload: it finishes that release.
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
%PS% -NoProfile -ExecutionPolicy Bypass -File "%~dp0run.ps1" publish %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (echo. & echo Publishing failed, see the messages above.)
echo.
if not defined CI if not defined NAGARE_NO_PAUSE pause
exit /b %RC%
