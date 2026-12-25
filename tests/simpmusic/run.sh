#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
output=$(mktemp -d)
trap 'rm -rf "$output"' EXIT
java com.sun.tools.javac.Main -d "$output" \
  .simpmusic-build/core/media/media3/src/main/java/com/maxrave/media3/audio/GlyphixPcmDecoder.java \
  tests/simpmusic/PcmDecoderTest.java \
  app/src/main/java/com/glyphix/app/music/MusicSessionPolicy.java \
  tests/simpmusic/MusicSessionPolicyTest.java
java -cp "$output" PcmDecoderTest
java -cp "$output" MusicSessionPolicyTest

python3 tests/simpmusic/backup_policy_test.py

# This is the prepared replacement, not the original dependency or a test stub.
patched=".simpmusic-build/glyphix-patched-maven/com/github/maxrave-dev/PipePipeExtractor/extractor/27aac1e14e/extractor-27aac1e14e.jar"
test -f "$patched"
java com.sun.tools.javac.Main -cp "$patched" -d "$output" tests/simpmusic/PipePipeTlsTest.java
java -cp "$output:$patched" PipePipeTlsTest

PYTHONDONTWRITEBYTECODE=1 python3 tests/simpmusic/android_packaging_policy_test.py

PYTHONDONTWRITEBYTECODE=1 python3 tests/simpmusic/locked_dependency_cache_test.py
