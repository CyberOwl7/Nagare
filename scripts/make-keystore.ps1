# One-time: creates a release signing keystore and prints what to store as GitHub Actions secrets.
# Keep the keystore and passwords safe: updates must be signed with the same key.
# Usage: scripts\make-keystore.cmd [file]   (default: nagare-release.jks)
param([string]$Out = 'nagare-release.jks')
. "$PSScriptRoot\lib.ps1"
Require-Java
$keytool = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\keytool.exe")) { "$env:JAVA_HOME\bin\keytool.exe" } else { (Get-Command keytool -ErrorAction SilentlyContinue).Source }
if (-not $keytool) { Die 'keytool (part of the JDK) is required' }
if (Test-Path $Out) { Die "$Out already exists; refusing to overwrite it" }
$secure = Read-Host 'Keystore password (min 6 chars)' -AsSecureString
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try { $pw = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
if ($pw.Length -lt 6) { Die 'Password too short' }
Invoke-Native $keytool -genkeypair -v -keystore $Out -alias nagare -keyalg RSA -keysize 4096 -validity 10000 -storepass $pw -keypass $pw -dname 'CN=Nagare'
$full = (Resolve-Path $Out).Path
Write-Host ''
Write-Host "Created $full (alias: nagare). For local builds (PowerShell):"
Write-Host "  `$env:NAGARE_KEYSTORE='$full'; `$env:NAGARE_KEY_ALIAS='nagare'; `$env:NAGARE_KEYSTORE_PASSWORD='...'; `$env:NAGARE_KEY_PASSWORD='...'"
Write-Host 'For GitHub releases, add repository secrets:'
Write-Host "  NAGARE_KEYSTORE_BASE64 = output of: [Convert]::ToBase64String([IO.File]::ReadAllBytes('$full'))"
Write-Host '  NAGARE_KEYSTORE_PASSWORD, NAGARE_KEY_PASSWORD = your password; NAGARE_KEY_ALIAS = nagare'
Write-Host '  ANILIST_CLIENT_ID = your AniList API client id (optional)'
