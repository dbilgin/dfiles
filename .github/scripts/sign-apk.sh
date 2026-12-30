#!/usr/bin/env bash
set -euo pipefail

: "${KEYSTORE_BASE64:?Missing ANDROID_KEYSTORE_BASE64}"
: "${KEYSTORE_PASSWORD:?Missing ANDROID_KEYSTORE_PASSWORD}"
: "${KEY_ALIAS:?Missing ANDROID_KEY_ALIAS}"
: "${KEY_PASSWORD:?Missing ANDROID_KEY_PASSWORD}"

umask 077
keystore=$(mktemp "$RUNNER_TEMP/dfiles.XXXXXX")
trap 'rm -f "$keystore"' EXIT
printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$keystore"
unset KEYSTORE_BASE64

signer="$ANDROID_HOME/build-tools/36.0.0/apksigner"
"$signer" sign --ks "$keystore" --ks-key-alias "$KEY_ALIAS" \
  --ks-pass env:KEYSTORE_PASSWORD --key-pass env:KEY_PASSWORD \
  --out app-release.apk app/build/outputs/apk/release/app-release-unsigned.apk

# Keep updates installable over the APK published with dfiles 2.1.
expected=96e4d91b9784a926de4df7c49fcf0ebb60b49806c7c96c0c2f9fd0534a65632f
certificates=$("$signer" verify --print-certs app-release.apk)
if ! grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<< "$certificates"; then
  echo "Signing certificate does not match dfiles 2.1" >&2
  exit 1
fi
