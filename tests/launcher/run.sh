#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=.artifacts/launcher-tests
mkdir -p "$out"
javac -d "$out" app/src/main/java/com/glyphix/app/ui/launcher/LauncherPolicy.java tests/launcher/LauncherPolicyTest.java
java -cp "$out" LauncherPolicyTest
python3 tests/launcher/check_entrypoints.py
