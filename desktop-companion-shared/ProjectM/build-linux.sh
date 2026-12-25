#!/usr/bin/env bash
# Build native renderer from official pinned sources. Does not install any system packages.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[[ $(uname -s) == Linux ]] || { echo 'Build this package on native Linux.' >&2; exit 2; }
out=${1:?Usage: build-linux.sh output-directory}
arch=$(uname -m)
root=${GLYPHIX_PROJECTM_BUILD_DIR:-"$here/../../.artifacts/projectm-linux/$arch"}
mkdir -p "$root" "$out"
root=$(cd "$root" && pwd); out=$(cd "$out" && pwd); export TMPDIR="$root"
fetch() {
  local url=$1 file=$2 sha=$3 folder=$4
  if [[ ! -f "$root/$file" ]]; then curl --fail --silent --show-error --location --retry 2 "$url" -o "$root/$file.part"; mv "$root/$file.part" "$root/$file"; fi
  echo "$sha  $root/$file" | sha256sum -c -
  if [[ ! -d "$root/$folder" ]]; then tar -xzf "$root/$file" -C "$root"; fi
}
fetch 'https://github.com/projectM-visualizer/projectm/releases/download/v4.1.8/libprojectM-4.1.8.tar.gz' 'libprojectM-4.1.8.tar.gz' f72135e8b8e5fd807f908537255b41ac7ba4830309265e830cb756535487239e 'libprojectM-4.1.8'
fetch 'https://github.com/libsdl-org/SDL/releases/download/release-2.32.10/SDL2-2.32.10.tar.gz' 'SDL2-2.32.10.tar.gz' 5f5993c530f084535c65a6879e9b26ad441169b3e25d789d83287040a9ca5165 'SDL2-2.32.10'
common=(-DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$root/install" -DCMAKE_INSTALL_LIBDIR=lib)
cmake -S "$root/libprojectM-4.1.8" -B "$root/projectm-build" "${common[@]}" \
  -DBUILD_SHARED_LIBS=ON -DENABLE_SYSTEM_PROJECTM_EVAL=OFF -DENABLE_PLAYLIST=OFF -DENABLE_INSTALL=ON -DBUILD_TESTING=OFF -DENABLE_SDL_UI=OFF
cmake --build "$root/projectm-build" --parallel 2; cmake --install "$root/projectm-build"
cmake -S "$root/SDL2-2.32.10" -B "$root/sdl-build" "${common[@]}" \
  -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TEST=OFF -DSDL_TESTS=OFF -DSDL_AUDIO=OFF -DSDL_JOYSTICK=OFF -DSDL_HAPTIC=OFF -DSDL_HIDAPI=OFF -DSDL_SENSOR=OFF
cmake --build "$root/sdl-build" --parallel 2; cmake --install "$root/sdl-build"
cmake -S "$here" -B "$root/preview-build" "${common[@]}" -DCMAKE_PREFIX_PATH="$root/install"
cmake --build "$root/preview-build" --parallel 2; cmake --install "$root/preview-build" --prefix "$out"
cp -L "$root/install/lib/libprojectM-4.so.4" "$out/libprojectM-4.so.4"
cp -L "$root/install/lib/libSDL2-2.0.so.0" "$out/libSDL2-2.0.so.0"
mkdir -p "$out/notices"
cp "$root/libprojectM-4.1.8/LICENSE.txt" "$out/notices/projectM-LICENSE.txt"
cp "$root/libprojectM-4.1.8/AUTHORS.txt" "$out/notices/projectM-AUTHORS.txt"
cp "$root/SDL2-2.32.10/LICENSE.txt" "$out/notices/SDL2-LICENSE.txt"
cp "$root/libprojectM-4.1.8.tar.gz" "$root/SDL2-2.32.10.tar.gz" "$out/notices/"
cp "$here/THIRD-PARTY-NOTICES.txt" "$out/notices/"
printf 'projectM preview built at %s\n' "$out"
