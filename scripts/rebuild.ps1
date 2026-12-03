# Full rebuild from scratch, in case of build trouble: stops Gradle's and Kotlin's background processes, deletes every
# build output and project cache (dist\, all build\ folders, .gradle\, .kotlin\, .cxx\), then builds the debug APKs
# and, when the release key exists, the signed release APKs into dist\, without Gradle's build cache and re-checking
# every dependency download. Installs nothing. Never touches the release key, local.properties or your changes.
# Without the release key (Build Nagare.cmd creates one when you build Release) the release build is skipped with a
# message and the script exits with 2 after the debug build.
# Double-click "Rebuild Nagare (all).cmd".
. "$PSScriptRoot\lib.ps1"
Update-FromGitHub $PSCommandPath $args
Step 'Checking Java'; Require-Java
Step 'Checking the Android SDK'; Require-Sdk

Step 'Deleting build outputs and caches'
$ErrorActionPreference = 'Continue'; & (Join-Path $Root 'gradlew.bat') --stop *> $null; $ErrorActionPreference = 'Stop'
# The Kotlin compile daemon is a separate java process that can keep files in build\ locked; it restarts when needed.
Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" -ErrorAction SilentlyContinue |
    Where-Object { $_.CommandLine -match 'KotlinCompileDaemon' } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
$names = 'build', '.gradle', '.kotlin', '.cxx', '.externalNativeBuild'
$dirs = @(Get-ChildItem -Path $Root -Directory -Force -Recurse -ErrorAction SilentlyContinue |
    Where-Object { $names -contains $_.Name -and $_.FullName -notmatch '\\\.git(\\|$)' } |
    Sort-Object { $_.FullName.Length })
$deleted = @()
foreach ($d in $dirs) {
    if ($deleted | Where-Object { $d.FullName.StartsWith("$_\") }) { continue }
    Write-Host "  $($d.FullName.Substring($Root.Length + 1))"
    try { Remove-Item -Recurse -Force $d.FullName }
    catch { Die "Couldn't delete $($d.FullName): a program has a file in it open. Close Android Studio and any Explorer window or app using it, then run this again (it picks up where it stopped). $($_.Exception.Message)" }
    $deleted += $d.FullName
}
if (Test-Path dist) {
    try { Remove-Item -Recurse -Force dist }
    catch { Die "Couldn't delete $Root\dist: a program has a file in it open. Close it, then run this again. $($_.Exception.Message)" }
}

$tasks = @('assembleDebug'); $skipped = $null
$jks = if ($env:NAGARE_KEYSTORE) { $env:NAGARE_KEYSTORE } else { $DefaultKeystore }
if (Test-Path $jks) {
    Step 'Checking the release key'; Resolve-ReleaseSigning
    $tasks += 'assembleRelease'
} else {
    $skipped = "release key not found at $jks (Build Nagare.cmd creates one when you build Release)"
}
if (-not $env:ANILIST_CLIENT_ID -and -not $skipped) { Note 'ANILIST_CLIENT_ID is not set, so users must enter their own AniList client ID in Settings.' }

Step "Building $($tasks -join ', ')"; Invoke-Gradle --no-build-cache --refresh-dependencies @tasks
Copy-ToDist debug
if ($skipped) { Note "`nRelease build SKIPPED: $skipped"; exit 2 }
Copy-ToDist release
