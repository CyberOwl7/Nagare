@echo off
rem Builds the debug app, installs it on the connected device/emulator and launches it.
rem Windows launcher for run.ps1: double-click it, or run it from cmd or PowerShell.
setlocal
set "NAGARE_LAUNCHER=%~nx0"
call "%~dp0lib.cmd" %*
exit /b %ERRORLEVEL%
