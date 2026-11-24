@echo off
rem Runs all unit tests (JVM + Robolectric, including the local-seeder torrent test). Extra arguments go to Gradle.
rem Windows launcher for test.ps1: double-click it, or run it from cmd or PowerShell.
setlocal
set "NAGARE_LAUNCHER=%~nx0"
call "%~dp0lib.cmd" %*
exit /b %ERRORLEVEL%
