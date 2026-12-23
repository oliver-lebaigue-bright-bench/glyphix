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
chmod +x "${BUNDLE_DIR}/Contents/MacOS/GlyphixDesktopCompanion"
cp Assets/app_icon.png "${BUNDLE_DIR}/Contents/Resources/app_icon.png"
codesign --force --deep --sign - "${BUNDLE_DIR}" 2>/dev/null || true

echo ""
echo "App bundle created -> ${BUNDLE_DIR}"
echo "Launch with: open \"${BUNDLE_DIR}\""
