# Glyphix Desktop Companion — Linux

Native **Material Design 3 Expressive** desktop studio for Linux built with **C# / .NET 8 + Avalonia UI**, **PipeWire-Pulse / PulseAudio** output-monitor capture, **X11/XWayland** mouse reactivity, and **OpenRGB SDK**.

## Features
- **3 Sync Modes**: `Phone → PC`, `PC → Phone`, and standalone **`Desktop Only`** (no phone required).
- **OpenRGB & Mice Studio**: Full support for RGB mice & mousemats with 6 lighting effects, live 60 FPS vector mouse preview, cursor velocity & click reactivity, global brightness, test flash, and per-device toggles.
- **Gated ARGB Fans Studio**: Clean empty state (`Scan Connected Items`) until ARGB fan headers are detected, then unlocks 6 radial effects, 9 color palettes, custom spectrum picker, and per-header config.
- **Material Design 3 Expressive UI**: Borderless tonal elevation ramps, authentic 52×32 M3 switches with checkmarks, expanding drawer pill indicators, connected button groups, expressive sliders, animated scalloped/clover shapes, and 460ms smooth animated theme switching across all 6 Glyphix Android themes (`Default`, `Nothing`, `Nothing Red`, `Glass`, `Monster Classic`, `Liquorice Black`).

## System Prerequisites
- **Audio loopback**: `pulseaudio-utils` (provides `pactl` and `parec`) with an existing PulseAudio or PipeWire-Pulse session and an available output monitor. There is deliberately no default microphone / unnamed PipeWire input fallback.
  - Debian / Ubuntu: `sudo apt install pulseaudio-utils`
  - Arch: `sudo pacman -S libpulse`
  - Fedora: `sudo dnf install pulseaudio-utils`
- **OpenRGB** (optional, for RGB hardware): Install OpenRGB (`openrgb` or Flatpak `org.openrgb.OpenRGB`) and enable the SDK Server on TCP port `6742`.

## Private legacy LAN sync

Phone-to-PC and PC-to-phone use the existing raw, unencrypted, unauthenticated UDP protocol.
Start only on a trusted LAN and with explicit permission for any audio being shared.
Numeric RFC1918 IPv4 or loopback only; the listener pins the first valid sender for the
session and accepts bounded, even-length PCM packets. Discovery and capture start only
when explicitly requested and stop with the session. This is not the Glyphix 2 Live Mesh
protocol. OpenRGB is optional and must be explicitly connected.

The Debian release ships with open Inter and system font fallback rather than bundled
NType/Rondana fonts whose redistribution permissions have not been established.

## Build & Run
```bash
# Development run
dotnet run --project GlyphixDesktopCompanion.Linux.csproj

# Self-contained single-file Linux binary (linux-x64 or linux-arm64)
chmod +x build-linux.sh
./build-linux.sh linux-x64
```

Settings are persisted to `$XDG_CONFIG_HOME/glyphix/desktop-companion-settings.json` (default `~/.config/glyphix/desktop-companion-settings.json`).

## Worlds · projectM preview (Glyphix 2)

The Linux companion includes an in-app, reduced-motion projectM preview, built from official checksum-pinned projectM 4.1.8 and SDL2 2.32.10 source releases. `bash build-linux.sh linux-x64` from this directory builds the bundled renderer by default on native x86-64 Linux. Use a matching architecture for `linux-arm64`. Install build prerequisites separately: CMake, C++17 toolchain, curl, tar, OpenGL/GLX and X11 development headers (`libgl-dev libglx-dev libx11-dev libxext-dev libxrandr-dev libxcursor-dev libxi-dev libxfixes-dev libxrender-dev libxinerama-dev libxxf86vm-dev`). No build script installs system packages. Set `GLYPHIX_ENABLE_PROJECTM=0` to omit the optional renderer; the Worlds dialog displays an unavailable message. A development Debian package can explicitly include it using `GLYPHIX_ENABLE_PROJECTM=1 bash build-deb.sh`; maintainers must update development versioning before any release. The native helper and its separate libraries/source archives must stay beside the companion in the `projectm` directory.

Open **Worlds · projectM** → **Render still** for the reduced-motion mode or **Start gentle live preview** only with an already active Desktop Only capture. No new capture, playback, network, external preset or lights are activated by this preview. It accepts one transient local PCM hop and renders a small dim bitmap at most twice per second. It clears and stops on focus loss, capture stop and window close. Flash/contrast precautions are not medical certification. A GL 3.3 core context is required and unsupported drivers fail closed. For reproducible no-capture QA run `xvfb-run -a python3 ../tests/projectm/native_protocol.py dist/linux-x64/projectm/glyphix-projectm-preview` and `xvfb-run -a dist/linux-x64/GlyphixDesktopCompanion --projectm-smoke-test`. The tests use zero and one synthetic non-musical impulse only. See the pinned build script and `projectm/notices` for required LGPL/SDL2 notices and complete corresponding sources. Native Linux graphics validation is separate from managed compilation.
