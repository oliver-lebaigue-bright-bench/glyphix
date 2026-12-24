#!/usr/bin/env bash
# Run only by the authorized owner of Glyphix's production signing key.
set -euo pipefail
set +x
cd "$(dirname "$0")/.."
if [[ -f dist/glyphix-mobile-v1.0.0.apk ]]; then
  echo "A final APK already exists in dist. Preserve it and move it aside yourself before rebuilding."
  exit 1
fi
python=python3
command -v "$python" >/dev/null 2>&1 || python=python
command -v "$python" >/dev/null 2>&1 || { echo "Python 3 is required."; exit 1; }
command -v keytool >/dev/null 2>&1 || { echo "JDK 21 (with keytool) is required."; exit 1; }
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk" || ! -d "$sdk/build-tools/37.0.0" ]]; then
  echo "Install Android SDK build-tools 37.0.0 and set ANDROID_HOME first."
  exit 1
fi
echo "Use the official Glyphix production key. Never send or commit its passwords."
read -r -p "Production keystore file path: " GLYPHIX_RELEASE_KEYSTORE
read -r -p "Production key alias: " GLYPHIX_RELEASE_KEY_ALIAS
read -r -s -p "Keystore password (hidden): " GLYPHIX_RELEASE_STORE_PASSWORD
printf '\n'
read -r -s -p "Key password (hidden): " GLYPHIX_RELEASE_KEY_PASSWORD
printf '\n'
test -f "$GLYPHIX_RELEASE_KEYSTORE"
test -n "$GLYPHIX_RELEASE_KEY_ALIAS"
test -n "$GLYPHIX_RELEASE_STORE_PASSWORD"
test -n "$GLYPHIX_RELEASE_KEY_PASSWORD"
export GLYPHIX_RELEASE_KEYSTORE GLYPHIX_RELEASE_KEY_ALIAS GLYPHIX_RELEASE_STORE_PASSWORD GLYPHIX_RELEASE_KEY_PASSWORD
trap 'unset GLYPHIX_RELEASE_KEYSTORE GLYPHIX_RELEASE_KEY_ALIAS GLYPHIX_RELEASE_STORE_PASSWORD GLYPHIX_RELEASE_KEY_PASSWORD' EXIT
cert=$(keytool -exportcert -keystore "$GLYPHIX_RELEASE_KEYSTORE" -alias "$GLYPHIX_RELEASE_KEY_ALIAS" -storepass:env GLYPHIX_RELEASE_STORE_PASSWORD | "$python" -c 'import hashlib,sys; print(hashlib.sha256(sys.stdin.buffer.read()).hexdigest())')
echo "Selected key public certificate SHA-256: $cert"
read -r -p "Confirm this is the authorized production key (type YES): " confirmed
[[ "$confirmed" == "YES" ]] || { echo "Cancelled; no build."; exit 1; }
"$python" simpmusic-integration/prepare.py
bash .simpmusic-build/gradlew -p .simpmusic-build glyphix:assembleRelease -PglyphixStableRelease=true --no-configuration-cache
shopt -s nullglob
files=(app/build/outputs/apk/release/*.apk)
if [[ "${#files[@]}" != 1 ]]; then
  echo "Expected exactly one universal phone APK; inspect the output directory."
  exit 1
fi
mkdir -p dist
"$python" tools/verify-christmas-apk.py "${files[0]}" --build-tools "$sdk/build-tools/37.0.0" --expected-cert-sha256 "$cert" > dist/glyphix-mobile-v1.0.0-verification.json
cp "${files[0]}" dist/glyphix-mobile-v1.0.0.apk
cmp "${files[0]}" dist/glyphix-mobile-v1.0.0.apk
echo "Produced and technically verified: dist/glyphix-mobile-v1.0.0.apk"
echo "Complete device/identity, privacy and corresponding-source sign-off before publishing."
