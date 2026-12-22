# Unified Native Music Integration (JusPlayer + SimpMusic Fallback)

Glyphix `1.0.0-rc.1` natively embeds **two full-featured open-source Android music engines** inside the single `com.glyphix.app` APK — zero WebViews, zero app switching, zero screen capture required for live audio visualization:

1. **Primary Engine — JusPlayer (`shubh72010/Greeny-Goblins`, ArchiveTune fork, GPL-3.0)**
   - YouTube Music streaming (dual-engine JusPlayer-Engine NewPipe + InnerTube), local device library, Subsonic server support, synced/word lyrics, Listen Together, podcasts, Last.fm, Discord RPC, equalizer, sleep timer, and offline downloads.
   - Direct zero-latency ExoPlayer PCM audio tee (`BngvTeeAudioProcessor` -> `JusPlayerHostBridge.pcmSink` -> `AudioCaptureService.submitIntegratedMusicPcm`) driving Nothing Glyphs, Haptics, Flashlight, FFT Spectrum, Overlay, Latency Compensation, and PC Streaming.
   - Direct track metadata & artwork sync driving Glyphix's Automatic Preset Engine and dynamic Music theme.

2. **Seamless Fallback / Switchable Engine — SimpMusic (`maxrave-dev/SimpMusic`, GPL-3.0)**
   - One-tap switch right inside the Music workspace (`JusPlayer` ⇄ `SimpMusic`), unified persistent Mini-Player quick-switch icon, or Settings -> Built-in Music Engine.
   - Automatic health monitoring (`JusPlayerHostBridge.playbackIssue`): if JusPlayer encounters playback or stream-extraction errors, Glyphix displays an inline recovery banner ("Use SimpMusic") with current-track query handoff, and optionally auto-fails over to SimpMusic on repeated errors.
   - Includes SimpMusic's full Compose UI, AutoEq 10-band EQ, 8D audio, SponsorBlock, Return YouTube Dislike, lyrics, downloads, widgets, Android Auto, and direct PCM visualizer tap.

## Build

Requirements: Git, Python 3.9+, JDK 21, Android SDK `platforms;android-37.0` and `build-tools;37.0.0`.

```sh
python3 simpmusic-integration/prepare.py
bash tests/simpmusic/run.sh
bash tests/startup/run.sh
bash .simpmusic-build/gradlew -p .simpmusic-build :glyphix:assembleDebug
```

The unified RC APK is produced at `app/build/outputs/apk/debug/app-debug.apk`.
Keep `keystore/debug.keystore` consistent and register its SHA-1/SHA-256 fingerprint in Firebase Console for `com.glyphix.app` (see `python3 tools/beta-signing-report.py`) to enable live Google Sign-In.
