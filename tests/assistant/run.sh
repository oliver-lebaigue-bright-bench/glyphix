#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=.artifacts/assistant-tests
mkdir -p "$out"
javac -d "$out" app/src/main/java/com/glyphix/app/logic/assistant/AssistantCommands.java tests/assistant/AssistantCommandsTest.java
java -cp "$out" AssistantCommandsTest
python3 tests/assistant/check_entrypoint.py
