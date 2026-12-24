# Glyphix Live Mesh — envelope protocol v1 (development)

**Status:** offline codec and timing/queue core tested; networking, pairing, platform integration and physical-device validation are not complete. Do not send this format over unauthenticated UDP. Existing desktop streaming is a separate legacy feature.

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
