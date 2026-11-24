# Publishes a release: bumps the version, rolls changelog fragments into CHANGELOG.md, commits, tags vX.Y.Z and
# pushes. The tag triggers the release workflow. Usage: scripts\release.ps1 0.2.0
param([Parameter(Mandatory = $true)][string]$Version)
. "$PSScriptRoot\lib.ps1"
if ($Version -notmatch '^\d+\.\d+\.\d+$') { Die 'Usage: scripts\release.ps1 X.Y.Z' }
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Die 'node is required (for scripts/changelog.js)' }
if (git status --porcelain) { Die 'Working tree not clean' }
if ((git rev-parse --abbrev-ref HEAD) -ne 'main') { Die 'Release from main' }
git rev-parse "v$Version" 2>$null; if ($LASTEXITCODE -eq 0) { Die "Tag v$Version already exists" }
$props = Get-Content gradle.properties
$code = [int](($props | Select-String '^nagare.versionCode=(\d+)').Matches[0].Groups[1].Value)
$props = $props -replace '^nagare.versionName=.*', "nagare.versionName=$Version" -replace '^nagare.versionCode=.*', "nagare.versionCode=$($code + 1)"
Set-Content gradle.properties $props
node scripts/changelog.js release $Version
git add gradle.properties CHANGELOG.md changelog.d
git commit -m "Release $Version"
git tag -a "v$Version" -m "Nagare $Version"
git push origin main "v$Version"
Write-Host "Tagged v$Version; the release workflow builds and publishes the APKs."
