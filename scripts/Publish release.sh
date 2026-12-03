#!/usr/bin/env bash
# Publishes a release: bumps, tags, tests, builds the signed APK here and uploads it with gh (-Ci: CI builds).
# Runs scripts/run.ps1 publish (see README, Scripts); needs PowerShell 7 (pwsh).
command -v pwsh >/dev/null 2>&1 || { echo "error: PowerShell 7 (pwsh) is required: https://aka.ms/powershell" >&2; exit 1; }
exec pwsh -NoProfile -File "$(dirname "$0")/run.ps1" publish "$@"
