#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
"$java_bin" com.sun.tools.javac.Main -d "$out" app/src/main/java/com/glyphix/app/logic/update/*.java app/src/main/java/com/glyphix/app/logic/safety/TorchSafetyLimiter.java app/src/main/java/com/glyphix/app/logic/safety/TorchFrameWatchdog.java tests/release/*.java tests/safety/*.java app/src/main/java/com/glyphix/app/music/MusicSessionPolicy.java tests/simpmusic/MusicSessionPolicyTest.java
for suite in ReleaseVersionTest ReleaseAssetsTest UpdatePolicyTest TorchSafetyLimiterTest TorchFrameWatchdogTest MusicSessionPolicyTest; do
  "$java_bin" -cp "$out" "$suite"
done
node --test website/tests/release-assets.test.mjs
bash tests/startup/run.sh

PYTHONDONTWRITEBYTECODE=1 python3 tests/christmas/test-apk-verification.py

bash tests/safety/strobe/run.sh

bash tests/terms/run.sh
PYTHONDONTWRITEBYTECODE=1 python3 tests/christmas/test-glyph-bars.py

PYTHONDONTWRITEBYTECODE=1 python3 tests/christmas/test-license-privacy.py
