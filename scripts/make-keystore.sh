#!/usr/bin/env bash
# One-time: creates a release signing keystore and prints what to store as GitHub Actions secrets.
# Keep the keystore and passwords safe: updates must be signed with the same key.
source "$(dirname "$0")/lib.sh"
command -v keytool >/dev/null || die "keytool (part of the JDK) is required"
out=${1:-nagare-release.jks}
[ ! -e "$out" ] || die "$out already exists; refusing to overwrite it"
read -rsp "Keystore password (min 6 chars): " pw; echo
[ ${#pw} -ge 6 ] || die "Password too short"
keytool -genkeypair -v -keystore "$out" -alias nagare -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$pw" -keypass "$pw" -dname "CN=Nagare"
echo
echo "Created $out (alias: nagare). For local builds:"
echo "  export NAGARE_KEYSTORE=$PWD/$out NAGARE_KEY_ALIAS=nagare NAGARE_KEYSTORE_PASSWORD=... NAGARE_KEY_PASSWORD=..."
echo "For GitHub releases, add repository secrets:"
echo "  NAGARE_KEYSTORE_BASE64 = output of: base64 -w0 $out   (macOS: base64 -i $out)"
echo "  NAGARE_KEYSTORE_PASSWORD, NAGARE_KEY_PASSWORD = your password; NAGARE_KEY_ALIAS = nagare"
echo "  ANILIST_CLIENT_ID = your AniList API client id (optional)"
