# Runs all unit tests (JVM + Robolectric, including the local-seeder torrent test). Extra arguments go to Gradle.
. "$PSScriptRoot\lib.ps1"
Require-Java; Require-Sdk
Invoke-Gradle test @args
