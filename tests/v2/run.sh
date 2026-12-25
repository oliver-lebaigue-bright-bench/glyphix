#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
"$java_bin" com.sun.tools.javac.Main -d "$out" \
  app/src/main/java/com/glyphix/app/logic/update/*.java \
  app/src/main/java/com/glyphix/app/logic/mesh/*.java \
  app/src/main/java/com/glyphix/app/logic/studio/*.java \
  app/src/main/java/com/glyphix/app/logic/worlds/*.java \
  app/src/main/java/com/glyphix/app/logic/safety/*.java \
  tests/release/*.java tests/mesh/*.java tests/studio/*.java tests/worlds/*.java tests/safety/*.java
for suite in ReleaseVersionTest ReleaseAssetsTest UpdatePolicyTest ContributorRefreshPolicyTest SpectrumFrameTest MeshClockTest MeshPlaybackBufferTest LightTimelineTest TimelineCodecTest TorchSafetyLimiterTest CaptureFramePolicyTest MeshPairingTest MeshRecordTest MeshHubTest StudioEditorTest StudioProjectCodecTest StudioDraftStoreTest StudioMeshEnvelopeTest WorldsTest StereoVisualPreviewTest; do
  "$java_bin" -cp "$out" "$suite"
done
keytool_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}keytool
keystore="$out/loopback-test.p12"
"$keytool_bin" -genkeypair -alias mesh-test -keyalg EC -groupname secp256r1 -validity 1 -dname 'CN=Glyphix loopback test' -storetype PKCS12 -keystore "$keystore" -storepass test-only-password -keypass test-only-password >/dev/null 2>&1
for suite in MeshTlsTest MeshSessionTest MeshControllerTest MeshMultiSessionTest MeshLocalHostTest; do
  "$java_bin" -cp "$out" "$suite" "$keystore"
done
PYTHONDONTWRITEBYTECODE=1 python3 tests/mesh/interop_test.py "$("$java_bin" -cp "$out" SpectrumFrameFixture)"
node --test website/tests/release-assets.test.mjs
