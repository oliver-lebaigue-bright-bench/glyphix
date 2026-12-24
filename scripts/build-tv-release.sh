#!/usr/bin/env bash
# Owner-only release signing. Never creates or selects a debug key.
set -euo pipefail
set +x
root="$(cd "$(dirname "$0")/.." && pwd)"
out="$root/tvApp/build/outputs/apk/release/glyphix-tv-v1.0.0.apk"
[[ ! -e "$out" ]] || { echo "Preserve the previous final APK outside the build output before rebuilding." >&2; exit 1; }
: "${TV_RELEASE_KEYSTORE:?Set the publisher-approved TV release keystore path}"
: "${TV_RELEASE_ALIAS:?Set the approved TV key alias}"
: "${TV_RELEASE_STORE_PASSWORD:?Provide via a private environment}"
: "${TV_RELEASE_KEY_PASSWORD:?Provide via a private environment}"
: "${TV_RELEASE_CERT_SHA256:?Set the pinned publisher release certificate digest (64 hex characters)}"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
: "${sdk:?Set Android SDK path}"
tools="$sdk/build-tools/35.0.0"
[[ -f "$TV_RELEASE_KEYSTORE" && -x "$tools/apksigner" && -x "$tools/zipalign" ]]
expected="$(printf '%s' "$TV_RELEASE_CERT_SHA256" | tr '[:upper:]' '[:lower:]' | tr -d ':')"
[[ "$expected" =~ ^[0-9a-f]{64}$ ]]
bash "$root/scripts/build-tv.sh" assembleRelease lintRelease
src="$root/tvApp/build/outputs/apk/release/GlyphixTV-release-unsigned.apk"
work="$(mktemp -d "$root/tvApp/build/.release-sign.XXXXXX")"
trap 'rm -rf "$work"' EXIT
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
