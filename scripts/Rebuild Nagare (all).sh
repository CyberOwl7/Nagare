#!/usr/bin/env bash
# Deletes all build outputs and caches, then tests and builds debug and (with the release key) release APKs.
# Runs scripts/run.ps1 rebuild (see README, Scripts); needs PowerShell 7 (pwsh).
command -v pwsh >/dev/null 2>&1 || { echo "error: PowerShell 7 (pwsh) is required: https://aka.ms/powershell" >&2; exit 1; }
exec pwsh -NoProfile -File "$(dirname "$0")/run.ps1" rebuild "$@"
