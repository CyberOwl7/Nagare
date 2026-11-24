@echo off
rem Builds signed, minified release APKs into dist\.
rem Windows launcher for build-release.ps1: double-click it, or run it from cmd or PowerShell.
setlocal
set "NAGARE_LAUNCHER=%~nx0"
call "%~dp0lib.cmd" %*
exit /b %ERRORLEVEL%
