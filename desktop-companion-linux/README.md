# Glyphix Desktop Companion — Linux

Native **Material Design 3 Expressive** desktop studio for Linux built with **C# / .NET 8 + Avalonia UI**, **PipeWire / PulseAudio** system loopback capture, **X11/XWayland** mouse reactivity, and **OpenRGB SDK**.

## Features
- **3 Sync Modes**: `Phone → PC`, `PC → Phone`, and standalone **`Desktop Only`** (no phone required).
- **OpenRGB & Mice Studio**: Full support for RGB mice & mousemats with 6 lighting effects, live 60 FPS vector mouse preview, cursor velocity & click reactivity, global brightness, test flash, and per-device toggles.
- **Gated ARGB Fans Studio**: Clean empty state (`Scan Connected Items`) until ARGB fan headers are detected, then unlocks 6 radial effects, 9 color palettes, custom spectrum picker, and per-header config.
- **Material Design 3 Expressive UI**: Borderless tonal elevation ramps, authentic 52×32 M3 switches with checkmarks, expanding drawer pill indicators, connected button groups, expressive sliders, animated scalloped/clover shapes, and 460ms smooth animated theme switching across all 6 Glyphix Android themes (`Default`, `Nothing`, `Nothing Red`, `Glass`, `Monster Classic`, `Liquorice Black`).

## System Prerequisites
- **Audio loopback**: `pipewire-pulse` or `pulseaudio-utils` (provides `pactl` & `parec`, or PipeWire `pw-record`).
  - Debian / Ubuntu: `sudo apt install pulseaudio-utils` (or `pipewire-pulse`)
  - Arch: `sudo pacman -S pipewire-pulse` (or `libpulse`)
  - Fedora: `sudo dnf install pulseaudio-utils`
- **OpenRGB** (optional, for RGB hardware): Install OpenRGB (`openrgb` or Flatpak `org.openrgb.OpenRGB`) and enable the SDK Server on TCP port `6742`.

## Build & Run
```bash
# Development run
dotnet run --project GlyphixDesktopCompanion.Linux.csproj

# Self-contained single-file Linux binary (linux-x64 or linux-arm64)
chmod +x build-linux.sh
./build-linux.sh linux-x64
```

Settings are persisted to `$XDG_CONFIG_HOME/glyphix/desktop-companion-settings.json` (default `~/.config/glyphix/desktop-companion-settings.json`).
