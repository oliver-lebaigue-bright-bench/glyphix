# Glyphix Desktop Companion — macOS

Native **Material Design 3 Expressive** desktop studio for macOS (Apple Silicon & Intel) built with **C# / .NET 8 + Avalonia UI**, **AVFoundation / BlackHole** loopback audio capture, **CoreGraphics** cursor reactivity, and **OpenRGB SDK**.

## Features
- **macOS-Native Window Chrome**: Seamless extended client area with native macOS traffic lights integrated into the M3 Navigation Drawer (`Cmd+1/2/3/4` tab shortcuts).
- **3 Sync Modes**: `Phone → Mac`, `Mac → Phone`, and standalone **`Desktop Only`** (no phone required).
- **OpenRGB & Mice Studio**: Full support for RGB mice & mousemats with 6 lighting effects, live 60 FPS vector mouse preview, CoreGraphics cursor velocity & click reactivity, global brightness, test flash, and per-device toggles.
- **Gated ARGB Fans Studio**: Clean empty state (`Scan Connected Items`) until ARGB fan headers are detected.
- **Material Design 3 Expressive UI**: Borderless tonal elevation ramps, authentic 52×32 M3 switches with checkmarks, expanding drawer pill indicators, connected button groups, expressive sliders, animated scalloped/clover shapes, and 460ms smooth animated theme switching across all 6 Glyphix Android themes.

## System Prerequisites
- **System Audio Loopback**: Install [BlackHole 2ch](https://existential.audio/blackhole/) + `ffmpeg` via Homebrew:
  ```bash
  brew install blackhole-2ch ffmpeg
  ```
  Then create a Multi-Output Device in **Audio MIDI Setup** combining your speakers/headphones and **BlackHole 2ch**, and select **BlackHole 2ch** in Glyphix's Audio Source dropdown.
- **OpenRGB** (optional, for RGB hardware): Install OpenRGB (`brew install --cask openrgb` or from openrgb.org) and enable the SDK Server on TCP port `6742`.

## Build & Package `.app` Bundle
```bash
# Development run
dotnet run --project GlyphixDesktopCompanion.MacOS.csproj

# Build self-contained macOS .app bundle (Apple Silicon: osx-arm64, Intel: osx-x64)
chmod +x build-macos.sh
./build-macos.sh osx-arm64
```

Settings are persisted to `~/Library/Application Support/Glyphix/desktop-companion-settings.json`.
