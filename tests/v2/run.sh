#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
"$java_bin" com.sun.tools.javac.Main -d "$out" \
  app/src/main/java/com/glyphix/app/logic/update/ReleaseVersion.java \
  app/src/main/java/com/glyphix/app/logic/mesh/*.java \
  app/src/main/java/com/glyphix/app/logic/studio/*.java \
  app/src/main/java/com/glyphix/app/logic/safety/*.java \
  tests/release/ReleaseVersionTest.java tests/mesh/*.java tests/studio/*.java tests/safety/*.java
for suite in ReleaseVersionTest SpectrumFrameTest MeshClockTest MeshPlaybackBufferTest LightTimelineTest TimelineCodecTest TorchSafetyLimiterTest; do
  "$java_bin" -cp "$out" "$suite"
done
PYTHONDONTWRITEBYTECODE=1 python3 tests/mesh/interop_test.py "$("$java_bin" -cp "$out" SpectrumFrameFixture)"
node --test website/tests/release-assets.test.mjs
