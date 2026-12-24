# Android TV Live Mesh viewer (development)

The existing TV menu now includes **Live Mesh → paired visual preview**, after the
existing TV spoken warning and terms. It opens a non-exported TV activity with
D-pad-accessible controls: enter a fresh private code from a trusted host on the
same LAN, select **Pair & view**, then **Disconnect** or **Back to TV menu**.
Back/escape also stops and exits, and media Stop/Pause disconnects. The code is
masked, excluded from autofill/saved-state and cleared when submitted or leaving
the activity. TV screenshots are disabled on this private-pairing screen.
Pairing does not reconnect automatically.

The TV consumes the same certificate-pinned, single-use, session-clock-calibrated
visual envelope as the phone viewer. The additional INTERNET permission supports
that explicit local TLS connection; the TV viewer does not scan for hosts, access
public servers or use a legacy raw-audio sender. Existing TV capture functionality
stays separate: entering the new preview stops any existing output and never
requests a microphone or playback capture session.

Still mode is the default. Optional gentle levels reuse the Worlds conservative
500-ms bounded geometry updates. They remain unavailable if the system has turned
animations off. Only eight small, dim, fixed-colour bars are drawn; no full-screen
brightness, flashing or physical lights are controlled. This is not medical safety
certification. Pausing, leaving or destroying the TV activity disconnects and
resets visual levels. A stalled stream also clears through the existing mesh
playback buffer. No automatic port discovery or pairing-code storage is introduced.

The independent TV Gradle project uses shared Java source directories rather than
copying a second mesh implementation. CI/build should compile the TV APK with its
usual isolated Android-36 SDK and AGP 8.13.2. Test using a fresh local invitation
from an explicitly started desktop or phone visual host; only synthetic test
levels are needed. Real TV pairing, UI focus, latency, and device-specific
behavior require physical-device acceptance before release.
