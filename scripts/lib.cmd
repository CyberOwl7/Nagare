@echo off
rem Shared by the scripts\*.cmd launchers; not meant to be run directly.
rem Runs the .ps1 script with the launcher's name in PowerShell 7 if installed, otherwise Windows PowerShell,
rem bypassing the execution policy for this one run, so no system setting needs to change. When the launcher was
rem double-clicked in Explorer, the window stays open at the end so the output can be read (not when CI or
rem NAGARE_NO_PAUSE is set).
if not defined NAGARE_LAUNCHER (
  echo error: run one of the other scripts\*.cmd files, not lib.cmd 1>&2
  exit /b 1
)
rem NAGARE_POWERSHELL picks the PowerShell to use (CI sets it to test Windows PowerShell 5.1).
if defined NAGARE_POWERSHELL (
  set "NAGARE_PS=%NAGARE_POWERSHELL%"
) else (
  set "NAGARE_PS=powershell"
  where pwsh >nul 2>nul && set "NAGARE_PS=pwsh"
)
"%NAGARE_PS%" -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0%NAGARE_LAUNCHER:.cmd=.ps1%" %*
set "NAGARE_RC=%ERRORLEVEL%"
if defined CI exit /b %NAGARE_RC%
if defined NAGARE_NO_PAUSE exit /b %NAGARE_RC%
setlocal EnableDelayedExpansion
set "NAGARE_CMDLINE=!CMDCMDLINE!"
if /i not "!NAGARE_CMDLINE:%NAGARE_LAUNCHER%=!" == "!NAGARE_CMDLINE!" (
  echo.
  pause
)
exit /b %NAGARE_RC%
