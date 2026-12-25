#!/usr/bin/env bash
# Run only under an isolated Xvfb session. Never press Start, connect RGB, or capture media.
set -euo pipefail
binary="${1:-/usr/bin/glyphix-desktop-companion}"
screenshot="${2:-}"
test -n "${DISPLAY:-}"
smoke=$(mktemp -d)
pid=
desktop_pids=()
cleanup() {
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi
  for desktop_pid in "${desktop_pids[@]}"; do kill "$desktop_pid" 2>/dev/null || true; done
  for desktop_pid in "${desktop_pids[@]}"; do wait "$desktop_pid" 2>/dev/null || true; done
  rm -rf "$smoke"
}
trap cleanup EXIT
mkdir -p "$smoke/home" "$smoke/config" "$smoke/runtime"
chmod 700 "$smoke/runtime"
export HOME="$smoke/home" XDG_CONFIG_HOME="$smoke/config" XDG_RUNTIME_DIR="$smoke/runtime"
# Explicitly no real sound server, even if one exists on the runner.
export PULSE_SERVER="unix:$smoke/nonexistent-pulse-socket"
if [[ -n "$screenshot" ]]; then
  # Run an actual XFCE desktop, with its normal window manager, wallpaper and panel.
  # The entire desktop uses the fresh temporary home and private Xvfb display.
  export XDG_CURRENT_DESKTOP=XFCE DESKTOP_SESSION=xfce
  mkdir -p "$HOME/Desktop" "$XDG_CONFIG_HOME/xfce4/xfconf/xfce-perchannel-xml"
  if [[ -f /etc/xdg/xfce4/panel/default.xml ]]; then
    cp /etc/xdg/xfce4/panel/default.xml "$XDG_CONFIG_HOME/xfce4/xfconf/xfce-perchannel-xml/xfce4-panel.xml"
  fi
  xfwm4 --compositor=off > "$smoke/xfwm.log" 2>&1 & desktop_pids+=("$!")
  wm_ready=0
  for i in {1..100}; do
    if xprop -root _NET_SUPPORTING_WM_CHECK | grep -q 'window id #'; then wm_ready=1; break; fi
    sleep .1
  done
  test "$wm_ready" = 1 || { cat "$smoke/xfwm.log"; exit 1; }
  xfdesktop > "$smoke/xfdesktop.log" 2>&1 & desktop_pids+=("$!")
  xfce4-panel > "$smoke/panel.log" 2>&1 & desktop_pids+=("$!")
  desktop_ready=0
  for i in {1..100}; do
    tree=$(xwininfo -root -tree 2>/dev/null)
    if grep -qi 'xfdesktop' <<< "$tree" && grep -qi 'xfce4-panel' <<< "$tree"; then desktop_ready=1; break; fi
    sleep .2
  done
  test "$desktop_ready" = 1 || { cat "$smoke/xfdesktop.log" "$smoke/panel.log"; exit 1; }
fi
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

if [[ -n "$screenshot" ]]; then
  # Capture the actual X11 root window, not the application window or a mockup.
  # No screenshot leaves the workstation except this explicitly isolated CI session.
  import -window root -silent "$screenshot"
  test "$(identify -format '%wx%h' "$screenshot")" = '1600x1000'
  test -s "$screenshot"
  echo "PASS: actual 1600x1000 XFCE desktop screenshot saved"
fi
