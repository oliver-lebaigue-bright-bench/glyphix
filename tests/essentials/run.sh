#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=.artifacts/essentials-tests
mkdir -p "$out"
javac -d "$out" app/src/main/java/com/glyphix/app/logic/device/DeviceReading.java tests/essentials/DeviceReadingTest.java
java -cp "$out" DeviceReadingTest

python3 tests/essentials/check_entrypoints.py
