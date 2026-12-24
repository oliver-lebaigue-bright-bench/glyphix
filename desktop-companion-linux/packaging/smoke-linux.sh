#!/usr/bin/env bash
# Run only under an isolated Xvfb session. Never press Start, connect RGB, or capture media.
set -euo pipefail
binary="${1:-/usr/bin/glyphix-desktop-companion}"
test -n "${DISPLAY:-}"
smoke=$(mktemp -d)
pid=
cleanup() {
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi
  rm -rf "$smoke"
}
trap cleanup EXIT
mkdir -p "$smoke/home" "$smoke/config" "$smoke/runtime"
chmod 700 "$smoke/runtime"
export HOME="$smoke/home" XDG_CONFIG_HOME="$smoke/config" XDG_RUNTIME_DIR="$smoke/runtime"
# Explicitly no real sound server, even if one exists on the runner.
export PULSE_SERVER="unix:$smoke/nonexistent-pulse-socket"
"$binary" --version | grep -Fx 'Glyphix Desktop Companion 1.0.0 (Linux)'
"$binary" > "$smoke/app.log" 2>&1 &
pid=$!
found=0
for i in {1..100}; do
  kill -0 "$pid" || { cat "$smoke/app.log"; exit 1; }
  if xwininfo -root -tree 2>/dev/null | grep -q 'Glyphix Desktop Companion'; then found=1; break; fi
  sleep .2
done
if [[ "$found" != 1 ]]; then cat "$smoke/app.log"; echo 'Glyphix window not found'; exit 1; fi
sleep 2
kill -0 "$pid"
xwininfo -root -tree | grep 'Glyphix Desktop Companion'
if ss -H -lunp | grep -E ':(12347|12348)\b' | grep -q "pid=$pid,"; then
  echo 'Unexpected legacy UDP listener at startup'; exit 1
fi
ps --ppid "$pid" -o comm= > "$smoke/children" || true
if grep -Eq '^(parec|pw-record|openrgb)$' "$smoke/children"; then
  echo 'Unexpected capture or hardware process on startup'; exit 1
fi
echo 'PASS: installed Linux companion displayed its idle window without media capture, RGB connection or legacy UDP listener'
