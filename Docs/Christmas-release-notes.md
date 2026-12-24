# Glyphix 1.0.0 — Christmas release (draft)

Glyphix brings your music and visual experience together. The first major release includes configurable, real-time visual effects, independent Glyph zone mapping on supported Nothing devices, an on-screen visualizer and optional haptic and flashlight effects. The desktop companions make compatible PC setups part of the experience.

## What's included

- Fine-grained frequency mapping and adjustable visualizer settings.
- Device-specific Glyph profiles and a screen-based fallback where supported.
- Configurable audio sources, presets, latency controls and visual overlays.
- Access to the integrated music experience; music-service sessions are separate from Glyphix's verified account.
- Community, profile and update improvements.
- Safer flashlight controls, requiring explicit consent, with conservative brightness and change limits.
- Desktop companion source for Windows, macOS and Linux, and separate Android TV development support.

## Installation

Download the official phone APK attached to this release, check the published SHA-256, and install it through Android's package installer. Existing installations must have an appropriate matching signing identity to upgrade. Android 8 (API 26) is the phone app's minimum; device-specific effects depend on hardware and permission support.

Flashlight and light effects may be uncomfortable or unsuitable for people sensitive to flashing lights. Enable them only if appropriate, avoid directing bright lights toward people, and stop if uncomfortable.

Thanks to everyone who tested, contributed and helped shape Glyphix.

## Maintainer-only publication checklist (remove this section from public notes)

- Verify exact source commit, versionName 1.0.0, versionCode and package `com.glyphix.app` on the **production-signed** unified APK.
- Verify signature, signer continuity or supported migration, SHA-256 and archive integrity. Publish final checksum and corresponding source.
- Run the full unified build and device checks, including sign-in, install/upgrade, capture/stop and supported Glyph hardware. No claim of physical verification until performed.
- Resolve the bundled licence conflict and distribution/attribution obligations documented in `Christmas-release-licensing.md`.
- Rotate the previously exposed shared AI credential at the service owner before enabling that integration.
- Do not attach the existing debug-signed RC or the separate Glyphix 2 dev APK as the stable build.
