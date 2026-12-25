#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=.artifacts/projectm-android-tests
mkdir -p "$out/java"
"${CXX:-c++}" -std=c++17 -Wall -Wextra -Werror -I app/src/main/cpp/projectm tests/projectm-android/pixel_test.cpp -o "$out/pixel-test"
"$out/pixel-test"
javac -d "$out/java" app/src/main/java/com/glyphix/app/logic/worlds/ProjectMPreview.java tests/projectm-android/FallbackTest.java
java -Djava.library.path="$out" -cp "$out/java" FallbackTest
