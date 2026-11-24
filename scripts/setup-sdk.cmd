@echo off
rem Installs the Android SDK pieces Nagare needs (command-line tools, platform, build tools, platform-tools).
rem Windows launcher for setup-sdk.ps1: double-click it, or run it from cmd or PowerShell.
setlocal
set "NAGARE_LAUNCHER=%~nx0"
call "%~dp0lib.cmd" %*
exit /b %ERRORLEVEL%
