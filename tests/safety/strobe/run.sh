#!/usr/bin/env bash
# Compile the production renderer/model against test-only Android/FFT shims.
# The FFT shim throws if invoked; no audio or hardware is exercised.
set -euo pipefail
cd "$(dirname "$0")/../../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/src/android/os" "$out/src/android/util" "$out/src/org/jtransforms/fft" "$out/classes"
cat > "$out/src/android/os/Build.java" <<'JAVA'
package android.os;
public final class Build {
 public static String MODEL="", DEVICE="", PRODUCT="";
 public static final class VERSION { public static int SDK_INT=35; }
}
JAVA
cat > "$out/src/android/os/SystemClock.java" <<'JAVA'
package android.os;
public final class SystemClock { public static long elapsedRealtime(){return 0;} }
JAVA
cat > "$out/src/android/util/Log.java" <<'JAVA'
package android.util;
public final class Log {
 public static int e(String tag,String message){throw new AssertionError(tag+": "+message);}
 public static int e(String tag,String message,Throwable cause){throw new AssertionError(tag+": "+message,cause);}
}
JAVA
cat > "$out/src/org/jtransforms/fft/DoubleFFT_1D.java" <<'JAVA'
package org.jtransforms.fft;
public final class DoubleFFT_1D {
 public DoubleFFT_1D(long size){throw new AssertionError("Unexpected audio processing");}
 public void realForwardFull(double[] a){throw new AssertionError("Unexpected audio processing");}
}
JAVA
java_bin=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
"$java_bin" com.sun.tools.javac.Main -d "$out/classes" \
 "$out/src/android/os/Build.java" "$out/src/android/os/SystemClock.java" "$out/src/android/util/Log.java" "$out/src/org/jtransforms/fft/DoubleFFT_1D.java" \
 app/src/main/java/com/glyphix/app/model/DeviceProfile.java app/src/main/java/com/glyphix/app/logic/AudioProcessor.java app/src/main/java/com/glyphix/app/logic/GlyphRenderer.java \
 tests/safety/strobe/StrobeDisabledTest.java tests/safety/strobe/BarMappingTest.java
"$java_bin" -cp "$out/classes" StrobeDisabledTest
"$java_bin" -cp "$out/classes" com.glyphix.app.logic.BarMappingTest
python3 - <<'PY'
from pathlib import Path
root=Path('app/src/main/java/com/glyphix/app')
render=(root/'logic/GlyphRenderer.java').read_text()
assert 'mStrobeEnabled' not in render and 'nowMs / 10' not in render
vm=(root/'ui/MainViewModel.kt').read_text()
assert 'getBoolean("strobe_enabled"' not in vm and 'putBoolean("strobe_enabled"' not in vm
assert '_strobeEnabled.value = enabled' not in vm
assert 'setStrobeEnabled(false)' in vm
service=(root/'service/AudioCaptureService.java').read_text()
assert 'mGlyphRenderer.setStrobeEnabled(enabled)' not in service
assert 'mGlyphRenderer.setStrobeEnabled(false)' in service
ui=(root/'ui/PrimaryScreens/SettingsScreen.kt').read_text()
assert 'onStrobeEnabledChanged(it)' not in ui and 'Rapid alternation is disabled' in ui
print("Strobe UI, persistence and service source gates passed")
PY
