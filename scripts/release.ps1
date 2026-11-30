# Publishes a release: bumps the version, rolls changelog fragments into CHANGELOG.md, commits, tags vX.Y.Z and
# pushes. The tag triggers .github\workflows\release.yml, which builds signed APKs and creates the GitHub Release.
# Double-click "Publish release.cmd" (it asks for the version), or pass it: scripts\release.ps1 0.2.0
# With -Local (or --local; "Publish release (build here).cmd"), this PC builds the signed APKs with your release key
# and publishes the GitHub Release itself through the GitHub CLI (gh); the tag is marked [local-build], so the
# release workflow skips it. Needs gh, logged in (gh auth login).
param([string]$Version, [switch]$Local)
. "$PSScriptRoot\lib.ps1"
# Also accept --local, release.sh's spelling, before or after the version.
$words = @(@($Version) + $args | Where-Object { $_ })
$Version = ''
foreach ($w in $words) { if ("$w" -in '--local', '-local') { $Local = $true } elseif (-not $Version) { $Version = "$w" } }
if (-not $Version) { $Version = Read-Host "Version to publish (now $(Get-Version), e.g. 0.2.0)" }
if ($Version -notmatch '^\d+\.\d+\.\d+$') { Die "Not a version number like 0.2.0: $Version" }
if (-not (Get-Command git -ErrorAction SilentlyContinue)) { Die 'git is required' }
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Die 'node is required (for scripts/changelog.js)' }
if (Invoke-Native git status --porcelain) { Die 'Working tree not clean' }
$branch = Invoke-Native git rev-parse --abbrev-ref HEAD
if ($branch -ne 'main') { Die "Release from main (currently on $branch)" }
if (Test-Native git rev-parse -q --verify "refs/tags/v$Version") { Die "Tag v$Version already exists" }
$tag = "v$Version"

if ($Local) {
    Step 'Checking the GitHub CLI'
    if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
        Die "The GitHub CLI (gh) is needed to publish from this PC. Install it with 'winget install GitHub.cli', open a new window, run 'gh auth login', then run this again."
    }
    if (-not (Test-Native gh auth status)) { Die "The GitHub CLI isn't logged in. Run 'gh auth login', then run this again." }
    Step 'Checking that main is up to date'
    Invoke-Native git fetch -q origin main
    if ("$(Invoke-Native git rev-parse HEAD)" -ne "$(Invoke-Native git rev-parse origin/main)") {
        Die "Your main differs from GitHub's main. Get it up to date first (git pull --ff-only), then run this again."
    }
    Step 'Checking Java'; Require-Java
    Step 'Checking the Android SDK'; Require-Sdk
    Step 'Checking the release key'; Resolve-ReleaseSigning
    # The same AniList client ID check as app/build.gradle.kts: the ANILIST_CLIENT_ID variable, else the Gradle
    # property nagare.anilistClientId. CI releases have one built in, so a local release must too.
    $gradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path ([Environment]::GetFolderPath('UserProfile')) '.gradle' }
    $clientId = @($env:ANILIST_CLIENT_ID, ${env:ORG_GRADLE_PROJECT_nagare.anilistClientId},
        (Get-Property (Join-Path $gradleHome 'gradle.properties') 'nagare.anilistClientId'),
        (Get-Property gradle.properties 'nagare.anilistClientId')) | Where-Object { "$_".Trim() } | Select-Object -First 1
    if (-not $clientId) {
        Die "No AniList client ID would be built in (CI releases have one). Set it once with 'setx ANILIST_CLIENT_ID <id>' and open a new window, or add the line nagare.anilistClientId=<id> to $(Join-Path $gradleHome 'gradle.properties'). Then run this again."
    }
}

$code = [int](Get-Property gradle.properties 'nagare.versionCode')
$props = (Get-Content gradle.properties) -replace '^nagare.versionName=.*', "nagare.versionName=$Version" -replace '^nagare.versionCode=.*', "nagare.versionCode=$($code + 1)"
Write-LfFile gradle.properties $props
Invoke-Native node scripts/changelog.js release $Version
Invoke-Native git add gradle.properties CHANGELOG.md changelog.d
Invoke-Native git commit -m "Release $Version"
if (-not $Local) {
    Invoke-Native git tag -a $tag -m "Nagare $Version"
    Invoke-Native git push origin main $tag
    Write-Host "Tagged $tag; the release workflow builds and publishes the APKs."
    exit 0
}

# The marker line tells .github\workflows\release.yml not to build or publish this tag.
Invoke-Native git tag -a $tag -m "Nagare $Version" -m '[local-build]'

# Runs a script in a separate PowerShell, so a failure comes back here to be undone; its exit code goes to
# $ChildExit. Called as a statement, not captured, so its output and prompts reach the console. The child inherits
# the Java, SDK and release-key settings checked above.
function Invoke-Child([string]$file, [string[]]$fileArgs = @()) {
    $env:NAGARE_PULLED = '1'
    $ErrorActionPreference = 'Continue'
    & (Get-Process -Id $PID).Path -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot $file) @fileArgs
    $script:ChildExit = $LASTEXITCODE
    Remove-Item Env:NAGARE_PULLED -ErrorAction SilentlyContinue
}
function Undo-Release([string]$what) {
    Invoke-Native git tag -d $tag | Out-Null
    Invoke-Native git reset -q --keep HEAD~1
    Die "$what, so the release commit and tag $tag were undone. Nothing was pushed."
}

# The unit tests first, as the release workflow runs them.
Step 'Running the tests'
Invoke-Child 'test.ps1'
if ($ChildExit -ne 0) { Undo-Release 'The tests failed' }
Step 'Building signed release APKs on this PC'
Remove-Item "dist\nagare-$Version-*-release.apk" -Force -ErrorAction SilentlyContinue
Invoke-Child 'build-release.ps1' @('-NoInstall')
$apks = @(Get-ChildItem "dist\nagare-$Version-*-release.apk" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
if ($ChildExit -ne 0 -or -not ($apks -match '-universal-release\.apk$')) { Undo-Release 'The build failed (or made no universal APK)' }

Step 'Pushing main and the tag'
$ErrorActionPreference = 'Continue'
& git push --atomic origin main $tag
$pushExit = $LASTEXITCODE
$ErrorActionPreference = 'Stop'
$files = ($apks | ForEach-Object { "`"$_`"" }) -join ' '
if ($pushExit -ne 0) {
    Die "Pushing failed. The release commit and tag are still here; to finish, run: git push --atomic origin main $tag  then: gh release create $tag $files --verify-tag --title `"Nagare $tag`" --notes `"Nagare $Version`""
}

# Release notes: this version's CHANGELOG.md section, as the release workflow extracts it.
$section = $false
$body = @(foreach ($line in Get-Content CHANGELOG.md -Encoding UTF8) {
    if ($section) { if ($line -match '^## ') { break }; $line }
    elseif ($line -match "^## $([regex]::Escape($Version)) ") { $section = $true }
})
if (-not ($body -join '').Trim()) { $body = @("Nagare $Version") }
$notes = Join-Path ([IO.Path]::GetTempPath()) "nagare-$Version-notes.md"
[IO.File]::WriteAllText($notes, (($body -join "`n") + "`n"), (New-Object Text.UTF8Encoding $false))

Step "Publishing the GitHub Release $tag"
$ErrorActionPreference = 'Continue'
& gh release create $tag @apks --verify-tag --title "Nagare $tag" --notes-file $notes
$ghExit = $LASTEXITCODE
$ErrorActionPreference = 'Stop'
if ($ghExit -ne 0) {
    Die "The tag is pushed, but creating the GitHub Release failed. Retry with: gh release create $tag $files --verify-tag --title `"Nagare $tag`" --notes-file `"$notes`""
}
Remove-Item $notes -Force -ErrorAction SilentlyContinue
Write-Host "Published $tag with the APKs built on this PC."
