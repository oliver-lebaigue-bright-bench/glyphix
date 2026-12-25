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

## Worlds · projectM preview (Glyphix 2)

The macOS companion now includes an optional, in-app MilkDrop-style visualizer using **official projectM 4.1.8**. Open the **Worlds · projectM** button, then choose **Render still** for the default reduced-motion mode or **Start gentle live preview** after explicitly starting Desktop Only capture. Stopping capture, stopping the preview, losing focus or closing the window ends the live renderer and discards the latest local audio hop. The renderer does not start a capture, stream audio, play audio, connect to network devices or activate lights. Its isolated native process receives a bounded, transient local PCM hop and returns a dim 320×180 bitmap at most twice per second. It loads only an original Glyphix preset; no external preset packs or media are fetched. Visual precautions do not guarantee photosensitive safety.

`build-macos.sh osx-arm64` (or `osx-x64`) builds this feature by default using CMake and the installed Xcode command line tools. The bundled projectM/SDL2 libraries are built dynamically from SHA-256-pinned official source releases, with separate notices and complete corresponding source archives. All downloads and intermediates are contained in the checkout's ignored `.artifacts/projectm-build` directory (override via `GLYPHIX_PROJECTM_BUILD_DIR`). Set `GLYPHIX_ENABLE_PROJECTM=0` for an explicitly reduced package; its Worlds dialog accurately reports missing support. No system libraries are installed. For a produced bundle, run its `Contents/MacOS/GlyphixDesktopCompanion --projectm-smoke-test` executable to exercise the real native renderer and managed image decoder with silence and check PCM opt-in/stop behavior. The smoke does not open a window or start hardware or capture.

This integration is implemented and tested on Apple Silicon macOS. Intel macOS uses the same architecture-selecting build script and remains unverified. Windows, Linux, Android and TV keep their existing visual paths; equivalent native projectM integration there is future work, not claimed parity. See `ProjectM/THIRD-PARTY-NOTICES.txt` for LGPL and SDL2 terms; projectM remains replaceable as a dynamically linked library, separate from the MIT Glyphix adapter.
