#!/usr/bin/env bash
# Builds the APK into dist/ (asks Release or Debug; pass release or debug to skip), then installs it or sends it.
# Runs scripts/run.ps1 build (see README, Scripts); needs PowerShell 7 (pwsh).
command -v pwsh >/dev/null 2>&1 || { echo "error: PowerShell 7 (pwsh) is required: https://aka.ms/powershell" >&2; exit 1; }
exec pwsh -NoProfile -File "$(dirname "$0")/run.ps1" build "$@"
