# Builds Nagare's arm64-v8a APK into dist\. Asks "Release or Debug? [R/d]" (Enter = Release); the argument release
# or debug skips the question. Then installs the app on a phone connected over USB and opens it, or offers to send it
# over Wi-Fi, and ends with the APK's path. Sets up the JDK and Android SDK first if they're missing.
# - Release: signed and minified with your release key (see Resolve-ReleaseSigning in lib.ps1), the same key as the
#   GitHub releases, so it updates them in place. Without a key it offers to create one. Optional: ANILIST_CLIENT_ID.
# - Debug: installs as a second Nagare app (.debug) next to the release one.
# Double-click "Build Nagare.cmd". -NoInstall only builds (release.ps1 and send-apk.ps1 use it).
param([string]$Variant, [switch]$NoInstall)
. "$PSScriptRoot\lib.ps1"
$Variant = "$Variant".Trim().ToLower()
if (-not $Variant) {
    $Variant = 'release'
    while (Test-Interactive) {
        $answer = "$(Read-Host 'Release or Debug? [R/d]')".Trim()
        if (-not $answer -or $answer -match '^[rR]') { break }
        if ($answer -match '^[dD]') { $Variant = 'debug'; break }
        Note 'Type R (or just press Enter) for release, D for debug.'
    }
}
if ($Variant -notin 'release', 'debug') { Die "Unknown build type '$Variant': use release or debug." }
Update-FromGitHub $PSCommandPath (@($Variant) + @(if ($NoInstall) { '-NoInstall' }))
Step 'Checking Java'; Require-Java
Step 'Checking the Android SDK'; Require-Sdk
if ($Variant -eq 'release') {
    Step 'Checking the release key'; Resolve-ReleaseSigning
    if (-not $env:ANILIST_CLIENT_ID) { Note 'ANILIST_CLIENT_ID is not set, so users must enter their own AniList client ID in Settings.' }
    Step 'Building signed release APKs'; Invoke-Gradle assembleRelease
} else {
    Step 'Building debug APKs'; Invoke-Gradle assembleDebug
}
Copy-ToDist $Variant
if (-not $NoInstall -and (Test-Interactive)) {
    Install-OrSend $Variant
    Write-Host "`nBuilt: $((Find-Apk $Variant).FullName)" -ForegroundColor Green
}
