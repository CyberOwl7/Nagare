#!/usr/bin/env bash
# Builds signed, minified release APKs into dist/.
# Needs: NAGARE_KEYSTORE (path), NAGARE_KEYSTORE_PASSWORD, NAGARE_KEY_ALIAS, NAGARE_KEY_PASSWORD
# (or the same as nagare.* Gradle properties). Optional: ANILIST_CLIENT_ID. Create a keystore with make-keystore.sh.
source "$(dirname "$0")/lib.sh"
pull_latest "$@"
require_java; require_sdk
for v in NAGARE_KEYSTORE NAGARE_KEYSTORE_PASSWORD NAGARE_KEY_ALIAS NAGARE_KEY_PASSWORD; do
  [ -n "${!v:-}" ] || die "$v is not set (see the header of this script)"
done
[ -f "$NAGARE_KEYSTORE" ] || die "Keystore not found: $NAGARE_KEYSTORE"
[ -n "${ANILIST_CLIENT_ID:-}" ] || echo "note: ANILIST_CLIENT_ID not set; users must enter their own AniList client ID in Settings."
gradle assembleRelease
copy_to_dist release
