@echo off
rem Installs the release APK from dist\ (run scripts\build-release.cmd first) on the connected device.
rem Windows launcher for install-release.ps1: double-click it, or run it from cmd or PowerShell.
setlocal
set "NAGARE_LAUNCHER=%~nx0"
call "%~dp0lib.cmd" %*
exit /b %ERRORLEVEL%
