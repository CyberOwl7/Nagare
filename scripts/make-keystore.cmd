@echo off
rem One-time: creates a release signing keystore and prints what to store as GitHub Actions secrets.
rem Windows launcher for make-keystore.ps1: double-click it, or run it from cmd or PowerShell.
setlocal
set "NAGARE_LAUNCHER=%~nx0"
call "%~dp0lib.cmd" %*
exit /b %ERRORLEVEL%
