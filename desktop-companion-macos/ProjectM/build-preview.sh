#!/usr/bin/env bash
# Build reproducibly from official, checksum-pinned source releases. Nothing is installed system-wide.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
arch=${1:-arm64}
out=${2:?Usage: build-preview.sh arm64|x86_64 output-directory}
case "$arch" in arm64|x86_64) ;; *) echo 'Unsupported architecture' >&2; exit 2;; esac
[[ $(uname -s) == Darwin ]] || { echo 'This projectM adapter currently supports macOS.' >&2; exit 2; }
root=${GLYPHIX_PROJECTM_BUILD_DIR:-"$here/../../.artifacts/projectm-build/$arch"}
mkdir -p "$root" "$out"
root=$(cd "$root" && pwd); out=$(cd "$out" && pwd)
export TMPDIR="$root"
fetch() {
  local url=$1 file=$2 sha=$3 folder=$4
  if [[ ! -f "$root/$file" ]]; then curl --fail --silent --show-error --location --retry 2 "$url" -o "$root/$file.part"; mv "$root/$file.part" "$root/$file"; fi
  echo "$sha  $root/$file" | shasum -a 256 -c -
  if [[ ! -d "$root/$folder" ]]; then tar -xzf "$root/$file" -C "$root"; fi
}
fetch 'https://github.com/projectM-visualizer/projectm/releases/download/v4.1.8/libprojectM-4.1.8.tar.gz' 'libprojectM-4.1.8.tar.gz' f72135e8b8e5fd807f908537255b41ac7ba4830309265e830cb756535487239e 'libprojectM-4.1.8'
fetch 'https://github.com/libsdl-org/SDL/releases/download/release-2.32.10/SDL2-2.32.10.tar.gz' 'SDL2-2.32.10.tar.gz' 5f5993c530f084535c65a6879e9b26ad441169b3e25d789d83287040a9ca5165 'SDL2-2.32.10'
common=(-DCMAKE_BUILD_TYPE=Release -DCMAKE_OSX_ARCHITECTURES="$arch" -DCMAKE_OSX_DEPLOYMENT_TARGET=14.2 -DCMAKE_INSTALL_PREFIX="$root/install" -DCMAKE_INSTALL_LIBDIR=lib)
cmake -S "$root/libprojectM-4.1.8" -B "$root/projectm-build" "${common[@]}" \
  -DBUILD_SHARED_LIBS=ON -DENABLE_SYSTEM_PROJECTM_EVAL=OFF -DENABLE_PLAYLIST=OFF -DENABLE_INSTALL=ON -DBUILD_TESTING=OFF -DENABLE_SDL_UI=OFF
cmake --build "$root/projectm-build" --parallel 2
cmake --install "$root/projectm-build"
cmake -S "$root/SDL2-2.32.10" -B "$root/sdl-build" "${common[@]}" \
  -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TEST=OFF -DSDL_TESTS=OFF -DSDL_AUDIO=OFF -DSDL_JOYSTICK=OFF -DSDL_HAPTIC=OFF -DSDL_HIDAPI=OFF -DSDL_SENSOR=OFF
cmake --build "$root/sdl-build" --parallel 2
cmake --install "$root/sdl-build"
clang++ -std=c++17 -O2 -arch "$arch" -mmacosx-version-min=14.2 \
  -I "$root/install/include" -I "$root/install/include/SDL2" "$here/preview.cpp" \
  -L "$root/install/lib" -lprojectM-4 -lSDL2 -framework OpenGL \
  -Wl,-rpath,@loader_path -o "$out/glyphix-projectm-preview"
# Copy the library at its install-name, not a symlink that refers to a build directory.
cp -L "$root/install/lib/libprojectM-4.4.dylib" "$out/libprojectM-4.4.dylib"
cp -L "$root/install/lib/libSDL2-2.0.0.dylib" "$out/libSDL2-2.0.0.dylib"
install_name_tool -id @rpath/libprojectM-4.4.dylib "$out/libprojectM-4.4.dylib"
install_name_tool -id @rpath/libSDL2-2.0.0.dylib "$out/libSDL2-2.0.0.dylib"
# SDL's generated install-name can vary with the CMake version. Rewrite the actual link to the bundled library.
sdl_dep=$(otool -L "$out/glyphix-projectm-preview" | awk '/libSDL2-2\.0/{print $1; exit}')
[[ -n "$sdl_dep" ]] || { echo 'SDL2 shared library missing from renderer' >&2; exit 1; }
if [[ "$sdl_dep" != '@rpath/libSDL2-2.0.0.dylib' ]]; then
  install_name_tool -change "$sdl_dep" @rpath/libSDL2-2.0.0.dylib "$out/glyphix-projectm-preview"
fi
# Fulfil dynamic-link attribution/source distribution. Source releases are small and unmodified.
mkdir -p "$out/notices"
cp "$root/libprojectM-4.1.8/LICENSE.txt" "$out/notices/projectM-LICENSE.txt"
cp "$root/libprojectM-4.1.8/AUTHORS.txt" "$out/notices/projectM-AUTHORS.txt"
cp "$root/SDL2-2.32.10/LICENSE.txt" "$out/notices/SDL2-LICENSE.txt"
cp "$root/libprojectM-4.1.8.tar.gz" "$root/SDL2-2.32.10.tar.gz" "$out/notices/"
cp "$here/THIRD-PARTY-NOTICES.txt" "$out/notices/"
# A library user must be able to replace the LGPL shared library; no library validation requirement is added.
for f in "$out/libprojectM-4.4.dylib" "$out/libSDL2-2.0.0.dylib" "$out/glyphix-projectm-preview"; do codesign --force --sign - "$f"; done
printf 'projectM preview built at %s\n' "$out"
