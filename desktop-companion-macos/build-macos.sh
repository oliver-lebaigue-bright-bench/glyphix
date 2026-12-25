#!/usr/bin/env bash
set -euo pipefail

# Default to Apple Silicon (osx-arm64); pass "osx-x64" for Intel Macs.
RID="${1:-osx-arm64}"
APP_NAME="Glyphix Desktop Companion.app"
BUNDLE_DIR="dist/${RID}/${APP_NAME}"

echo "Building Glyphix Desktop Companion (macOS - ${RID})..."
dotnet publish GlyphixDesktopCompanion.MacOS.csproj \
    -c Release \
    -r "${RID}" \
    --self-contained true \
    -p:PublishSingleFile=true \
    -p:IncludeNativeLibrariesForSelfExtract=true \
    -o "dist/${RID}/publish"

rm -rf "${BUNDLE_DIR}"
mkdir -p "${BUNDLE_DIR}/Contents/MacOS" "${BUNDLE_DIR}/Contents/Resources"

cp Info.plist "${BUNDLE_DIR}/Contents/Info.plist"
cp "dist/${RID}/publish/GlyphixDesktopCompanion" "${BUNDLE_DIR}/Contents/MacOS/GlyphixDesktopCompanion"
for dylib in "dist/${RID}/publish/"*.dylib; do
    [ -f "$dylib" ] && cp "$dylib" "${BUNDLE_DIR}/Contents/MacOS/"
done
if [ -f "NativeAudio/glyphix_mac_audio_lib.swift" ] && command -v swiftc >/dev/null 2>&1; then
    SWIFT_ARCH=$([ "${RID}" = "osx-x64" ] && echo "x86_64" || echo "arm64")
    swiftc -O -emit-library -target "${SWIFT_ARCH}-apple-macosx14.2" \
        -Xlinker -install_name -Xlinker @rpath/libGlyphixMacAudio.dylib \
        -framework Foundation -framework CoreAudio \
        "NativeAudio/glyphix_mac_audio_lib.swift" \
        -o "${BUNDLE_DIR}/Contents/MacOS/libGlyphixMacAudio.dylib"
fi
if [[ "${GLYPHIX_ENABLE_PROJECTM:-1}" == 1 ]]; then
    PM_ARCH=$([ "${RID}" = "osx-x64" ] && echo "x86_64" || echo "arm64")
    bash ProjectM/build-preview.sh "$PM_ARCH" "${BUNDLE_DIR}/Contents/MacOS/projectm"
fi
chmod +x "${BUNDLE_DIR}/Contents/MacOS/GlyphixDesktopCompanion"
cp Assets/app_icon.png "${BUNDLE_DIR}/Contents/Resources/app_icon.png"
codesign --force --deep --sign - "${BUNDLE_DIR}" 2>/dev/null || true

echo ""
echo "App bundle created -> ${BUNDLE_DIR}"
echo "Launch with: open \"${BUNDLE_DIR}\""
