# Sends the newest built APK in dist\ to the phone over Wi-Fi: open the link it prints on the phone. No USB or
# debugging needed. Without a built APK it offers to build one first (build.ps1, which asks Release or Debug).
# Double-click "Send APK to phone.cmd".
. "$PSScriptRoot\lib.ps1"
$apk = Find-Apk
if (-not $apk) {
    if (-not (Test-Interactive)) { Die "No APK built yet. Double-click 'Build Nagare.cmd' first." }
    $answer = Read-Host 'No APK built yet. Build one now? (Y/n)'
    if ($answer -match '^[nN]') { Write-Host 'Nothing sent.'; exit 0 }
    Invoke-Child 'build.ps1' @('-NoInstall')
    if ($ChildExit -ne 0) { Die 'The build failed (see above), so there is nothing to send.' }
    $apk = Find-Apk
    if (-not $apk) { Die 'The build made no arm64-v8a APK in dist\.' }
}
Write-Host "Newest APK: $($apk.FullName)  (built $($apk.LastWriteTime))" -ForegroundColor Cyan
Send-ApkOverWifi $apk
