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
