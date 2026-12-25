#!/usr/bin/env bash
# Prepare an exact, unmodified upstream source and bundled source notices.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
out="$here/.artifacts/projectm-android"
mkdir -p "$out/notices/projectm"
archive="$out/libprojectM-4.1.8.tar.gz"
if [[ -n "${1:-}" ]]; then cp "$1" "$archive"; elif [[ ! -f "$archive" ]]; then
  curl -fL --retry 2 -o "$archive.part" 'https://github.com/projectM-visualizer/projectm/releases/download/v4.1.8/libprojectM-4.1.8.tar.gz'
  mv "$archive.part" "$archive"
fi
printf '%s  %s\n' f72135e8b8e5fd807f908537255b41ac7ba4830309265e830cb756535487239e "$archive" | (command -v sha256sum >/dev/null && sha256sum -c - || shasum -a 256 -c -)
rm -rf "$out/libprojectM-4.1.8"
tar -xzf "$archive" -C "$out"
# Android Gradle's asset merger expands a trailing .gz and removes that suffix.
# Give the archive a neutral extension so the exact upstream bytes survive packaging.
cp "$archive" "$out/notices/projectm/libprojectM-4.1.8.tar.gz.bin"
rm -f "$out/notices/projectm/libprojectM-4.1.8.tar.gz"
cp "$out/libprojectM-4.1.8/LICENSE.txt" "$out/notices/projectm/"
cp "$out/libprojectM-4.1.8/AUTHORS.txt" "$out/notices/projectm/"
cp "$here/app/src/main/cpp/projectm/NOTICE.txt" "$out/notices/projectm/"
cp "$here/Docs/projectm-android.md" "$out/notices/projectm/"
