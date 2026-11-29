# Full rebuild from scratch: deletes every build output and project cache (dist\, all build\ folders, .gradle\,
# .kotlin\, .cxx\), then builds the debug APKs and, when the release key exists, the signed release APKs into dist\,
# without Gradle's build cache. Installs nothing. Without the release key (see 'Make new release key.cmd') the
# release build is skipped with a message and the script exits with 2 after the debug build.
# Double-click "Rebuild Nagare (all).cmd".
. "$PSScriptRoot\lib.ps1"
Update-FromGitHub $PSCommandPath $args
Step 'Checking Java'; Require-Java
Step 'Checking the Android SDK'; Require-Sdk

Step 'Deleting build outputs and caches'
$ErrorActionPreference = 'Continue'; & (Join-Path $Root 'gradlew.bat') --stop *> $null; $ErrorActionPreference = 'Stop'
$names = 'build', '.gradle', '.kotlin', '.cxx', '.externalNativeBuild'
$dirs = @(Get-ChildItem -Path $Root -Directory -Force -Recurse -ErrorAction SilentlyContinue |
    Where-Object { $names -contains $_.Name -and $_.FullName -notmatch '\\\.git(\\|$)' } |
    Sort-Object { $_.FullName.Length })
$deleted = @()
foreach ($d in $dirs) {
    if ($deleted | Where-Object { $d.FullName.StartsWith("$_\") }) { continue }
    Write-Host "  $($d.FullName.Substring($Root.Length + 1))"
    Remove-Item -Recurse -Force $d.FullName
    $deleted += $d.FullName
}
if (Test-Path dist) { Remove-Item -Recurse -Force dist }

$tasks = @('assembleDebug'); $skipped = $null
$jks = if ($env:NAGARE_KEYSTORE) { $env:NAGARE_KEYSTORE } else { $DefaultKeystore }
if (Test-Path $jks) {
    Step 'Checking the release key'; Resolve-ReleaseSigning
    $tasks += 'assembleRelease'
} else {
    $skipped = "release key not found at $jks (double-click 'Make new release key.cmd' once to create it)"
}
if (-not $env:ANILIST_CLIENT_ID -and -not $skipped) { Note 'ANILIST_CLIENT_ID is not set, so users must enter their own AniList client ID in Settings.' }

Step "Building $($tasks -join ', ')"; Invoke-Gradle --no-build-cache @tasks
Copy-ToDist debug
if ($skipped) { Note "`nRelease build SKIPPED: $skipped"; exit 2 }
Copy-ToDist release
