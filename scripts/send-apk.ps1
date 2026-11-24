# Sends the newest built APK to the phone over Wi-Fi: open the link it prints on the phone. No USB or debugging
# needed. Double-click "Send APK to phone.cmd".
. "$PSScriptRoot\lib.ps1"
$apk = Find-UniversalApk
if (-not $apk) { Die "No APK built yet. Double-click 'Build Nagare (debug).cmd' or 'Build Nagare (release).cmd' first." }
Write-Host "Newest APK: $($apk.FullName)  (built $($apk.LastWriteTime))" -ForegroundColor Cyan
Send-ApkOverWifi $apk
