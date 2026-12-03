#!/usr/bin/env bash
# What CI runs: unit tests, Android lint and a debug build.
# Runs scripts/run.ps1 test (see README, Scripts); needs PowerShell 7 (pwsh).
command -v pwsh >/dev/null 2>&1 || { echo "error: PowerShell 7 (pwsh) is required: https://aka.ms/powershell" >&2; exit 1; }
exec pwsh -NoProfile -File "$(dirname "$0")/run.ps1" test "$@"
