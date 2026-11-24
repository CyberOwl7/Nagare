# Runs all unit tests (JVM + Robolectric, including the local-seeder torrent test). Extra arguments go to Gradle.
# Double-click "Run tests.cmd".
. "$PSScriptRoot\lib.ps1"
Step 'Checking Java'; Require-Java
Step 'Checking the Android SDK'; Require-Sdk
Step 'Running the tests'; Invoke-Gradle test @args
Write-Host "`nAll tests passed." -ForegroundColor Green
