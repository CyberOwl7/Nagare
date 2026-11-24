# Installs the release APK from dist\ (run build-release.ps1 first) on the connected device.
. "$PSScriptRoot\lib.ps1"
Require-Device
$adb = Get-Adb
$abi = (& $adb shell getprop ro.product.cpu.abi).Trim()
$apk = Get-ChildItem "dist\nagare-*-$abi-release.apk" -ErrorAction SilentlyContinue | Select-Object -Last 1
if (-not $apk) { $apk = Get-ChildItem "dist\nagare-*-universal-release.apk" -ErrorAction SilentlyContinue | Select-Object -Last 1 }
if (-not $apk) { Die 'No release APK in dist\. Run scripts\build-release.ps1 first.' }
& $adb install -r $apk.FullName
& $adb shell am start -n io.github.cyberowl7.nagare/io.github.cyberowl7.nagare.MainActivity
