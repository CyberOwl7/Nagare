# Installs the release APK from dist\ (run scripts\build-release.cmd first) on the connected device.
. "$PSScriptRoot\lib.ps1"
Require-Device
$adb = Get-Adb
$abi = Get-DeviceAbi
$apk = Get-ChildItem "dist\nagare-*-$abi-release.apk" -ErrorAction SilentlyContinue | Select-Object -Last 1
if (-not $apk) { $apk = Get-ChildItem 'dist\nagare-*-universal-release.apk' -ErrorAction SilentlyContinue | Select-Object -Last 1 }
if (-not $apk) { Die 'No release APK in dist\. Run scripts\build-release.cmd first.' }
Invoke-Native $adb install -r $apk.FullName
Invoke-Native $adb shell am start -n io.github.cyberowl7.nagare/io.github.cyberowl7.nagare.MainActivity
