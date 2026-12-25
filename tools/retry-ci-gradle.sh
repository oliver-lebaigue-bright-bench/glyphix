#!/usr/bin/env bash
# Retry once after a proven transient artifact-host outage; never retry compile errors.
set -euo pipefail
[[ $# -gt 0 ]] || { echo 'Usage: retry-ci-gradle.sh gradle-command [arguments...]' >&2; exit 2; }
log=$(mktemp "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/glyphix-gradle.XXXXXXXX")
trap 'rm -f "$log"' EXIT
status=0
"$@" 2>&1 | tee "$log" || status=${PIPESTATUS[0]}
if [[ $status -eq 0 ]]; then exit 0; fi
if ! grep -Eq 'Received status code (429|503)|HTTP (429|503)|Too Many Requests|Service Unavailable' "$log"; then exit "$status"; fi
echo 'Artifact repository is temporarily unavailable; wait 60 seconds before one retry.'
sleep 60
exec "$@"
