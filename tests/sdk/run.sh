#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
# Keep temporary build output in the checkout (for external-volume development).
mkdir -p .artifacts
out=$(mktemp -d .artifacts/sdk-test.XXXXXXXX)
trap 'rm -rf "$out"' EXIT
java_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
"${java_bin}" com.sun.tools.javac.Main -d "$out" \
  app/src/main/java/com/glyphix/app/logic/mesh/*.java \
  app/src/main/java/com/glyphix/app/logic/studio/LightTimeline.java \
  app/src/main/java/com/glyphix/app/logic/studio/TimelineCodec.java \
  tests/mesh/SpectrumFrameFixture.java tests/sdk/StudioFixture.java tests/sdk/SdkMeshHost.java
export GLYPHIX_JAVA_FRAME_FIXTURE=$("$java_bin" -cp "$out" SpectrumFrameFixture)
export GLYPHIX_JAVA_STUDIO_FIXTURE=$("$java_bin" -cp "$out" StudioFixture)
keytool_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}keytool
keystore="$out/loopback.p12"
"$keytool_bin" -genkeypair -alias sdk-test -keyalg EC -groupname secp256r1 -validity 1 -dname 'CN=SDK loopback fixture' -storetype PKCS12 -keystore "$keystore" -storepass sdk-fixture-only -keypass sdk-fixture-only >/dev/null 2>&1
export GLYPHIX_SDK_JAVA="$java_bin"
export GLYPHIX_SDK_CLASSES="$out"
export GLYPHIX_SDK_KEYSTORE="$keystore"
export PYTHONDONTWRITEBYTECODE=1
export PYTHONPATH="$PWD/sdk"
python3 -m unittest discover -s tests/sdk -v
python3 sdk/examples/visual_preview.py
