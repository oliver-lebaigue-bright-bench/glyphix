#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=.artifacts/localai-tests
mkdir -p "$out"
javac -d "$out" app/src/main/java/com/glyphix/app/logic/localai/LocalAiPolicy.java tests/localai/LocalAiPolicyTest.java
java -cp "$out" LocalAiPolicyTest
