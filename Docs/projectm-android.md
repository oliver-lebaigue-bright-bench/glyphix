# Optional projectM Android preview (Glyphix 2)
Worlds → Existing capture → Optional projectM selects a genuine native projectM 4.1.8
MilkDrop preset in an offscreen EGL/GLES3 context. It remains optional, separate
from the default procedural Worlds renderer, and falls back honestly when the
native library or graphics context is unavailable. The existing capture
must already be running. No PCM from the microphone/player is passed into projectM:
the native engine renders silence; normalized existing visual energy controls
only dim frame brightness. System reduced motion and the default still setting
draw one still frame; gentle mode is limited to 2 FPS, 256×144 pixels, RGB
channels at most 80/255 and a maximum 10-level change per channel per frame.
It only draws inside Worlds, never controls lights or becomes fullscreen.
Stopping, leaving, switching sources and backgrounding release EGL resources.
No TV or external display integration is claimed.

## Building the optional implementation
Install Android SDK CMake 3.22.1 and Android NDK r27d (27.3.13750724),
using your existing project build environment. Run
`scripts/prepare-projectm-android.sh /path/to/libprojectM-4.1.8.tar.gz`
(or omit the argument to retrieve the exact upstream release). The script
verifies the release SHA256 before extracting. Build with
`./gradlew :app:assembleDebug -PglyphixProjectMAndroid=true`.
The normal build remains independent of the NDK and doesn't download projectM.
The same option applies to the integrated SimpMusic Gradle variant.
The branch-specific QA workflow builds an unsigned debug APK with
`-PglyphixProjectMAndroidUnsignedQa=true`, checks each of the four ABI library
pairs, their ELF dependency and the bundled source/notices; it neither signs,
installs nor publishes that package.
The APK will include the pinned upstream source release and notices in
`assets/projectm/` along with the LGPL shared library and JNI wrapper.
The upstream archive is unmodified and stored as `libprojectM-4.1.8.tar.gz.bin`
so Gradle does not expand it. Remove the `.bin` suffix before extracting it.
Android library output name/version suffix
is normalized by the outer CMake project so APK packing and dynamic loading
use ordinary .so files.

## License and relinking
The original projectM library is LGPL-2.1-or-later. The MIT Glyphix JNI
wrapper and original preset dynamically link it. A recipient can modify
projectM's source, rebuild the shared library using the same API and ABI,
replace it and re-sign their own APK; no signature checks in this code forbid
such modification. Provide complete corresponding source, license/author
notices and this build script with any distributed native-enabled binary.
Android signing is still needed for installation and an independently signed
build cannot update a production-signed package. Do not distribute unsigned
or unverified artifacts as production releases.

## Verification
Before enabling in any published APK, build all intended ABIs, inspect the APK
for both native .so files and the LGPL source/notices; test no-library fallback
and an EGL/GLES3 supported device using silence only. Verify still mode,
gentle-motion bounds, background/resume, local-only selection, and no new
capture permission or physical light output. The Android native renderer is
not represented as tested on actual Android hardware until these checks pass.
