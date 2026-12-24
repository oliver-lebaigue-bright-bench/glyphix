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
