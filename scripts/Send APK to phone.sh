#!/usr/bin/env bash
# Serves the newest APK in dist/ (or the given one) over Wi-Fi; builds one first if missing or stale.
# Runs scripts/run.ps1 send-apk (see README, Scripts); needs PowerShell 7 (pwsh).
command -v pwsh >/dev/null 2>&1 || { echo "error: PowerShell 7 (pwsh) is required: https://aka.ms/powershell" >&2; exit 1; }
exec pwsh -NoProfile -File "$(dirname "$0")/run.ps1" send-apk "$@"
