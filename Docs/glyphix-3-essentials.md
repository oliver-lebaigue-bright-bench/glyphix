# Glyphix 3 Essentials (development)

Glyphix 2 establishes the music, visualization and local companion architecture. Glyphix 3 extends it into a daily Android companion. The app is still called Glyphix. This is a separate development branch, not a released upgrade.

## First implementation
- Device is the default home tab. Audio, optional Music, Leaderboard and Settings remain available.
- Real Android battery level/charging/temperature/reported condition, current data-partition storage, available RAM, active display mode, network capability and security-patch date. Missing readings stay unavailable; model recognition is not proof of Glyph SDK control.
- Explicit settings shortcuts and an on-device setup checklist. A checklist tick records user review, not a claim that a setting has changed. Copy report only on request, with no unique identifiers, location or accounts.
- Manual static low-brightness colour and touch checks; these are spot checks, not hardware certification.
- A launcher-managed, 30-minute-or-slower battery widget, manually pinned with Android confirmation; timestamp shows last reported reading. No service is launched by the widget.
- A separate user-addable Quick Settings tile (Android 13+ system add prompt; manual edit on older versions), plus long-press launcher shortcuts into Device, Audio and Settings. These only navigate; they cannot start capture, change system settings, or bypass the existing terms gate.
- No new runtime permission, device admin, accessibility service, root, or simulated readings. The dashboard reads only while foreground and visible; the widget is independent and respects accepted terms.

## Validation and boundaries
The device-reading unit tests and entrypoint XML checks run in CI. The disposable minified integrated CI build tests first-run consent and shortcut navigation on an isolated offline AOSP emulator; launcher widget pinning, Quick Settings and actual Nothing hardware still need hands-on acceptance. Android limits how much third-party apps can control OS features. System settings open the actual settings pages; Glyphix does not silently change them or claim to be part of Nothing OS.
