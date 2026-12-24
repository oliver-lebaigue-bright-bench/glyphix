#!/usr/bin/env bash
# Owner-only release signing. Never creates or selects a debug key.
set -euo pipefail
set +x
root="$(cd "$(dirname "$0")/.." && pwd)"
out="$root/tvApp/build/outputs/apk/release/glyphix-tv-v1.0.0.apk"
[[ ! -e "$out" ]] || { echo "Preserve the previous final APK outside the build output before rebuilding." >&2; exit 1; }
# Interactive owner path; CI/experienced builders can supply the private env instead.
if [[ -t 0 ]]; then
    echo "Use only the official Glyphix TV production key. Never send or commit its passwords."
    [[ -n "${TV_RELEASE_KEYSTORE:-}" ]] || read -r -p "TV production keystore file path: " TV_RELEASE_KEYSTORE
    [[ -n "${TV_RELEASE_ALIAS:-}" ]] || read -r -p "TV production key alias: " TV_RELEASE_ALIAS
    if [[ -z "${TV_RELEASE_STORE_PASSWORD:-}" ]]; then read -r -s -p "Keystore password (hidden): " TV_RELEASE_STORE_PASSWORD; printf '\n'; fi
    if [[ -z "${TV_RELEASE_KEY_PASSWORD:-}" ]]; then read -r -s -p "Key password (hidden): " TV_RELEASE_KEY_PASSWORD; printf '\n'; fi
    [[ -n "${TV_RELEASE_CERT_SHA256:-}" ]] || read -r -p "Independently confirmed TV public certificate SHA-256: " TV_RELEASE_CERT_SHA256
fi
: "${TV_RELEASE_KEYSTORE:?Set the publisher-approved TV release keystore path}"
: "${TV_RELEASE_ALIAS:?Set the approved TV key alias}"
: "${TV_RELEASE_STORE_PASSWORD:?Provide via a private environment}"
: "${TV_RELEASE_KEY_PASSWORD:?Provide via a private environment}"
: "${TV_RELEASE_CERT_SHA256:?Set the pinned publisher release certificate digest (64 hex characters)}"
export TV_RELEASE_KEYSTORE TV_RELEASE_ALIAS TV_RELEASE_STORE_PASSWORD TV_RELEASE_KEY_PASSWORD TV_RELEASE_CERT_SHA256
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
: "${sdk:?Set Android SDK path}"
tools="$sdk/build-tools/35.0.0"
[[ -f "$TV_RELEASE_KEYSTORE" && -x "$tools/apksigner" && -x "$tools/zipalign" ]]
expected="$(printf '%s' "$TV_RELEASE_CERT_SHA256" | tr '[:upper:]' '[:lower:]' | tr -d ':')"
[[ "$expected" =~ ^[0-9a-f]{64}$ ]]
bash "$root/scripts/build-tv.sh" assembleRelease lintRelease
src="$root/tvApp/build/outputs/apk/release/GlyphixTV-release-unsigned.apk"
work="$(mktemp -d "$root/tvApp/build/.release-sign.XXXXXX")"
trap 'rm -rf "$work"; unset TV_RELEASE_KEYSTORE TV_RELEASE_ALIAS TV_RELEASE_STORE_PASSWORD TV_RELEASE_KEY_PASSWORD TV_RELEASE_CERT_SHA256' EXIT
"$tools/zipalign" -f -P 16 4 "$src" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$TV_RELEASE_KEYSTORE" --ks-key-alias "$TV_RELEASE_ALIAS" \
    --ks-pass env:TV_RELEASE_STORE_PASSWORD --key-pass env:TV_RELEASE_KEY_PASSWORD \
    --out "$work/signed.apk" "$work/aligned.apk"
report="$("$tools/apksigner" verify --verbose --print-certs "$work/signed.apk")"
actual="$(printf '%s\n' "$report" | awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}')"
[[ "$actual" == "$expected" ]] || { echo "Signer mismatch; no output published." >&2; exit 1; }
if printf '%s\n' "$report" | grep -Ei 'certificate DN:.*debug' >/dev/null; then
    echo "Debug certificate rejected." >&2; exit 1
fi
"$tools/zipalign" -c -P 16 4 "$work/signed.apk"
badging="$("$tools/aapt" dump badging "$work/signed.apk")"
printf '%s\n' "$badging" | grep -q "name='com.glyphix.tv' versionCode='2' versionName='1.0.0'"
printf '%s\n' "$badging" | grep -q '^leanback-launchable-activity:'
if printf '%s\n' "$badging" | grep -q '^application-debuggable'; then exit 1; fi
mv "$work/signed.apk" "$out"
shasum -a 256 "$out"
