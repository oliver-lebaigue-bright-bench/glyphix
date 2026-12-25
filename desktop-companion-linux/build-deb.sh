#!/usr/bin/env bash
# Standalone Debian amd64 package; never invokes playback, capture or hardware.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/.." && pwd)"
version=1.0.0
package=glyphix-dc-linux
dist="$here/dist"
mkdir -p "$dist"
work="$(mktemp -d "$dist/.deb-build.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
publish="$work/publish"
stage="$work/package"
app="$stage/usr/lib/glyphix-desktop-companion"
doc="$stage/usr/share/doc/$package"
opts=()
if [[ "${GLYPHIX_DEB_NO_RESTORE:-0}" == 1 ]]; then opts+=(--no-restore); fi
command -v dotnet >/dev/null
command -v dpkg-deb >/dev/null
dotnet publish "$here/GlyphixDesktopCompanion.Linux.csproj" -c Release -r linux-x64 --self-contained true \
  -p:PublishSingleFile=false -p:DebugType=None -p:DebugSymbols=false -p:ContinuousIntegrationBuild=true \
  -o "$publish" "${opts[@]}" --nologo
# Opt in to the v2 native renderer when preparing a development DEB. It remains optional for legacy packaging.
if [[ "${GLYPHIX_ENABLE_PROJECTM:-0}" == 1 ]]; then
  test "$(uname -m)" = x86_64
  bash "$root/desktop-companion-shared/ProjectM/build-linux.sh" "$publish/projectm"
fi
# Ensure the actual packaged executable, not a placeholder wrapper, identifies itself.
test "$("$publish/GlyphixDesktopCompanion" --version)" = "Glyphix Desktop Companion $version (Linux)"
# The source project excludes restricted font assets. Do not copy any font directories.
if find "$publish" -iname 'ntype*' -o -iname 'rondana*' | grep -q .; then
  echo 'Restricted font present in publish output' >&2; exit 1
fi
mkdir -p "$stage/DEBIAN" "$app" "$doc" "$stage/usr/bin" "$stage/usr/share/applications"
cp -a "$publish/." "$app/"
cat > "$stage/usr/bin/glyphix-desktop-companion" <<'LAUNCHER'
#!/usr/bin/env sh
set -eu
binary_dir="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
exec "$binary_dir/../lib/glyphix-desktop-companion/GlyphixDesktopCompanion" "$@"
LAUNCHER
chmod 0755 "$stage/usr/bin/glyphix-desktop-companion" "$app/GlyphixDesktopCompanion"
sed -e 's@^Exec=.*@Exec=/usr/bin/glyphix-desktop-companion\nTryExec=/usr/bin/glyphix-desktop-companion@' \
  "$here/glyphix-companion.desktop" > "$stage/usr/share/applications/glyphix-companion.desktop"
install -Dm0644 "$here/Assets/app_icon.png" "$stage/usr/share/icons/hicolor/512x512/apps/glyphix-companion.png"
install -m0644 "$root/LICENSE" "$doc/copyright"
install -m0644 "$here/README.md" "$doc/README.md"
python3 "$here/packaging/collect-notices.py" "$here/obj/project.assets.json" \
   "$publish/GlyphixDesktopCompanion.deps.json" "$root/LICENSE" "$doc"
install -m0644 "$here/packaging/Inter-OFL.txt" "$doc/licenses/Inter-OFL.txt"
commit="$(git -C "$root" rev-parse HEAD 2>/dev/null || echo unknown)"
dirty="$(git -C "$root" diff --quiet HEAD -- "$here" 2>/dev/null && echo clean || echo modified)"
cat > "$doc/BUILDINFO" <<INFO
Product: Glyphix Desktop Companion Linux
Version: $version
Architecture: amd64 / linux-x64
Base source commit: $commit
Linux source tree: $dirty
SDK: $(dotnet --version)
Runtime: self-contained .NET 8 / Avalonia
INFO
# The .NET runtime and Avalonia use native distribution libraries; audio backend is
# explicitly pulseaudio-utils with the user's existing PulseAudio or PipeWire-Pulse.
cat > "$stage/DEBIAN/control" <<CONTROL
Package: $package
Version: $version
Architecture: amd64
Maintainer: Glyphix Project Contributors
Section: sound
Priority: optional
Installed-Size: $(du -sk "$stage/usr" | cut -f1)
Depends: libc6 (>= 2.34), libgcc-s1, libstdc++6, libgssapi-krb5-2, libicu76 | libicu74 | libicu72 | libicu70, libssl3t64 | libssl3, zlib1g, ca-certificates, tzdata, libfontconfig1, libfreetype6, libx11-6, libx11-xcb1, libxext6, libxcb1, libxcb-xkb1, libxkbcommon0, libxkbcommon-x11-0, libxrandr2, libxi6, libxcursor1, libxrender1, libsm6, libice6, libgl1, libdbus-1-3, fonts-dejavu-core, pulseaudio-utils
Homepage: https://github.com/oliver-lebaigue-bright-bench/glyphix
Description: Glyphix desktop companion for Linux
 Native Avalonia desktop studio for locally selected output-monitor visuals,
 optional OpenRGB hardware and explicitly activated private-LAN phone sync.
 The legacy UDP sync is not an authenticated or encrypted service.
CONTROL
if [[ -z "${SOURCE_DATE_EPOCH:-}" ]]; then
  export SOURCE_DATE_EPOCH="$(git -C "$root" log -1 --format=%ct 2>/dev/null || date +%s)"
fi
find "$stage" -exec touch -h -d "@$SOURCE_DATE_EPOCH" {} +
output="$dist/$package-v$version.deb"
dpkg-deb --root-owner-group -Zxz -z6 --build "$stage" "$output"
dpkg-deb --field "$output" Package Version Architecture
sha256sum "$output"
