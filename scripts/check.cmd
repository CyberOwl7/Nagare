@echo off
rem What CI runs: unit tests, Android lint and a debug build.
rem Windows launcher for check.ps1: double-click it, or run it from cmd or PowerShell.
setlocal
set "NAGARE_LAUNCHER=%~nx0"
call "%~dp0lib.cmd" %*
exit /b %ERRORLEVEL%
