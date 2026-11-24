# Creates a NEW release signing key and sets everything up for it. Double-click "Make new release key.cmd".
# - The key goes to %USERPROFILE%\.android\nagare-release.jks, outside the repository. An existing key is NOT
#   deleted: it is renamed to nagare-release-OLD-<date>.jks (keep it while any phone has an app signed with it).
# - The password is random and saved next to it, so "Build Nagare (release).cmd" works without asking.
# - The values for the GitHub secrets are printed, the base64 text is copied to the clipboard, and the GitHub
#   secrets page is opened.
# BACK UP the .jks file (cloud drive + USB). If it is lost, installed apps can never be updated.
. "$PSScriptRoot\lib.ps1"
Require-Java
$keytool = Get-JdkTool keytool
New-Item -ItemType Directory -Force $KeyDir | Out-Null
$jks = $DefaultKeystore
$b64File = Join-Path $KeyDir 'nagare-release.keystore.base64.txt'
$alias = 'nagare'

if (Test-Path $jks) {
    Note "A release key already exists: $jks"
    Write-Host 'Apps already installed on a phone that were signed with it can only be updated by that key.'
    Write-Host 'With a new key, the app has to be uninstalled from the phone before the new build can be installed.'
    $ok = Read-Host 'Replace it with a new key? The old one is kept as a backup file. (y/N)'
    if ($ok -notmatch '^[yY]') { Write-Host 'Nothing changed.'; return }
    $stamp = Get-Date -Format 'yyyy-MM-dd-HHmmss'
    Move-Item $jks (Join-Path $KeyDir "nagare-release-OLD-$stamp.jks")
    if (Test-Path $PasswordFile) { Move-Item $PasswordFile (Join-Path $KeyDir "nagare-release-OLD-$stamp.password.txt") }
    Remove-Item $b64File -Force -ErrorAction SilentlyContinue
    Write-Host "Old key kept as nagare-release-OLD-$stamp.jks" -ForegroundColor Green
}

# Random password of letters and digits, so it is safe in every shell and in GitHub secrets.
$chars = [char[]]((48..57) + (65..90) + (97..122))
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 24
$rng.GetBytes($bytes)
$password = -join ($bytes | ForEach-Object { $chars[$_ % $chars.Length] })

$ErrorActionPreference = 'Continue'  # keytool writes progress and warnings to stderr
$out = & $keytool -genkeypair -v -keystore $jks -alias $alias -keyalg RSA -keysize 4096 -validity 10000 `
    -storetype PKCS12 -storepass $password -keypass $password -dname 'CN=Nagare' 2>&1 | Out-String
$gen = $LASTEXITCODE
& $keytool -list -keystore $jks -storepass $password -alias $alias *> $null
$chk = $LASTEXITCODE
$ErrorActionPreference = 'Stop'
if ($gen -ne 0 -or -not (Test-Path $jks)) { Write-Host $out; Die 'keytool could not create the key.' }
if ($chk -ne 0) { Die "The new key doesn't open with its own password; something is wrong with keytool. Delete $jks and try again." }

Set-Content -Path $PasswordFile -Value $password -NoNewline
$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($jks))
Set-Content -Path $b64File -Value $b64 -NoNewline
try { Set-Clipboard -Value $b64 } catch { $b64 | clip.exe }

Write-Host "`nNew key created and checked: $jks" -ForegroundColor Green
Write-Host "Password saved for local builds: $PasswordFile"
Note 'BACK UP the .jks file now (cloud drive + USB).'
Write-Host "`nNow set these repository secrets on GitHub (the page opens next):"
Write-Host "  NAGARE_KEYSTORE_BASE64    = (on your clipboard now; also in $b64File)"
Write-Host "  NAGARE_KEYSTORE_PASSWORD  = $password"
Write-Host "  NAGARE_KEY_ALIAS          = $alias"
Write-Host "  NAGARE_KEY_PASSWORD       = $password"
Write-Host '  ANILIST_CLIENT_ID         = your AniList API client ID (optional)'
Write-Host "`nPaste NAGARE_KEYSTORE_BASE64 first, while it is on the clipboard. Then delete $b64File (the .jks stays as your backup source)."

$ErrorActionPreference = 'Continue'
$remote = "$(& git remote get-url origin 2>$null)".Trim()
$ErrorActionPreference = 'Stop'
if ($remote -match 'github\.com[:/]([^/]+)/([^/]+?)(\.git)?$') {
    Start-Process "https://github.com/$($Matches[1])/$($Matches[2])/settings/secrets/actions"
}
