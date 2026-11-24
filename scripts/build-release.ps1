# Builds signed, minified release APKs into dist\.
# Needs NAGARE_KEYSTORE, NAGARE_KEYSTORE_PASSWORD, NAGARE_KEY_ALIAS, NAGARE_KEY_PASSWORD; optional ANILIST_CLIENT_ID.
. "$PSScriptRoot\lib.ps1"
Require-Java; Require-Sdk
foreach ($v in 'NAGARE_KEYSTORE', 'NAGARE_KEYSTORE_PASSWORD', 'NAGARE_KEY_ALIAS', 'NAGARE_KEY_PASSWORD') {
    if (-not [Environment]::GetEnvironmentVariable($v)) { Die "$v is not set (see the header of this script)" }
}
if (-not (Test-Path $env:NAGARE_KEYSTORE)) { Die "Keystore not found: $env:NAGARE_KEYSTORE" }
if (-not $env:ANILIST_CLIENT_ID) { Write-Host 'note: ANILIST_CLIENT_ID not set; users must enter their own AniList client ID in Settings.' }
Invoke-Gradle assembleRelease
Copy-ToDist release
