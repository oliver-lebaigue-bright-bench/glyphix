#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
mkdir -p .artifacts
out=$(mktemp -d .artifacts/terms-test.XXXXXXXX)
trap 'rm -rf "$out"' EXIT
java_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
"$java_bin" com.sun.tools.javac.Main -d "$out" app/src/main/java/com/glyphix/app/logic/terms/TermsAcceptancePolicy.java tests/terms/TermsAcceptancePolicyTest.java
"$java_bin" -cp "$out" TermsAcceptancePolicyTest
PYTHONDONTWRITEBYTECODE=1 python3 tests/terms/entrypoints.py
