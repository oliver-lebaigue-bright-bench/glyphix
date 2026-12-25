#!/usr/bin/env bash
set -euo pipefail

RID="${1:-linux-x64}"
OUT_DIR="dist/${RID}"

echo "Building Glyphix Desktop Companion (Linux - ${RID})..."
dotnet publish GlyphixDesktopCompanion.Linux.csproj \
    -c Release \
    -r "${RID}" \
    --self-contained true \
    -p:PublishSingleFile=true \
    -p:IncludeNativeLibrariesForSelfExtract=true \
    -o "${OUT_DIR}"

if [[ "${GLYPHIX_ENABLE_PROJECTM:-1}" == 1 ]]; then
    case "${RID}:$(uname -m)" in linux-x64:x86_64|linux-arm64:aarch64) ;; *) echo 'Build projectM on a matching native architecture or use GLYPHIX_ENABLE_PROJECTM=0' >&2; exit 1;; esac
    bash ../desktop-companion-shared/ProjectM/build-linux.sh "${OUT_DIR}/projectm"
fi

cp glyphix-companion.desktop "${OUT_DIR}/"
cp Assets/app_icon.png "${OUT_DIR}/glyphix-companion.png"

echo ""
echo "Build complete -> ${OUT_DIR}/GlyphixDesktopCompanion"
echo "To install a desktop launcher locally:"
echo "  mkdir -p ~/.local/share/applications ~/.local/share/icons/hicolor/256x256/apps"
echo "  cp ${OUT_DIR}/glyphix-companion.png ~/.local/share/icons/hicolor/256x256/apps/glyphix-companion.png"
echo "  sed \"s|Exec=GlyphixDesktopCompanion|Exec=$(pwd)/${OUT_DIR}/GlyphixDesktopCompanion|g\" glyphix-companion.desktop > ~/.local/share/applications/glyphix-companion.desktop"
