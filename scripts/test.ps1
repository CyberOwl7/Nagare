# Runs all unit tests.
. "$PSScriptRoot\lib.ps1"
Require-Java; Require-Sdk
Invoke-Gradle test @args
