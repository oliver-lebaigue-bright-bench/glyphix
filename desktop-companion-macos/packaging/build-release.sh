#!/bin/bash
# Builds the genuine Apple Silicon macOS companion v1.0.0, ad-hoc signed.
# Usage: bash packaging/build-release.sh /absolute/path/to/empty/output
# Set NUGET_PACKAGES and DOTNET_ROOT to preinstalled SDK/cache on your work disk.
set -euo pipefail
src="$(cd "$(dirname "$0")/.." && pwd)"
repo="$(cd "$src/.." && pwd)"
output="${1:?Specify a new absolute output directory on your work disk}"
[[ "$output" == /* && ! -e "$output" ]] || { echo "Output must be an unused absolute directory"; exit 1; }
[[ "$(uname -s)" == Darwin && "$(uname -m)" == arm64 ]] || { echo "Apple Silicon macOS required"; exit 1; }
mkdir -p "$output"/{tmp,home,cache,dotnet-home,swift-cache,dmg-root}
export HOME="$output/home" TMPDIR="$output/tmp/" XDG_CACHE_HOME="$output/cache"
export DOTNET_CLI_HOME="$output/dotnet-home" DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_SKIP_FIRST_TIME_EXPERIENCE=1 DOTNET_GENERATE_ASPNET_CERTIFICATE=false DOTNET_NOLOGO=1
export NUGET_PACKAGES="${NUGET_PACKAGES:-$output/nuget}" CLANG_MODULE_CACHE_PATH="$output/swift-cache"
app="$output/dmg-root/Glyphix Desktop Companion.app"
mkdir -p "$app/Contents/"{MacOS,Resources/ThirdPartyNotices}
# Avoid build intermediates in the checkout (including output of offline tests).
mkdir "$output/source"
cp -R "$src" "$output/source/desktop-companion-macos"
mkdir -p "$output/source/tests"
cp -R "$repo/tests/desktop-macos-lan" "$output/source/tests/"
cp "$repo/LICENSE" "$output/source/LICENSE"
src="$output/source/desktop-companion-macos"
repo="$output/source"
dotnet run --project "$repo/tests/desktop-macos-lan/LocalPcmTests.csproj" -p:UseSharedCompilation=false
dotnet restore "$src/GlyphixDesktopCompanion.MacOS.csproj" -r osx-arm64 -p:NuGetAudit=false
dotnet publish "$src/GlyphixDesktopCompanion.MacOS.csproj" -c Release -r osx-arm64 --self-contained true --no-restore -p:PublishSingleFile=false -p:Version=1.0.0 -p:AssemblyVersion=1.0.0.0 -p:FileVersion=1.0.0.0 -p:UseSharedCompilation=false -m:2 -o "$app/Contents/MacOS"
SDK="$(xcrun --show-sdk-path)"
swiftc -O -emit-library -target arm64-apple-macosx14.2 -sdk "$SDK" -module-cache-path "$output/swift-cache" -Xlinker -install_name -Xlinker @rpath/libGlyphixMacAudio.dylib -framework Foundation -framework CoreAudio "$src/NativeAudio/glyphix_mac_audio_lib.swift" -o "$app/Contents/MacOS/libGlyphixMacAudio.dylib"
swiftc -O -target arm64-apple-macosx14.2 -sdk "$SDK" -module-cache-path "$output/swift-cache" -framework Foundation -framework CoreAudio "$src/NativeAudio/glyphix_mac_audio.swift" -o "$app/Contents/MacOS/glyphix-mac-audio"
cp "$src/Info.plist" "$app/Contents/"
cp "$src/Assets/app_icon.png" "$app/Contents/Resources/"
cp "$repo/LICENSE" "$app/Contents/Resources/GLYPHIX-LICENSE.txt"
mkdir "$output/Glyphix.iconset"
for n in 16 32 128 256 512; do
  sips -z "$n" "$n" "$src/Assets/app_icon.png" --out "$output/Glyphix.iconset/icon_${n}x${n}.png" >/dev/null
  sips -z "$((n*2))" "$((n*2))" "$src/Assets/app_icon.png" --out "$output/Glyphix.iconset/icon_${n}x${n}@2x.png" >/dev/null
done
iconutil -c icns "$output/Glyphix.iconset" -o "$app/Contents/Resources/Glyphix.icns"
notices="$app/Contents/Resources/ThirdPartyNotices"
cp "$src/packaging/Inter-OFL.txt" "$notices/"
python3 - "$app" "$NUGET_PACKAGES" "$notices" <<'PY'
import json,shutil,sys,xml.etree.ElementTree as ET
from pathlib import Path
app,cache,notices=map(Path,sys.argv[1:])
manifest=json.loads((app/'Contents/MacOS/GlyphixDesktopCompanion.deps.json').read_text())
lines=[]
for name,metadata in sorted(manifest['libraries'].items()):
    if metadata.get('type')!='package': continue
    package,version=name.split('/',1)
    directory=cache/package.lower()/version
    line=name
    for nspec in directory.glob('*.nuspec'):
        root=ET.parse(nspec).getroot()
        for elt in root.iter():
            if elt.tag.split('}')[-1] in ('license','licenseUrl') and elt.text:
                line+=' | '+elt.text
    for file in directory.iterdir() if directory.exists() else []:
        if file.is_file() and ('license' in file.name.lower() or 'notice' in file.name.lower()):
            shutil.copyfile(file,notices/(package+'-'+version+'-'+file.name))
    lines.append(line)
(notices/'packages.txt').write_text('\n'.join(lines)+'\n')
PY
# Avoid leaking restricted/unverified fonts in the built Avalonia asset assembly.
if strings "$app/Contents/MacOS/GlyphixDesktopCompanion.dll" | grep -Ei 'Assets/Fonts/.*(ntype|rondana)'; then echo "Unlicensed font asset found"; exit 1; fi
codesign --force --deep --sign - --timestamp=none "$app"
codesign --verify --deep --strict "$app"
plutil -lint "$app/Contents/Info.plist"
"$app/Contents/MacOS/GlyphixDesktopCompanion" --smoke-test | tee "$output/smoke.log"
grep -q GLYPHIX_MACOS_SMOKE_OK "$output/smoke.log"
cp "$src/packaging/INSTALL.txt" "$output/dmg-root/"
ln -s /Applications "$output/dmg-root/Applications"
dmg="$output/glyphix-dc-macos-v1.0.0.dmg"
hdiutil create -volname 'Glyphix Desktop Companion 1.0.0' -srcfolder "$output/dmg-root" -format UDZO "$dmg"
hdiutil verify "$dmg"
mkdir "$output/dmg-mount"
hdiutil attach -nobrowse -readonly -mountpoint "$output/dmg-mount" "$dmg"
trap 'hdiutil detach "$output/dmg-mount" >/dev/null 2>&1 || :' EXIT
mounted="$output/dmg-mount/Glyphix Desktop Companion.app"
test "$(/usr/libexec/PlistBuddy -c 'Print CFBundleShortVersionString' "$mounted/Contents/Info.plist")" == 1.0.0
codesign --verify --deep --strict "$mounted"
hdiutil detach "$output/dmg-mount"
trap - EXIT
shasum -a 256 "$dmg"
