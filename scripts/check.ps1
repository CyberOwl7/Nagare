# What CI runs: unit tests, Android lint and a debug build. The Windows job of .github/workflows/ci.yml runs it.
. "$PSScriptRoot\lib.ps1"
Step 'Checking Java'; Require-Java
Step 'Checking the Android SDK'; Require-Sdk
Step 'Tests, lint and debug build'; Invoke-Gradle :buildSrc:test test lintDebug assembleDebug
Write-Host "`nAll checks passed." -ForegroundColor Green
