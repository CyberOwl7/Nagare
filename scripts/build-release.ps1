# Builds signed, minified release APKs into dist\, then installs the app on a phone connected over USB, or offers to
# send it over Wi-Fi. Signed with your release key (see Resolve-ReleaseSigning in lib.ps1), the same key as the
# GitHub releases, so it updates them in place. Optional: ANILIST_CLIENT_ID.
# Double-click "Build Nagare (release).cmd". -NoInstall only builds (release.ps1 -Local uses it).
param([switch]$NoInstall)
. "$PSScriptRoot\lib.ps1"
Update-FromGitHub $PSCommandPath (@($args) + @(if ($NoInstall) { '-NoInstall' }))
Step 'Checking Java'; Require-Java
Step 'Checking the Android SDK'; Require-Sdk
Step 'Checking the release key'; Resolve-ReleaseSigning
if (-not $env:ANILIST_CLIENT_ID) { Note 'ANILIST_CLIENT_ID is not set, so users must enter their own AniList client ID in Settings.' }
Step 'Building signed release APKs'; Invoke-Gradle assembleRelease
Copy-ToDist release
if (-not $NoInstall) { Install-OrSend release }
