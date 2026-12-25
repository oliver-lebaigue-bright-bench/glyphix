# Glyphix 2 — major free upgrade

Glyphix remains the installed product name and package identity. Glyphix 2 is the upgrade campaign, not an app rename. Release version 2.0.0 only after acceptance. Development is isolated from the Christmas release.

## Milestones

- **Foundation:** proper APK selection/updates, account and credential separation, consistent conservative visual safety, default-branch CI and physical-device regression checks.
- **Live Mesh:** opt-in local pairing, authenticated and encrypted sessions, monotonic timestamped spectrum envelopes (never send raw microphone or music recordings), bounded clock synchronization, stale-frame reset, reconnect, explicit stop.
- **Studio:** versioned timeline with channel/keyframe editing, validated and bounded import/export, isolated safe preview, undo, sharing with author attribution and moderation.
- **Worlds:** procedural audio-reactive visuals, spatial stereo analysis, configurable reduced motion and a safe multi-device show mode.
- **SDK:** documented versioned local APIs, permission model, sample non-audio test data, compatibility and abuse tests.

## Acceptance gates

Each feature must build and have automated tests, then be tested on supported Android and Nothing hardware; non-Nothing fallback, Android TV, Windows and macOS must pass their respective checks before advertising parity. Keep pairing local and opt-in. No visual effect can override safety limits. Keep user-owned audio local and respect recording/playback rights. No public release or live backend change from this branch without maintainer review. AI-assisted contributions should be disclosed and reviewed; group meaningful changes with their tests rather than padding commit counts.

## Stable base integration (25 December 2026)

- Inherit the released v1.0.0 source and the actual post-consent JSON/R8 crash repair. Upgrade development code to 13 (phone), stable acceptance code to 14, and TV development code to 3, preserving package identities.
- Minified unified builds must pass the APK manifest, ABI, notices, signature and Android platform JSON verification plus clean first-launch/consent/relaunch smoke on an isolated emulator. Disposable CI signatures remain ineligible for distribution.
- No v2 release is published by this workflow; physical Nothing, TV, and real paired-device acceptance remain mandatory.
