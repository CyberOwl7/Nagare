# Publishes a release. Double-click "Publish release.cmd", which runs this with -Local: this PC builds the signed
# APKs and publishes the GitHub Release itself through the GitHub CLI (gh).
#  1. Checks before changing anything: gh is installed and logged in (offers 'winget install GitHub.cli' and
#     'gh auth login'), main is checked out, clean and up to date with GitHub (pulls if it is only behind), Java, the
#     Android SDK, the release key (offers to create one if there is none) and the AniList client ID.
#  2. Suggests the next version: a patch bump of the higher of gradle.properties' version and the newest v* tag here
#     or on GitHub (Enter takes it). An existing tag is refused, with the next free version suggested.
#  3. Shows what it will do and asks to go ahead.
#  4. Bumps the version, rolls changelog fragments into CHANGELOG.md, commits and tags vX.Y.Z on this PC (the tag is
#     marked [local-build], so .github\workflows\release.yml doesn't build it again), runs the tests and builds the
#     signed APKs, so their build ID is the release commit. If the tests or the build fail, the commit and tag are
#     undone and nothing was pushed.
#  5. Pushes main and the tag, then creates the GitHub Release with the APKs and this version's CHANGELOG.md section.
# If the push or the upload fails, run it again: it finds the unfinished release (its [local-build] tag at HEAD, not
# pushed, or pushed without a complete GitHub Release) and finishes that one (gh release upload --clobber into an
# existing release) instead of making a new tag.
# Without -Local (scripts\release.ps1 0.2.0, as CLAUDE.md says): bumps, commits, tags and pushes; GitHub Actions then
# builds and publishes the APKs. --local, release.sh's spelling, works too.
param([string]$Version, [switch]$Local)
. "$PSScriptRoot\lib.ps1"
$words = @(@($Version) + $args | Where-Object { $_ })
$Version = ''
foreach ($w in $words) { if ("$w" -in '--local', '-local') { $Local = $true } elseif (-not $Version) { $Version = "$w" } }
$fromArgument = [bool]$Version
if (-not (Get-Command git -ErrorAction SilentlyContinue)) { Die 'git is required (install Git for Windows from git-scm.com).' }
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Die 'Node.js is required (for scripts/changelog.js): install Node LTS from nodejs.org.' }
if ($Local) { Step 'Checking the GitHub CLI'; Require-Gh }
$branch = "$(Invoke-Native git rev-parse --abbrev-ref HEAD)".Trim()
if ($branch -ne 'main') { Die "Releases are made from main (this is $branch). Switch with 'git checkout main', then run this again." }
if (Invoke-Native git status --porcelain) { Die 'There are uncommitted changes. Commit or stash them first, then run this again.' }
if ($Local) {
    Update-FromGitHub $PSCommandPath (@(if ($fromArgument) { $Version }) + @('-Local'))
    Invoke-Native git fetch -q origin main
}
$remoteTags = @(Invoke-Native git ls-remote --tags --refs origin | ForEach-Object { "$_" -replace '^.*refs/tags/', '' })
$taken = @(@(Invoke-Native git tag -l 'v*') + $remoteTags | Where-Object { $_ } | ForEach-Object { "$_".Trim() })
$current = Get-Version
$head = "$(Invoke-Native git rev-parse HEAD)".Trim()

function Get-ReleaseApks([string]$ver) {
    return @(Get-ChildItem "dist\nagare-$ver-*-release.apk" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
}

# Whether the GitHub Release of $tag exists and has the arm64-v8a APK.
function Test-ReleaseComplete([string]$tag) {
    $ErrorActionPreference = 'Continue'
    $names = @(& gh release view $tag --json assets --jq '.assets[].name' 2>$null)
    return ($LASTEXITCODE -eq 0 -and ($names -match '-arm64-v8a-release\.apk$'))
}

# What a build here needs, checked before anything changes. Child scripts inherit the settings.
function Test-LocalBuild {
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

function Push-Release([string]$tag) {
    Step "Pushing main and the tag $tag"
    $ErrorActionPreference = 'Continue'
    & git push --atomic origin main $tag
    $code = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($code -ne 0) {
        Die "Pushing failed (see above). The release commit and tag $tag are only on this PC. Run 'Publish release.cmd' again to push and publish them, or drop them with: git tag -d $tag  then: git reset --keep HEAD~1"
    }
}

# Creates the GitHub Release of $tag with the APKs, or uploads them into it if it exists (replacing partial uploads).
function Publish-GitHubRelease([string]$tag, [string]$ver, [string[]]$apks) {
    # Release notes: this version's CHANGELOG.md section, as the release workflow extracts it.
    $section = $false
    $body = @(foreach ($line in Get-Content CHANGELOG.md -Encoding UTF8) {
        if ($section) { if ($line -match '^## ') { break }; $line }
        elseif ($line -match "^## $([regex]::Escape($ver)) ") { $section = $true }
    })
    if (-not ($body -join '').Trim()) { $body = @("Nagare $ver") }
    $notes = Join-Path ([IO.Path]::GetTempPath()) "nagare-$ver-notes.md"
    [IO.File]::WriteAllText($notes, (($body -join "`n") + "`n"), (New-Object Text.UTF8Encoding $false))
    $ErrorActionPreference = 'Continue'
    if (Test-Native gh release view $tag) {
        Step "Uploading the APKs to the existing GitHub Release $tag"
        & gh release upload $tag @apks --clobber
    } else {
        Step "Publishing the GitHub Release $tag"
        & gh release create $tag @apks --verify-tag --title "Nagare $tag" --notes-file $notes
    }
    $code = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    Remove-Item $notes -Force -ErrorAction SilentlyContinue
    if ($code -ne 0) {
        $files = ($apks | ForEach-Object { "`"$_`"" }) -join ' '
        Die "$tag is pushed, but uploading to its GitHub Release failed (see above). Run 'Publish release.cmd' again: it finishes $tag without making a new tag. By hand: gh release upload $tag $files --clobber  (if the release doesn't exist yet: gh release create $tag $files --verify-tag --title `"Nagare $tag`")"
    }
    Write-Host "`nPublished $tag with:" -ForegroundColor Green
    $apks | ForEach-Object { Write-Host "  $_" }
}

# An unfinished release from an earlier run: its [local-build] tag is at HEAD, and either not pushed (HEAD is one
# commit ahead of GitHub's main) or pushed without a complete GitHub Release.
if ($Local) {
    $tag = "v$current"
    $originMain = "$(Invoke-Native git rev-parse origin/main)".Trim()
    $resume = ''
    $tagMessage = @(Invoke-Native git tag -l '--format=%(contents)' $tag) -join ' '
    $marked = $tagMessage -match '\[local-build\]'
    if ($marked -and (@(Invoke-Native git tag --points-at HEAD) -contains $tag)) {
        if ($remoteTags -notcontains $tag -and "$(Invoke-Native git rev-parse HEAD~1)".Trim() -eq $originMain) {
            $resume = 'push'; Note "$tag was made on this PC but isn't on GitHub yet (an earlier run stopped before pushing)."
        } elseif ($remoteTags -contains $tag -and $head -eq $originMain -and -not (Test-ReleaseComplete $tag)) {
            $resume = 'upload'; Note "$tag is on GitHub, but its GitHub Release is missing or has no APK (an earlier upload failed)."
        }
    }
    if ($resume) {
        $answer = if (Test-Interactive) { Read-Host "Finish publishing $tag now? (Y/n)" } else { 'y' }
        if ($answer -match '^[nN]') {
            if ($resume -eq 'push') { Die "Stopped. To drop the unpushed release instead: git tag -d $tag  then: git reset --keep HEAD~1" }
            $resume = ''
        }
    }
    if ($resume) {
        Test-LocalBuild
        $apks = Get-ReleaseApks $current
        if ($apks -match '-arm64-v8a-release\.apk$') {
            Write-Host "Using the APKs built earlier: $($apks -join ', ')"
        } else {
            Step "Building the signed release APKs of $tag on this PC"
            Invoke-Child 'build.ps1' @('release', '-NoInstall')
            $apks = Get-ReleaseApks $current
            if ($ChildExit -ne 0 -or -not ($apks -match '-arm64-v8a-release\.apk$')) { Die 'The build failed (see above). Nothing was pushed or uploaded; run this again to retry.' }
        }
        if ($resume -eq 'push') { Push-Release $tag }
        Publish-GitHubRelease $tag $current $apks
        exit 0
    }
    if ($head -ne $originMain) {
        Die "main here differs from GitHub's main (commits that aren't on GitHub, or it couldn't be updated; see above). Push your commits or run 'git pull --ff-only', then run this again."
    }
}

# The version: a patch bump of the newest known one, or what was typed or passed. Existing tags are refused.
function Get-NextFree([string]$ver) {
    while ($taken -contains "v$ver") { $p = [version]$ver; $ver = '{0}.{1}.{2}' -f $p.Major, $p.Minor, ($p.Build + 1) }
    return $ver
}
$newest = @(@($current) + @($taken | ForEach-Object { $_ -replace '^v', '' }) | Where-Object { $_ -match '^\d+\.\d+\.\d+$' } |
    ForEach-Object { [version]$_ } | Sort-Object) | Select-Object -Last 1
$suggest = Get-NextFree ('{0}.{1}.{2}' -f $newest.Major, $newest.Minor, ($newest.Build + 1))
while ($true) {
    if (-not $Version) {
        if (-not (Test-Interactive)) { Die "Pass the version, e.g. scripts\release.ps1 $suggest" }
        $answer = Read-Host "Version to publish (now $current) [Enter = $suggest]"
        $Version = "$answer".Trim()
        if (-not $Version) { $Version = $suggest }
    }
    $problem = ''
    if ($Version -notmatch '^\d+\.\d+\.\d+$') { $problem = "Not a version number like 1.2.3: $Version" }
    elseif ($taken -contains "v$Version") { $suggest = Get-NextFree $Version; $problem = "Tag v$Version already exists; the next free version is $suggest." }
    if (-not $problem) { break }
    if ($fromArgument -or -not (Test-Interactive)) { Die $problem }
    Note $problem
    $Version = ''
}
$tag = "v$Version"
$code = [int](Get-Property gradle.properties 'nagare.versionCode')

if ($Local) {
    Test-LocalBuild
    if (Test-Interactive) {
        $fragments = @(Get-ChildItem changelog.d -Filter *.md -ErrorAction SilentlyContinue | Where-Object { $_.Name -ne 'README.md' }).Count
        Write-Host "`nReady to publish Nagare ${Version}:" -ForegroundColor Cyan
        Write-Host "  version  $current -> $Version (versionCode $code -> $($code + 1)); CHANGELOG.md gets $fragments changelog fragment(s)"
        Write-Host "  tag      $tag, marked [local-build] so GitHub Actions doesn't build it again"
        Write-Host "  build    the tests, then the signed release APK on this PC with $env:NAGARE_KEYSTORE"
        Write-Host "  upload   $Root\dist\nagare-$Version-arm64-v8a-release.apk to a new GitHub Release $tag (notes from CHANGELOG.md)"
        Write-Host '  Nothing is pushed unless the tests and the build pass.'
        $answer = Read-Host 'Go ahead? (Y/n)'
        if ($answer -match '^[nN]') { Write-Host 'Nothing changed.'; exit 0 }
    }
}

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
Invoke-Child 'build.ps1' @('release', '-NoInstall')
$apks = Get-ReleaseApks $Version
if ($ChildExit -ne 0 -or -not ($apks -match '-arm64-v8a-release\.apk$')) { Undo-Release 'The build failed (or made no arm64-v8a APK)' }
Push-Release $tag
Publish-GitHubRelease $tag $Version $apks
