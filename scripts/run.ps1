# Builds the debug app, installs it on the connected device/emulator and launches it.
. "$PSScriptRoot\lib.ps1"
Require-Java; Require-Sdk; Require-Device
Invoke-Gradle assembleDebug
$adb = Get-Adb
Invoke-Native $adb install -r (Get-DeviceApk debug)
Invoke-Native $adb shell am start -n io.github.cyberowl7.nagare.debug/io.github.cyberowl7.nagare.MainActivity
