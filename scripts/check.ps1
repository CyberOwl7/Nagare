# What CI runs: unit tests, Android lint and a debug build.
. "$PSScriptRoot\lib.ps1"
Require-Java; Require-Sdk
Invoke-Gradle test lintDebug assembleDebug
