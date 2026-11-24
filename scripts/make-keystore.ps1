# One-time: creates a release signing keystore and prints what to store as GitHub Actions secrets.
param([string]$Out = 'nagare-release.jks')
. "$PSScriptRoot\lib.ps1"
if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) { Die 'keytool (part of the JDK) is required' }
if (Test-Path $Out) { Die "$Out already exists; refusing to overwrite it" }
$secure = Read-Host 'Keystore password (min 6 chars)' -AsSecureString
$pw = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
if ($pw.Length -lt 6) { Die 'Password too short' }
& keytool -genkeypair -v -keystore $Out -alias nagare -keyalg RSA -keysize 4096 -validity 10000 -storepass $pw -keypass $pw -dname 'CN=Nagare'
Write-Host "Created $Out (alias: nagare)."
Write-Host 'For GitHub releases, add repository secrets: NAGARE_KEYSTORE_BASE64 ([Convert]::ToBase64String([IO.File]::ReadAllBytes("' + $Out + '"))),'
Write-Host '  NAGARE_KEYSTORE_PASSWORD, NAGARE_KEY_PASSWORD, NAGARE_KEY_ALIAS = nagare, and optionally ANILIST_CLIENT_ID.'
