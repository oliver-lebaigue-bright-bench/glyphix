# Glyphix SDK v1

A portable, dependency-free Python 3.10+ SDK for local development tools: encode/decode **GXM1** eight-band visual envelopes and **GXT1** Studio `.glyphixshow` timelines, exchange immutable models, and inspect an offline preview. It implements the same fixed-size binary layouts as the Android and desktop code. The SDK also provides an explicitly paired, receive-only Live Mesh viewer. It does not listen on ports, discover devices, log in, capture media, publish anything, or activate lights.

## Try it

From the repository root, no internet or package install is required:

```sh
PYTHONDONTWRITEBYTECODE=1 PYTHONPATH=sdk python3 sdk/examples/visual_preview.py
PYTHONDONTWRITEBYTECODE=1 PYTHONPATH=sdk python3 -m unittest discover -s tests/sdk -v
```

For a local development environment with setuptools already installed: `python3 -m pip install --no-deps --no-build-isolation ./sdk`. The project is source-only; it is not published to PyPI.

## Version and permissions

`API_VERSION == 1`. Every operation requires an explicitly granted `Scope`, following a host's actual local-user consent. A default session allows nothing. Grant only the operations your tool needs, revoke a scope or close the session at any time, and avoid passing a live session to code you do not trust.

| Scope | Granted operation |
| --- | --- |
| `FRAME_CREATE` | `encode_frame(frame)`, `encode_frame_record(frame)` |
| `FRAME_READ` | `decode_frame(bytes)`, `decode_frame_record(bytes)` |
| `TIMELINE_CREATE` | `encode_timeline(timeline)` |
| `TIMELINE_READ` | `decode_timeline(bytes)` |
| `PREVIEW` | `preview(timeline, at_ms)` |
| `MESH_CONNECT` + `FRAME_READ` | `connect_mesh(private_code)` and the paired viewer methods |

The permission layer is deliberately cooperative inside a Python process, not an operating-system sandbox or an authentication mechanism. Do not execute arbitrary third-party scripts or assume the scope object isolates hostile code. Applications own the real consent UX and should sandbox untrusted plug-ins separately. Models themselves are pure data. Revocation applies to future calls, not bytes or values that were already returned.

## Use it

```python
from glyphix_sdk import LocalSession, Scope, SpectrumFrame

# After the user explicitly enables local frame creation:
with LocalSession(allow=(Scope.FRAME_CREATE,)) as sdk:
    envelope = SpectrumFrame(0, 100000, (0, .2, .3, .4, .5, .4, .2, 0))
    record = sdk.encode_frame_record(envelope)
```

A frame contains a nonnegative sequence, a sender-monotonic presentation time in microseconds, and exactly eight normalized visual levels. The record is one byte type (1), two bytes big-endian size (40), and the 40-byte envelope. The codec **does not authenticate** a sender. Do not send records over unsecured transport. A bare codec is suitable for local file exchange, host-side integrations and interoperability testing. For real Live Mesh viewing, use the scoped connection below.

A timeline contains up to 64 tracks with distinct ASCII zone names, up to 10,000 total keyframes, and a duration between 1 ms and 2 hours. The file cap is 160,000 bytes. Each intensity is a finite number in [0,1]. Interpolation matches the Studio implementation. Before a track's first keyframe and outside the timeline duration, preview returns zero. The values express visual requests, not commands. A consuming app must apply its independent display-safety guard before rendering, never treat an envelope as a direct instruction to drive a flashlight, LEDs, or other hardware. The example prints static numeric values only.

### Receive-only Live Mesh on your private LAN

From a trusted Glyphix host, explicitly create a single-use invitation. Pass that code privately to the viewer. Never place it in a command-line argument, source file, screenshot or log. The sample asks for it without echo using the standard library:

```sh
PYTHONDONTWRITEBYTECODE=1 PYTHONPATH=sdk python3 sdk/examples/live_mesh_viewer.py
```

The sample connects to exactly the numeric private IPv4 address in the code (RFC1918 or loopback, matching the Java protocol), requires the SHA-256 leaf certificate pin, and sends the token only **after** confirming the pin over TLS 1.2/1.3. Trust is the exact out-of-band DER leaf hash in the private code, not DNS/CA validation. The Python standard-library client does not separately validate certificate expiration dates, because it authenticates the explicitly pinned leaf instead; the host controls token expiry and one-time consumption. Do not accept invitations from a source you do not trust. No automatic discovery, retries, public IP/DNS, networking without consent, account connections, or token persistence.

Obtain informed consent in the host app before granting both MESH_CONNECT and FRAME_READ. `connect_mesh()` uses bounded blocking I/O; run on a worker thread. Use one LocalSession on that worker. `receive_next()` returns true for a fresh accepted record, false for STOP or rejected/stale sequence; `preview()` returns the latest due visual envelope, eight zeros after 250 ms stale or after disconnect. Poll preview regularly, including while no new frame arrives (e.g. a rendering consumer can separately schedule its display updates; do not retain the last nonzero result indefinitely). Any malformed record, failed clock calibration, pin mismatch, token rejection or transport error fails closed. Revoking either network scope or closing the LocalSession closes all registered viewers, including queued data. Explicitly close the viewer when done. A LocalSession is capped at eight viewers. The sample prints values and never controls a display or hardware. Reconnect requires a fresh host invitation.

### Wire interoperability

GXM1: big-endian, magic/version/band-count/reserved, two signed nonnegative 64-bit counters, then eight uint16 visual levels. SDK uses Java-compatible float32 rounding. GXT1: big-endian magic, signed 64-bit positive duration, unsigned 16-bit track count, then 1-byte ASCII zone length, zone bytes, 32-bit key count, and repeated signed 64-bit timestamp / IEEE float32 intensity pairs. Unknown/truncated/oversized/nonfinite data, duplicates and unexpected trailing content fail closed. No parsing evaluates content as code. No API accepts arbitrary streams or unbounded iterators.

`tests/sdk/run.sh` compiles the repository's existing Java implementations, compares both Java-produced fixtures byte-for-byte, runs permission/abuse tests, runs actual loopback TLS connections against the Java host (pin rejection, token rejection, timing, replay/stale reset, revocation and stop), and runs the static example. Set `JAVA_HOME` to an installed JDK (21 recommended) if needed. No audio, external network, or physical-device interaction is required; temporary test keys are disposed with the checkout-local test directory. Real cross-device LAN performance is not yet asserted.
