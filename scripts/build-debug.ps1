# Builds debug APKs (per ABI + universal) into dist\.
. "$PSScriptRoot\lib.ps1"
Require-Java; Require-Sdk
Invoke-Gradle assembleDebug
Copy-ToDist debug
