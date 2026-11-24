# Publishes a release: bumps the version, rolls changelog fragments into CHANGELOG.md, commits, tags vX.Y.Z and
# pushes. The tag triggers .github\workflows\release.yml, which builds signed APKs and creates the GitHub Release.
# Double-click "Publish release.cmd" (it asks for the version), or pass it: scripts\release.ps1 0.2.0
param([string]$Version)
. "$PSScriptRoot\lib.ps1"
if (-not $Version) { $Version = Read-Host "Version to publish (now $(Get-Version), e.g. 0.2.0)" }
if ($Version -notmatch '^\d+\.\d+\.\d+$') { Die "Not a version number like 0.2.0: $Version" }
if (-not (Get-Command git -ErrorAction SilentlyContinue)) { Die 'git is required' }
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Die 'node is required (for scripts/changelog.js)' }
if (Invoke-Native git status --porcelain) { Die 'Working tree not clean' }
$branch = Invoke-Native git rev-parse --abbrev-ref HEAD
if ($branch -ne 'main') { Die "Release from main (currently on $branch)" }
if (Test-Native git rev-parse -q --verify "refs/tags/v$Version") { Die "Tag v$Version already exists" }

$code = [int](Get-Property gradle.properties 'nagare.versionCode')
$props = (Get-Content gradle.properties) -replace '^nagare.versionName=.*', "nagare.versionName=$Version" -replace '^nagare.versionCode=.*', "nagare.versionCode=$($code + 1)"
Write-LfFile gradle.properties $props
Invoke-Native node scripts/changelog.js release $Version
Invoke-Native git add gradle.properties CHANGELOG.md changelog.d
Invoke-Native git commit -m "Release $Version"
Invoke-Native git tag -a "v$Version" -m "Nagare $Version"
Invoke-Native git push origin main "v$Version"
Write-Host "Tagged v$Version; the release workflow builds and publishes the APKs."
