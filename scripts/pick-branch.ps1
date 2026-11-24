# Shows every branch on GitHub, newest first, switches to the one you pick, then offers to build it.
# Double-click "Pick branch and build.cmd".
. "$PSScriptRoot\lib.ps1"
if (-not (Get-Command git -ErrorAction SilentlyContinue)) { Die 'git is required (install Git for Windows from git-scm.com).' }

Step 'Fetching branches from GitHub'
Invoke-Native git fetch --prune origin

$current = "$(Invoke-Native git rev-parse --abbrev-ref HEAD)".Trim()
$rows = @(Invoke-Native git for-each-ref --sort=-committerdate '--format=%(refname:short)|%(committerdate:format:%Y-%m-%d %H:%M)|%(subject)' refs/remotes/origin |
    Where-Object { $_ -and $_ -notmatch '^origin(/HEAD)?\|' } |
    ForEach-Object {
        $p = $_ -split '\|', 3
        [pscustomobject]@{ Branch = $p[0] -replace '^origin/', ''; Date = $p[1]; Subject = $p[2] }
    })
if ($rows.Count -eq 0) { Die 'No branches found on origin.' }

Write-Host ''
for ($i = 0; $i -lt $rows.Count; $i++) {
    $r = $rows[$i]
    $tag = ''
    if ($i -eq 0) { $tag = '  <-- NEWEST' }
    if ($r.Branch -eq $current) { $tag += '  (checked out now)' }
    $color = if ($i -eq 0) { 'Green' } else { 'Gray' }
    Write-Host ('[{0}] {1}' -f ($i + 1), $r.Branch) -ForegroundColor $color -NoNewline
    Write-Host $tag -ForegroundColor Yellow
    Write-Host ('     {0}  {1}' -f $r.Date, $r.Subject) -ForegroundColor DarkGray
}

Write-Host ''
$answer = Read-Host 'Number to build [Enter = 1, the newest]'
if (-not $answer) { $answer = '1' }
if ($answer -notmatch '^\d+$' -or [int]$answer -lt 1 -or [int]$answer -gt $rows.Count) { Die "Not a valid number: $answer" }
$branch = $rows[[int]$answer - 1].Branch

if (Invoke-Native git status --porcelain --untracked-files=no) { Die 'You have uncommitted changes. Commit or stash them first, then run this again.' }
if ($branch -ne $current) { Invoke-Native git checkout $branch }
Invoke-Native git pull --ff-only origin $branch
Write-Host "`nNow on: $branch" -ForegroundColor Green

$mode = Read-Host 'Build now?  [D]ebug (quick)  /  [R]elease (signed)  /  [N]o  (Enter = debug)'
if ($mode -match '^[nN]') { return }
if ($mode -match '^[rR]') { & "$PSScriptRoot\build-release.ps1" } else { & "$PSScriptRoot\build-debug.ps1" }
