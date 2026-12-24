# Glyphix 1.0.0 multi-platform build and acceptance

The mobile release is the primary application. Release asset names are fixed:

| Asset | Platform | Current verification |
| --- | --- | --- |
| `glyphix-mobile-v1.0.0.apk` | Android 8+, four ABIs | Unified debug, static readiness and production-style minified QA passed; official production signing and supported physical-device acceptance outstanding. |
| `glyphix-tv-v1.0.0.apk` | Android TV, API 26+ | Release compile/lint and audio/flash-limiter checks passed; TV instrumentation compiled. Official signer and physical-TV navigation/playback acceptance outstanding. |
| `glyphix-dc-windows-v1.0.0.exe` | Windows x64, self-contained .NET 8 | Cross-published PE verified; 28 synthetic transport/DSP checks. Native Windows startup and publisher signing outstanding. |
| `glyphix-dc-macos-v1.0.0.dmg` | Apple Silicon, macOS 14.2+ | Real isolated Avalonia startup, 40 synthetic local transport checks, mounted DMG integrity and ad-hoc signature verified. Not Developer ID signed/notarized. |
| `glyphix-dc-linux-v1.0.0.deb` | Debian/Ubuntu amd64, self-contained .NET 8 | DEB extraction, version metadata and 45 local transport/monitor checks passed; native GUI acceptance pending hosted CI. |

## Reproducible build entry points

- Mobile: `bash scripts/build-christmas-release.sh` (authorized publisher's production signing identity; no secrets shared).
- TV: `bash scripts/build-tv-release.sh` (authorized publisher's TV signing identity and independently confirmed certificate fingerprint; see `tvApp/README.md`).
- Windows: `desktop-companion-windows/build-release.ps1`; see `tests/desktop-windows` and Windows hosted QA workflow.
- macOS: `desktop-companion-macos/packaging/build-release.sh`; see accompanying build/verification documentation and `tests/desktop-macos-lan`.
- Linux: `bash desktop-companion-linux/build-deb.sh`; see `tests/desktop-linux-network` and Linux hosted native QA workflow.

## Checksums for private desktop test artifacts, not signatures or public-release certification

```
6ca51cf7126b344aa99b30439817588bd5ec7de401c2915650541d87cef1aaac  glyphix-dc-windows-v1.0.0.exe
89bda947b1e8b99667876a5e1cf52c86b52f75a4264b2a490d04b2ca0a62987d  glyphix-dc-macos-v1.0.0.dmg
7fcf6ee5cc8be7970a788f40e51956e52a85e51fa972095c7cfd9cfe9c805369  glyphix-dc-linux-v1.0.0.deb
```

These are the actual independently built artifacts, from the tested platform source changes. The final GitHub release must record actual uploaded hashes (including Android signing) and platform limits. Do not silently substitute RC/debug/QA/unsigned Android artifacts. Hosted smoke tests use disposable environments and no real music, capture, RGB or LED hardware; they cannot establish physical-device compatibility or actual provider sign-in. Test stop controls, hardware compatibility and authorized test-account sign-in before claiming full acceptance.

The legacy desktop transport is private-LAN only, bounded and first-peer pinned, but remains unencrypted and unauthenticated. Use only a trusted network and explicit initiation; first-peer pinning is not authentication. Desktop system-font fallbacks avoid distributing proprietary font files as part of these packages. The team reports permission to distribute the original mobile typefaces; retain actual records of the rights and their scope, including source distribution as applicable.
