"""Offline source-bound guard checks (not a device lifecycle test)."""
from pathlib import Path
import xml.etree.ElementTree as ET

base = Path("app/src/main/java/com/glyphix/app")
activity = (base / "ui/MainActivity.kt").read_text()
normal = activity[activity.index("override fun onCreate(savedInstanceState: Bundle?)"):]
assert normal.index("if (!TermsStore.hasAccepted(this))") < normal.index("FirebaseDatabase.getInstance()")
assert normal.index("if (!TermsStore.hasAccepted(this))") < normal.index("MusicIntegration.feature?.attach")
assert normal.index("if (!TermsStore.hasAccepted(this))") < normal.index("bindService(")
assert "setIntent(Intent(this, MainActivity::class.java))" in normal
assert "TermsStore.accept(this, terms, warning)" in normal
assert "finishAndRemoveTask()" in normal
assert "onAccept: (Boolean, Boolean) -> Boolean" in (base / "ui/SecondaryScreens/TermsScreen.kt").read_text()

terms = (base / "logic/terms/TermsStore.java").read_text()
assert "getNoBackupFilesDir()" in terms
assert "AtomicFile" in terms
assert "input.read() == -1" in terms

capture = (base / "service/AudioCaptureService.java").read_text()
start = capture[capture.index("public int onStartCommand("):]
assert start.index("TermsStore.hasAccepted") < start.index("startForeground(")
setup = capture[capture.index("public void onCreate()"):capture.index("public IBinder onBind")]
assert setup.index("TermsStore.hasAccepted") < setup.index("mSmartSource = new")
trampoline = (base / "util/PermissionTrampolineActivity.kt").read_text()
assert "TermsStore.hasAccepted(this) && result.resultCode" in trampoline
assert trampoline.index("if (!TermsStore.hasAccepted(this))") < trampoline.index("val analytics =")
assert "TermsStore.hasAccepted" in (base / "service/HapticsTileService.java").read_text()

music = Path("simpmusic-integration/src/main/kotlin/com/glyphix/app/music/GlyphixMusicApplication.kt").read_text()
assert music.index("if (musicInitialized || !TermsStore.hasAccepted(this)) return") < music.index("JusPlayerApp.attachAndInitialize")
manifest = ET.parse("simpmusic-integration/src/main/AndroidManifest.xml")
ns = "{http://schemas.android.com/apk/res/android}"
gated = {element.get(ns + "name") for element in manifest.getroot().find("application")
         if element.get(ns + "enabled") == "false"}
for expected in ("moe.rukamori.archivetune.playback.MusicService", "com.maxrave.media3.service.SimpleMediaService",
                 "com.maxrave.media3.carapp.SimpMusicCarAppService", "androidx.media3.session.MediaButtonReceiver"):
    assert expected in gated, expected
    assert expected in music, expected
ET.parse("app/src/main/res/values/terms_strings.xml")
print("Terms entry-point/source checks passed (Android runtime testing still required)")
