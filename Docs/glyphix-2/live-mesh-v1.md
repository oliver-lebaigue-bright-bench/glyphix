# Glyphix Live Mesh — envelope protocol v1 (development)

**Status:** authenticated multi-viewer TLS transport, pairing, clock calibration, playback buffer and asynchronous viewer controller are tested over loopback. A terminal preview host/viewer, Android screen-only preview, and Windows/macOS/Linux desktop host controls exist. Physical-device LAN pairing, native capture at runtime, TV and hardware output remain unverified. Do not send this format over unauthenticated UDP. Existing desktop streaming is a separate legacy feature.

## Transport boundary

Pair a device explicitly, present peer identity, authenticate and encrypt the session using a maintained platform crypto stack. All frames belong to that session, and resetting or losing it clears clock samples, pending frames and preview output. No mic samples, media recordings, account IDs, device contacts or cloud identifiers are included. Keep data local with an obvious disconnect and no automatic enrollment.

## GXM1 (40 bytes, network byte order)

| Offset | Width | Meaning |
|---:|---:|---|
| 0 | 4 | ASCII `GXM1` |
| 4 | 1 | Protocol version 1 |
| 5 | 1 | Band count 8 |
| 6 | 2 | Reserved; zero |
| 8 | 8 | Nonnegative session-local sequence |
| 16 | 8 | Nonnegative source monotonic presentation time (microseconds) |
| 24 | 16 | Eight normalized visual band levels, unsigned 16-bit each |

Quantize round-to-nearest into 0–65535, decode by dividing by 65535. Reject other lengths, unknown headers, malformed values or reset/out-of-order sequence within the same session. No frame is an instruction to switch a real light; the downstream device preview and safety policy control all output. Map device-specific zones separately.

Clock offset uses four monotonic timestamps from paired peers, ignores invalid/excessive round trips, and estimates median offset of low-latency samples after at least three. Frames are placed on a bounded schedule; late/too-far-ahead data and replay are rejected. On stale/no stream, preview is zero. Actual latency, jitter and disconnect behavior must be measured on each target platform. Never portray precautionary limits as a guarantee against photosensitive reactions.

## Cross-platform fixture

Sequence 12 and presentation time 34,000; bands `[0,0.1,0.2,0.3,0.4,0.5,0.75,1]`. Use `tests/mesh/SpectrumFrameTest.java` for canonical round-trip validation. All receiver implementations must match bytes and reject invalid headers. No music required to test the protocol.

## Paired development preview

Use JDK 21, Bash and OpenSSL. Run from the repository. Start the host only when you intend to pair; use a numeric private LAN address you own, not a public address. Default is loopback-only.

```
bash tools/mesh-preview.sh host 127.0.0.1 0 15 2
```

For each of the two private invitations, in a separate terminal on that machine run `bash tools/mesh-preview.sh viewer` and privately paste the code displayed by the host. For a real phone on the same trusted local network, explicitly choose the computer's private LAN IPv4 for the host, then use Settings → Live Mesh → Open preview → Pair & connect in the development Android build. Do not publish, screenshot or post the pairing code. It expires in five minutes and is single-use. The temporary host certificate is trusted only if its SHA-256 pin matches the invitation. The host issues a fresh private code for each explicit peer (up to eight), serves current peers while pairing, and broadcasts a common presentation deadline. The pairing window is bounded to five minutes, followed by the selected preview duration; nothing records, streams or plays music and no physical lights are activated.

Authenticated stream records consist of a one-byte type, two-byte unsigned big-endian payload length and the exact fixed-size payload: FRAME (1, 40), PING (2, 8), PONG (3, 24), STOP (4, 0), READY (5, 0). PING carries the viewer's monotonic microseconds; PONG echoes it and adds peer receive/send times. Require at least three valid timing samples before READY. An unknown record, invalid length or failed transport closes the connection; the viewer clears its queue and output. Preview drops stale frames and never invokes hardware. Two separately paired loopback viewers pass integration tests; do not claim physical-device synchronization or production security until platform integration and security review are complete.

## Native desktop companion

With a local capture already selected, choose **Desktop Only** then start capture. Open **Live Mesh**, select the private LAN IPv4 address, and create a private invitation. Copy it to the Android development preview. Each new viewer requires a separate private, single-use invitation. The dialog displays paired viewer count, forgets expired/used codes, and closing it stops sharing. Stopping capture or leaving Desktop Only stops the host. This path sends visual envelopes only; it does not turn on the legacy raw-audio sender or any remote hardware.

Run the native TLS loopback tests using the .NET 8 SDK: `dotnet run --project tests/mesh-native/MeshNativeTests.csproj -c Release`. CI additionally compares a canonical JVM-generated frame and builds each native desktop companion. These checks do not capture music or enable physical output.

## Phone host

Settings → Host Live Mesh starts an explicit local server with a temporary AndroidKeyStore identity. Select a private Wi-Fi address and either the built-in static visual test pattern or the existing capture's visual levels. It never initiates capture. Existing capture stopping, closing the host, leaving Settings or the app entering the background closes the host. Pair a viewer with a privately copied one-use code. The key is deleted when the host stops; the Android OS keeps key material non-exportable. No physical lights are activated by Live Mesh. Physical handset/TV interoperability still requires on-device testing.
