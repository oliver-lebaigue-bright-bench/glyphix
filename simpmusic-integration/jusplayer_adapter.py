# SPDX-License-Identifier: GPL-3.0-only
"""Adapt pinned JusPlayer (shubh72010/Greeny-Goblins) sources into library modules for Glyphix."""
from pathlib import Path
import re
import shutil
import xml.etree.ElementTree as ET


JUSPLAYER_SUBMODULES = [
    ("jusplayer-core", "core"),
    ("jusplayer-lastfm", "lastfm"),
    ("jusplayer-canvas", "canvas"),
    ("jusplayer-shazamkit", "shazamkit"),
    ("jusplayer-spotifycore", "spotifycore"),
    ("jusplayer-moriextractor", "moriextractor"),
    ("jusplayer-morideobfuscator", "morideobfuscator"),
    ("jusplayer-lyrics-kugou", "lyrics/kugou"),
    ("jusplayer-lyrics-lrclib", "lyrics/lrclib"),
    ("jusplayer-lyrics-simpmusic", "lyrics/simpmusic"),
    ("jusplayer-lyrics-paxsenix", "lyrics/paxsenix"),
    ("jusplayer-lyrics-betterlyrics", "lyrics/betterlyrics"),
    ("jusplayer-lyrics-unison", "lyrics/unison"),
    ("jusplayer-lyrics-youlyplus", "lyrics/youlyplus"),
]


JUSPLAYER_HOST_BRIDGE_KT = """// SPDX-License-Identifier: GPL-3.0-only
package moe.rukamori.archivetune

import android.content.Context
import android.content.Intent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Runtime bridge between the embedded JusPlayer (Greeny-Goblins) library and the Glyphix host.
 * Allows direct zero-latency PCM forwarding, playback health monitoring, and seamless failover to SimpMusic.
 */
object JusPlayerHostBridge {
    const val EXTRA_OPEN_MUSIC = "glyphix_open_music"

    data class PlaybackIssue(
        val timestampMs: Long,
        val title: String?,
        val artist: String?,
        val message: String,
        val errorCode: Int,
        val consecutiveCount: Int = 1,
    )

    @Volatile
    var hostActivityClass: Class<*> = MainActivity::class.java

    /** Direct ExoPlayer PCM audio tee callback forwarded to Glyphix AudioCaptureService. */
    @Volatile
    var pcmSink: ((hop: ShortArray, sampleRate: Int) -> Unit)? = null

    /** Optional callback triggered when the user chooses to fall back to SimpMusic from a JusPlayer error UI. */
    @Volatile
    var onRequestSwitchToSimpMusic: ((trackQuery: String?) -> Unit)? = null

    private val _playbackIssue = MutableStateFlow<PlaybackIssue?>(null)
    val playbackIssue: StateFlow<PlaybackIssue?> = _playbackIssue.asStateFlow()

    @Volatile
    private var errorStreak = 0

    fun createHostLaunchIntent(context: Context): Intent =
        Intent(context, hostActivityClass).apply {
            putExtra(EXTRA_OPEN_MUSIC, true)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    fun reportPlaybackIssue(
        title: String?,
        artist: String?,
        message: String,
        errorCode: Int,
    ) {
        errorStreak += 1
        _playbackIssue.value =
            PlaybackIssue(
                timestampMs = System.currentTimeMillis(),
                title = title?.takeIf { it.isNotBlank() },
                artist = artist?.takeIf { it.isNotBlank() },
                message = message.ifBlank { "Stream failed (code $errorCode)" },
                errorCode = errorCode,
                consecutiveCount = errorStreak,
            )
    }

    fun clearPlaybackIssue() {
        errorStreak = 0
        _playbackIssue.value = null
    }

    fun requestSwitchToSimpMusic(trackQuery: String? = null) {
        onRequestSwitchToSimpMusic?.invoke(trackQuery)
    }
}
"""


JUSPLAYER_EMBEDDED_ENTRY_POINT_KT = """// SPDX-License-Identifier: GPL-3.0-only
package moe.rukamori.archivetune

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.utils.SyncUtils

@EntryPoint
@InstallIn(SingletonComponent::class)
interface JusPlayerEntryPoint {
    fun database(): MusicDatabase
    fun downloadUtil(): DownloadUtil
    fun syncUtils(): SyncUtils
}
"""


def _write_jvm_module_gradle(path: Path, rel_name: str):
    """Rewrite a pure-JVM JusPlayer submodule build.gradle.kts to use unified root libs."""
    original = path.read_text()
    has_src_dir = 'kotlin.srcDir("src")' in original
    has_mori_dep = 'project(":morideobfuscator")' in original
    has_newpipe = "libs.newpipe.extractor" in original
    has_re2j = "libs.re2j" in original
    has_rhino = "libs.rhino" in original
    has_brotli = "libs.brotli" in original
    has_cio = "libs.ktor.client.cio" in original
    has_logging = "libs.ktor.client.logging" in original
    has_doh = "libs.okhttp.dnsoverhttps" in original
    has_okhttp = "libs.okhttp" in original and "libs.ktor.client.okhttp" not in original.replace("libs.ktor.client.okhttp", "")

    deps = [
        '    implementation("io.ktor:ktor-client-core:3.6.0")',
        '    implementation("io.ktor:ktor-client-okhttp:3.6.0")',
        '    implementation("io.ktor:ktor-client-content-negotiation:3.6.0")',
        '    implementation("io.ktor:ktor-serialization-kotlinx-json:3.6.0")',
        '    implementation("io.ktor:ktor-client-encoding:3.6.0")',
    ]
    if has_mori_dep:
        deps.insert(0, '    implementation(project(":jusplayer-morideobfuscator"))')
    if has_cio:
        deps.append('    implementation("io.ktor:ktor-client-cio:3.6.0")')
    if has_logging:
        deps.append('    implementation("io.ktor:ktor-client-logging:3.6.0")')
    if has_doh:
        deps.append('    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:5.5.0")')
    if has_okhttp or rel_name == "morideobfuscator":
        deps.append('    implementation("com.squareup.okhttp3:okhttp:5.5.0")')
    if has_brotli:
        deps.append('    implementation("org.brotli:dec:0.1.2")')
    if has_newpipe:
        # Use SimpMusic's BravePipeExtractor fork (drop-in org.schabi.newpipe.extractor.* API) to prevent duplicate classes
        deps.append('    implementation("com.github.maxrave-dev:BravePipeExtractor:105aad96c7")')
    if has_re2j:
        deps.append('    implementation("com.google.re2j:re2j:1.8")')
    if has_rhino:
        deps.append('    implementation("org.mozilla:rhino:1.9.1")')

    src_block = '\n    sourceSets {\n        main {\n            kotlin.srcDir("src")\n        }\n    }' if has_src_dir else ""
    text = f"""plugins {{
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.jetbrains.kotlin.jvm)
}}

kotlin {{
    jvmToolchain(21){src_block}
}}

dependencies {{
{chr(10).join(deps)}
}}
"""
    path.write_text(text)


def _write_jusplayer_library_gradle(app_dir: Path, glyphix_root: Path):
    """Replace JusPlayer's application build.gradle.kts with an Android library script."""
    aar_path = (glyphix_root / "app/libs/glyph-matrix-sdk-2_0.aar").resolve().as_posix()
    text = f"""import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {{
    alias(libs.plugins.android.library)
    id("com.google.dagger.hilt.android")
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
}}

android {{
    namespace = "moe.rukamori.archivetune"
    compileSdk {{ version = release(37) {{ minorApiLevel = 0 }} }}

    defaultConfig {{
        minSdk = 26
        vectorDrawables.useSupportLibrary = true

        buildConfigField("String", "VERSION_NAME", "\\"15.1.0\\"")
        buildConfigField("int", "VERSION_CODE", "143")
        buildConfigField("String", "DISTRIBUTION", "\\"foss\\"")
        buildConfigField("String", "DEVICE", "\\"mobile\\"")
        buildConfigField("String", "ARCHITECTURE", "\\"universal\\"")
        buildConfigField("boolean", "UPDATER_AVAILABLE", "false")
        buildConfigField("String", "LASTFM_API_KEY", "\\"\\"")
        buildConfigField("String", "LASTFM_SECRET", "\\"\\"")
        buildConfigField("String", "TOGETHER_BEARER_TOKEN", "\\"\\"")
        buildConfigField("String", "CANVAS_BEARER_TOKEN", "\\"\\"")
        buildConfigField("String", "EXTRACTOR_BEARER", "\\"\\"")
        buildConfigField("String", "NIGHTLY_BUILD_HASH", "\\"\\"")
        buildConfigField("String", "DISCORD_APPLICATION_ID", "\\"1165706613961789445\\"")
        buildConfigField("long", "DISCORD_APPLICATION_ID_LONG", "1165706613961789445L")
        buildConfigField("String", "DISCORD_REDIRECT_SCHEME", "\\"discord-1165706613961789445\\"")
        manifestPlaceholders["discordRedirectScheme"] = "discord-1165706613961789445"
    }}

    sourceSets {{
        getByName("main") {{
            kotlin.srcDirs("src/main/kotlin")
        }}
    }}

    compileOptions {{
        isCoreLibraryDesugaringEnabled = false
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }}

    buildFeatures {{
        compose = true
        buildConfig = true
    }}

    lint {{
        abortOnError = false
        warningsAsErrors = false
        checkDependencies = false
    }}
}}

kotlin {{
    jvmToolchain(21)
    compilerOptions {{
        jvmTarget.set(JvmTarget.JVM_21)
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
        optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
        freeCompilerArgs.add("-opt-in=kotlin.RequiresOptIn")
    }}
}}

ksp {{
    arg("room.schemaLocation", "$projectDir/schemas")
}}

dependencies {{
    implementation("com.google.guava:guava:33.6.0-jre")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.11.0")
    implementation("androidx.concurrent:concurrent-futures-ktx:1.3.0")

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("androidx.hilt:hilt-navigation-compose:1.4.0")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.browser:browser:1.10.0")

    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-util")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.animation:animation-graphics")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("sh.calvin.reorderable:reorderable:3.1.0")

    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-process:2.11.0")

    implementation("androidx.compose.material3:material3:1.5.0-alpha22")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.tv:tv-material:1.0.1")
    implementation("androidx.tv:tv-foundation:1.0.0-alpha12")
    implementation("androidx.leanback:leanback:1.0.0")
    implementation("com.caverock:androidsvg-aar:1.4")
    implementation("com.mikepenz:aboutlibraries-core:15.2.0")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-strikethrough:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:ext-tasklist:4.6.2")
    implementation("io.noties.markwon:html:4.6.2")
    implementation("io.noties.markwon:image:4.6.2")
    implementation("io.noties.markwon:linkify:4.6.2")
    implementation("io.noties.markwon:simple-ext:4.6.2")

    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-gif:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("com.valentinilk.shimmer:compose-shimmer:1.5.0")

    implementation("androidx.glance:glance:1.2.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-ui-compose:1.11.1")
    implementation("me.saket.squigglyslider:squigglyslider:1.0.0")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("org.apache.commons:commons-lang3:3.20.0")
    implementation("com.google.dagger:hilt-android:2.60.1")
    implementation("com.google.re2j:re2j:1.8")
    ksp("com.google.dagger:hilt-android-compiler:2.60.1")
    ksp("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.20")

    implementation(project(":jusplayer-core"))
    implementation(project(":jusplayer-lyrics-kugou"))
    implementation(project(":jusplayer-lyrics-lrclib"))
    implementation(project(":jusplayer-lyrics-simpmusic"))
    implementation(project(":jusplayer-lyrics-paxsenix"))
    implementation(project(":jusplayer-lyrics-betterlyrics"))
    implementation(project(":jusplayer-lyrics-unison"))
    implementation(project(":jusplayer-lyrics-youlyplus"))
    implementation(project(":jusplayer-lastfm"))
    implementation(project(":jusplayer-canvas"))
    implementation(project(":jusplayer-shazamkit"))
    implementation(project(":jusplayer-spotifycore"))
    implementation(project(":jusplayer-moriextractor"))
    implementation(project(":jusplayer-morideobfuscator"))

    implementation("com.materialkolor:material-kolor:5.0.1")

    implementation("io.ktor:ktor-client-core:3.6.0")
    implementation("io.ktor:ktor-client-okhttp:3.6.0")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.6.0")
    implementation("io.ktor:ktor-client-websockets:3.6.0")
    implementation("io.ktor:ktor-server-core:3.6.0")
    implementation("io.ktor:ktor-server-cio:3.6.0")
    implementation("io.ktor:ktor-server-websockets:3.6.0")
    implementation("io.ktor:ktor-server-content-negotiation:3.6.0")

    implementation("com.jakewharton.timber:timber:5.0.1")
    implementation("com.github.therealbush:translator:1.1.1")
    implementation("androidx.compose.material3.adaptive:adaptive:1.3.0-rc01")
    implementation("com.mocharealm.accompanist:lyrics-ui:1.0.19")
    implementation("com.mocharealm.accompanist:lyrics-core:0.4.7")
    // Android provides org.json; the desktop JAR shadows boot classes under R8.

    // Compile against Glyphix's shared AAR & FFT library; host :glyphix packages the single runtime copy.
    compileOnly(files("{aar_path}"))
    compileOnly("com.github.wendykierp:JTransforms:3.2")

    implementation("com.github.shubh72010.JusPlayer-Engine:engine-api:v1.6.0")
    implementation("com.github.shubh72010.JusPlayer-Engine:engine-provider-newpipe:v1.6.0") {{
        exclude(group = "com.github.shubh72010.JusPlayer-Engine", module = "extractor")
        exclude(group = "com.github.TeamNewPipe", module = "NewPipeExtractor")
    }}
    implementation("com.github.shubh72010.JusPlayer-Engine:engine-provider-api:v1.6.0")
    implementation("com.github.shubh72010.JusPlayer-Engine:engine-model:v1.6.0")
}}
"""
    (app_dir / "build.gradle.kts").write_text(text)


def _write_library_manifest(app_dir: Path):
    """Strip conflicting launcher/application/provider declarations from JusPlayer's manifest."""
    manifest = app_dir / "src/main/AndroidManifest.xml"
    text = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">

    <uses-sdk tools:overrideLibrary="com.mocharealm.accompanist.lyrics.ui, com.nothing.thirdparty, com.nothing.ketchum" />

    <application>
        <uses-library
            android:name="org.apache.http.legacy"
            android:required="false" />

        <activity
            android:name="moe.rukamori.archivetune.musicrecognition.MusicRecognitionTileActionActivity"
            android:excludeFromRecents="true"
            android:exported="false"
            android:theme="@style/Theme.JusPlayer.Transparent" />

        <activity
            android:name="moe.rukamori.archivetune.ui.screens.settings.PoTokenExtractionActivity"
            android:exported="false"
            android:theme="@style/Theme.JusPlayer" />

        <activity
            android:name="moe.rukamori.archivetune.discord.DiscordOAuthCallbackActivity"
            android:exported="true"
            android:noHistory="true"
            android:theme="@style/Theme.JusPlayer">
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="${discordRedirectScheme}" />
            </intent-filter>
        </activity>

        <service
            android:name="moe.rukamori.archivetune.playback.MusicService"
            android:exported="true"
            android:foregroundServiceType="mediaPlayback"
            tools:ignore="ExportedService">
            <intent-filter>
                <action android:name="androidx.media3.session.MediaSessionService" />
                <action android:name="androidx.media3.session.MediaLibraryService" />
            </intent-filter>
        </service>

        <service
            android:name="moe.rukamori.archivetune.playback.ExoDownloadService"
            android:exported="false"
            android:foregroundServiceType="dataSync">
            <intent-filter>
                <action android:name="androidx.media3.exoplayer.downloadService.action.RESTART" />
                <category android:name="android.intent.category.DEFAULT" />
            </intent-filter>
        </service>

        <service
            android:name="moe.rukamori.archivetune.musicrecognition.BackgroundMusicRecognitionService"
            android:exported="false"
            android:foregroundServiceType="microphone" />
    </application>
</manifest>
"""
    manifest.write_text(text)


def _generate_settings_search_stub(app_dir: Path):
    """Generate SettingsSearchIndex.g.kt directly into main kotlin source tree."""
    out = app_dir / "src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/SettingsSearchIndex.g.kt"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(
        """// SPDX-License-Identifier: GPL-3.0-only
package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.navigation.NavController

@Composable
internal fun buildGeneratedSettingsSearchItems(navController: NavController): List<SettingsItem> = emptyList()
"""
    )


def _merge_foss_sources(app_dir: Path):
    """Copy FOSS Cast stub implementations into main kotlin source tree."""
    foss_src = app_dir / "src/foss/kotlin"
    main_src = app_dir / "src/main/kotlin"
    if foss_src.is_dir():
        shutil.copytree(foss_src, main_src, dirs_exist_ok=True)


def _patch_app_kt(app_dir: Path):
    """Convert moe.rukamori.archivetune.App into an attachable runtime helper (host owns @HiltAndroidApp)."""
    path = app_dir / "src/main/kotlin/moe/rukamori/archivetune/App.kt"
    text = path.read_text()
    text = text.replace("@HiltAndroidApp\n", "")
    text = text.replace(
        """class App :
    Application(),
    SingletonImageLoader.Factory {""",
        """class App(private val hostApp: Application) :
    android.content.ContextWrapper(hostApp) {""",
    )
    text = text.replace(
        """    @OptIn(DelicateCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        instance = this""",
        """    @OptIn(DelicateCoroutinesApi::class)
    fun initialize() {
        instance = this""",
    )
    text = text.replace("override fun onTrimMemory(level: Int) {\n        super.onTrimMemory(level)", "fun handleTrimMemory(level: Int) {")
    text = text.replace("override fun newImageLoader(context: PlatformContext): ImageLoader {", "fun createImageLoader(context: PlatformContext): ImageLoader {")
    # Do not hijack Glyphix's global crash handler with exitProcess(2)
    crash_start = text.find("        try {\n            Thread.setDefaultUncaughtExceptionHandler")
    crash_end = text.find("        applicationScope.launch(Dispatchers.IO) {\n            dataStore.data\n                .map { it[HiddenCoverArtSongIdsKey]")
    if crash_start >= 0 and crash_end > crash_start:
        text = text[:crash_start] + "        // Host Glyphix application owns process-wide exception handling.\n" + text[crash_end:]
    # Add helper on companion to initialize once from GlyphixMusicApplication
    text = text.replace(
        """        lateinit var instance: App
            private set""",
        """        lateinit var instance: App
            private set

        @Volatile
        private var attached = false

        fun attachAndInitialize(application: Application): App {
            if (!attached) {
                synchronized(this) {
                    if (!attached) {
                        val runtime = App(application)
                        runtime.initialize()
                        attached = true
                    }
                }
            }
            return instance
        }""",
    )
    path.write_text(text)


def _patch_music_service(app_dir: Path):
    """Wire direct PCM tee to Glyphix, error reporting to JusPlayerHostBridge, and host activity intents."""
    path = app_dir / "src/main/kotlin/moe/rukamori/archivetune/playback/MusicService.kt"
    text = path.read_text()

    # 1. Route direct ExoPlayer PCM frames into Glyphix's AudioCaptureService when active
    old_pcm = """                            if (visualizerHub.hasPcmConsumers || hapticVisualizer.enabled || trackAnalysisOrchestrator != null) {
                                visualizerHandler.post {
                                    try { visualizerHub.onPcm(hop, sr) } catch (_: Exception) {}
                                    try { hapticVisualizer.onPcm(hop, sr) } catch (_: Exception) {}
                                    try { trackAnalysisOrchestrator?.onPcm(hop, sr) } catch (_: Exception) {}
                                }
                            }
                        },
                        isEnabled = {
                            visualizerHub.hasPcmConsumers || hapticVisualizer.enabled || trackAnalysisOrchestrator != null
                        },"""
    new_pcm = """                            val hostPcmSink = moe.rukamori.archivetune.JusPlayerHostBridge.pcmSink
                            if (hostPcmSink != null) {
                                try { hostPcmSink.invoke(hop, sr) } catch (_: Exception) {}
                            }
                            if (visualizerHub.hasPcmConsumers || hapticVisualizer.enabled || trackAnalysisOrchestrator != null) {
                                visualizerHandler.post {
                                    try { visualizerHub.onPcm(hop, sr) } catch (_: Exception) {}
                                    try { hapticVisualizer.onPcm(hop, sr) } catch (_: Exception) {}
                                    try { trackAnalysisOrchestrator?.onPcm(hop, sr) } catch (_: Exception) {}
                                }
                            }
                        },
                        isEnabled = {
                            moe.rukamori.archivetune.JusPlayerHostBridge.pcmSink != null ||
                                visualizerHub.hasPcmConsumers || hapticVisualizer.enabled || trackAnalysisOrchestrator != null
                        },"""
    if old_pcm not in text:
        raise ValueError("Could not locate BngvTeeAudioProcessor hook in JusPlayer MusicService.kt")
    text = text.replace(old_pcm, new_pcm, 1)

    # 2. Report playback errors to JusPlayerHostBridge so Glyphix offers 1-tap / auto switch to SimpMusic
    old_err = """    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)

        val currentMediaId = player.currentMediaItem?.mediaId ?: return"""
    new_err = """    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)

        val activeMeta = currentMediaMetadata.value
        moe.rukamori.archivetune.JusPlayerHostBridge.reportPlaybackIssue(
            title = activeMeta?.title ?: player.currentMediaItem?.mediaMetadata?.title?.toString(),
            artist = activeMeta?.artists?.joinToString(", ") { it.name }
                ?: player.currentMediaItem?.mediaMetadata?.artist?.toString(),
            message = error.cause?.localizedMessage ?: error.localizedMessage ?: error.errorCodeName,
            errorCode = error.errorCode,
        )

        val currentMediaId = player.currentMediaItem?.mediaId ?: return"""
    if old_err not in text:
        raise ValueError("Could not locate primary onPlayerError in JusPlayer MusicService.kt")
    text = text.replace(old_err, new_err, 1)

    # 3. Clear playback issue once playback starts smoothly
    old_playing = "    override fun onIsPlayingChanged(isPlaying: Boolean) {"
    if old_playing in text:
        text = text.replace(
            old_playing,
            old_playing + "\n        if (isPlaying) moe.rukamori.archivetune.JusPlayerHostBridge.clearPlaybackIssue()",
            1,
        )

    # 4. Route session/notification PendingIntents to Glyphix MainActivity
    text = text.replace(
        "Intent(this, MainActivity::class.java)",
        "moe.rukamori.archivetune.JusPlayerHostBridge.createHostLaunchIntent(this)",
    )
    text = text.replace(
        "Intent(Intent.ACTION_VIEW, deepLink, this, MainActivity::class.java)",
        "Intent(Intent.ACTION_VIEW, deepLink, this, moe.rukamori.archivetune.JusPlayerHostBridge.hostActivityClass)",
    )

    path.write_text(text)


def _patch_playback_error_ui(app_dir: Path):
    """Add an instant 'Switch to SimpMusic' button inside JusPlayer's own PlaybackError dialog/card."""
    path = app_dir / "src/main/kotlin/moe/rukamori/archivetune/ui/player/PlaybackError.kt"
    text = path.read_text()
    target = """        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {"""
    replacement = """        if (moe.rukamori.archivetune.JusPlayerHostBridge.onRequestSwitchToSimpMusic != null) {
            FilledTonalButton(
                onClick = { moe.rukamori.archivetune.JusPlayerHostBridge.requestSwitchToSimpMusic() },
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = "Switch to SimpMusic")
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {"""
    if target in text:
        text = text.replace(target, replacement, 1)
    text = text.replace(
        "Intent(Intent.ACTION_VIEW, deepLink, context, MainActivity::class.java)",
        "Intent(Intent.ACTION_VIEW, deepLink, context, moe.rukamori.archivetune.JusPlayerHostBridge.hostActivityClass)",
    )
    path.write_text(text)


def _patch_theme_kt(app_dir: Path):
    """Allow ArchiveTuneTheme to inherit Glyphix host ColorScheme cleanly when embedded."""
    path = app_dir / "src/main/kotlin/moe/rukamori/archivetune/ui/theme/Theme.kt"
    text = path.read_text()
    old_sig = """@Composable
fun ArchiveTuneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    pureBlack: Boolean = false,
    themeColor: Color = DefaultThemeColor,
    seedPalette: ThemeSeedPalette? = null,
    disableAnimations: Boolean = false,
    fontPreference: AppFontPreference = AppFontPreference.DEFAULT,
    customFontUri: String = "",
    content: @Composable () -> Unit,
) {"""
    new_sig = """@Composable
fun ArchiveTuneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    pureBlack: Boolean = false,
    themeColor: Color = DefaultThemeColor,
    seedPalette: ThemeSeedPalette? = null,
    disableAnimations: Boolean = false,
    fontPreference: AppFontPreference = AppFontPreference.DEFAULT,
    customFontUri: String = "",
    hostColorScheme: ColorScheme? = null,
    content: @Composable () -> Unit,
) {"""
    if old_sig not in text:
        raise ValueError("Could not locate ArchiveTuneTheme signature")
    text = text.replace(old_sig, new_sig, 1)

    old_scheme = """    val colorScheme =
        remember(baseColorScheme, pureBlack, darkTheme) {
            if (darkTheme && pureBlack) baseColorScheme.pureBlack(true) else baseColorScheme
        }"""
    new_scheme = """    val colorScheme =
        remember(hostColorScheme, baseColorScheme, pureBlack, darkTheme) {
            hostColorScheme ?: if (darkTheme && pureBlack) baseColorScheme.pureBlack(true) else baseColorScheme
        }"""
    if old_scheme not in text:
        raise ValueError("Could not locate ArchiveTuneTheme colorScheme block")
    text = text.replace(old_scheme, new_scheme, 1)
    path.write_text(text)


def _patch_main_activity_for_embedding(app_dir: Path):
    """Extract JusPlayer's full Compose UI into a reusable JusPlayerEmbeddedHost composable."""
    path = app_dir / "src/main/kotlin/moe/rukamori/archivetune/MainActivity.kt"
    text = path.read_text()

    # Keep MainActivity intact (though not launcher) AND expose JusPlayerEmbeddedHost built from its exact Compose body!
    start_marker = "        setContent {\n"
    end_marker = "\n            // ponytail: startup cover"
    s_idx = text.find(start_marker)
    e_idx = text.find(end_marker)
    if s_idx < 0 or e_idx < 0:
        raise ValueError("Could not locate setContent / startup cover bounds in JusPlayer MainActivity.kt")

    body = text[s_idx + len(start_marker):e_idx]

    # Adapt body references for standalone embedded composable
    body = body.replace("this@MainActivity.navController.navigate(", "embeddedNavControllerHolder.navController?.navigate(")
    body = body.replace("this@MainActivity.navController", "embeddedNavControllerHolder.navController")
    body = body.replace("this@MainActivity", "hostActivity")
    body = body.replace("applicationContext", "hostActivity.applicationContext")
    body = body.replace("window.", "hostActivity.window.")
    body = body.replace("WindowCompat.getInsetsController(window,", "WindowCompat.getInsetsController(hostActivity.window,")
    body = body.replace("val windowsInsets = WindowInsets.systemBars", "val windowsInsets = WindowInsets(0, 0, 0, 0)")
    body = body.replace(
        "val bottomInsetDp = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()",
        "val bottomInsetDp = 0.dp",
    )
    body = body.replace(
        "val isTvDevice = remember { hostActivity.applicationContext.isTvDevice() }",
        "val isTvDevice = false",
    )
    body = body.replace(
        """                val shouldShowOnboarding =
                    when (val state = onboardingState) {
                        OnboardingScreenState.Loading -> true
                        OnboardingScreenState.Empty -> true
                        is OnboardingScreenState.Error -> false
                        is OnboardingScreenState.Success -> state.uiState.shouldShowOnboarding
                    }""",
        "                val shouldShowOnboarding = false",
    )
    body = body.replace(
        """            ArchiveTuneTheme(
                darkTheme = useDarkTheme,
                pureBlack = pureBlack,
                themeColor = themeColor,
                seedPalette = if (!enableDynamicTheme) customThemeSeedPalette else null,
                disableAnimations = disableAnimations,
                fontPreference = fontPreference,
                customFontUri = customFontUri,
            ) {""",
        """            val inheritedHostColors = if (inheritHostTheme) MaterialTheme.colorScheme else null
            ArchiveTuneTheme(
                darkTheme = useDarkTheme,
                pureBlack = pureBlack,
                themeColor = themeColor,
                seedPalette = if (!enableDynamicTheme) customThemeSeedPalette else null,
                disableAnimations = disableAnimations,
                fontPreference = fontPreference,
                customFontUri = customFontUri,
                hostColorScheme = inheritedHostColors,
            ) {""",
    )
    body = re.sub(r"setSystemBarAppearance\([^)]*\)", "Unit // Host Glyphix manages system bars", body)
    body = re.sub(r"setSystemBarsHidden\([^)]*\)", "Unit // Host Glyphix manages system bars", body)
    body = body.replace("ACTION_LIBRARY", "MainActivity.ACTION_LIBRARY")
    body = body.replace("ACTION_SEARCH", "MainActivity.ACTION_SEARCH")
    body = body.replace("intent?.action == ACTION_MUSIC_RECOGNITION", "false")
    body = body.replace("intent?.action", "(null as String?)")
    body = body.replace("pendingIntent", "embeddedPendingIntent")
    body = body.replace("pendingBackupRestoreUri", "embeddedPendingBackupUri")
    body = body.replace("aodModeLaunchRequestCount", "embeddedAodCount")
    body = body.replace("latestVersionName", "embeddedLatestVersion")
    body = body.replace("latestUpdateChannel", "embeddedLatestChannel")
    body = body.replace("handleIntent(embeddedPendingIntent, navController)", "Unit")
    body = body.replace("handleIntent(intent, navController)", "Unit")
    body = body.replace(
        """                    embeddedPendingBackupUri?.let { uri ->
                        BackupRestoreFromIntentDialog(uri = uri)
                    }""",
        "",
    )

    embedded_block = """

private class EmbeddedNavHolder {
    var navController: NavHostController? = null
}

private suspend fun awaitRestorablePlayback(connection: PlayerConnection): Boolean {
    repeat(15) {
        if (
            connection.player.currentMediaItem != null ||
            connection.player.mediaItemCount > 0 ||
            connection.mediaMetadata.value != null
        ) {
            return true
        }
        delay(100)
    }
    return connection.player.currentMediaItem != null ||
        connection.player.mediaItemCount > 0 ||
        connection.mediaMetadata.value != null
}

/**
 * Full native JusPlayer (Greeny-Goblins) Compose host embedded inside Glyphix's Music workspace.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun JusPlayerEmbeddedHost(
    hostActivity: ComponentActivity,
    database: MusicDatabase,
    downloadUtil: DownloadUtil,
    syncUtils: SyncUtils,
    playerConnection: PlayerConnection?,
    inheritHostTheme: Boolean = true,
    openLoginRequest: Int = 0,
    searchQueryRequest: Pair<Int, String>? = null,
    modifier: Modifier = Modifier,
) {
    val embeddedNavControllerHolder = remember { EmbeddedNavHolder() }
    var embeddedPendingIntent by remember { mutableStateOf<Intent?>(null) }
    var embeddedPendingBackupUri by remember { mutableStateOf<Uri?>(null) }
    var embeddedAodCount by remember { mutableIntStateOf(0) }
    var embeddedLatestVersion by remember { mutableStateOf(BuildConfig.VERSION_NAME) }
    var embeddedLatestChannel by remember { mutableStateOf(defaultUpdateChannel) }
    val dataStore = hostActivity.dataStore
    val imageLoader = hostActivity.imageLoader
    val lifecycleScope = hostActivity.lifecycleScope

    LaunchedEffect(openLoginRequest) {
        if (openLoginRequest > 0) {
            runCatching {
                embeddedNavControllerHolder.navController?.navigate(LOGIN_ROUTE) {
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(searchQueryRequest) {
        val req = searchQueryRequest ?: return@LaunchedEffect
        if (req.first > 0 && req.second.isNotBlank()) {
            runCatching {
                embeddedNavControllerHolder.navController?.navigate(onlineSearchResultRoute(req.second)) {
                    launchSingleTop = true
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
""" + body + """
    }
}
"""
    # Append JusPlayerEmbeddedHost at the bottom of MainActivity.kt (outside class MainActivity, keeping all imports!)
    text = text + embedded_block
    path.write_text(text)


def _patch_remaining_host_refs(app_dir: Path):
    """Redirect auxiliary notification/widget/backup intents to Glyphix host activity."""
    for rel in [
        "app/src/main/kotlin/moe/rukamori/archivetune/viewmodels/BackupRestoreViewModel.kt",
        "app/src/main/kotlin/moe/rukamori/archivetune/widget/WidgetDesign.kt",
        "app/src/main/kotlin/moe/rukamori/archivetune/musicrecognition/MusicRecognitionNotificationManager.kt",
        "app/src/main/kotlin/moe/rukamori/archivetune/musicrecognition/MusicRecognitionTileActionActivity.kt",
        "app/src/main/kotlin/moe/rukamori/archivetune/aod/AodModeTileService.kt",
        "app/src/main/kotlin/moe/rukamori/archivetune/utils/UpdateNotificationManager.kt",
        "app/src/main/kotlin/moe/rukamori/archivetune/DebugActivity.kt",
    ]:
        p = app_dir.parent / rel
        if p.exists():
            t = p.read_text()
            t = t.replace("MainActivity::class.java", "moe.rukamori.archivetune.JusPlayerHostBridge.hostActivityClass")
            p.write_text(t)

    # Isolate JusPlayer's DataStore file from SimpMusic's settings.preferences_pb to avoid dual-DataStore crash
    ds_file = app_dir / "src/main/kotlin/moe/rukamori/archivetune/utils/DataStore.kt"
    if ds_file.exists():
        ds_text = ds_file.read_text()
        ds_text = ds_text.replace('name = "settings",', 'name = "jusplayer_settings",')
        # Avoid allocating noisy stack traces on the main thread during rapid track transitions
        ds_text = ds_text.replace(
            '        moe.rukamori.archivetune.utils.reportException(\n            IllegalStateException("DataStore.get() on Main for ${key.name}; use getAsync()"),\n        )',
            '        // Main-thread fallback returns null cleanly without blocking.',
        )
        ds_text = ds_text.replace(
            '        moe.rukamori.archivetune.utils.reportException(\n            IllegalStateException("DataStore.get(default) on Main for ${key.name}; use getAsync()"),\n        )',
            '        // Main-thread fallback returns default cleanly without blocking.',
        )
        ds_file.write_text(ds_text)
    br_file = app_dir / "src/main/kotlin/moe/rukamori/archivetune/viewmodels/BackupRestoreViewModel.kt"
    if br_file.exists():
        br_text = br_file.read_text()
        br_text = br_text.replace('SETTINGS_FILENAME = "settings.preferences_pb"', 'SETTINGS_FILENAME = "jusplayer_settings.preferences_pb"')
        # Full backup may include account settings and raw databases. Do not write or restore
        # credential-bearing archives in Glyphix until a scoped non-secret format is audited.
        message = "Full music backup and restore are disabled until credential-safe backups are available."
        for function, next_marker in (
            ('        fun backup(', '        fun restore('),
            ('        fun restore(', '        private suspend fun writeSettingsToXml('),
        ):
            start = br_text.index(function)
            signature_end = br_text.index(') {', start) + len(') {')
            end = br_text.index(next_marker, signature_end)
            br_text = br_text[:signature_end] + '\n            _backupEvent.tryEmit("' + message + '")\n        }\n\n' + br_text[end:]
        start = br_text.index('        suspend fun validateBackup(')
        signature_end = br_text.index('): BackupValidationResult =', start) + len('): BackupValidationResult =')
        end = br_text.index('        companion object {', signature_end)
        br_text = br_text[:signature_end] + """
            BackupValidationResult(
                isValid = false,
                availableCategories = emptySet(),
                errorMessage = "Full music backup and restore are disabled until credential-safe backups are available.",
            )

""" + br_text[end:]
        br_file.write_text(br_text)
    backup_ui = app_dir / "src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/BackupAndRestore.kt"
    if backup_ui.exists():
        ui_text = backup_ui.read_text()
        ui_text = ui_text.replace('description = stringResource(R.string.backup_create_backup_desc),',
            'description = "Disabled until credential-safe backups are available.",')
        ui_text = ui_text.replace('onClick = { showBackupOptionsDialog = true },', 'onClick = {},')
        ui_text = ui_text.replace('description = stringResource(R.string.restore_select_backup),',
            'description = "Full backup restore is disabled. Existing backups are unchanged.",')
        ui_text = ui_text.replace('onClick = { restoreLauncher.launch(arrayOf("application/octet-stream", "application/zip")) },',
            'onClick = {},')
        backup_ui.write_text(ui_text)

    # Isolate JusPlayer's Media3 SimpleCache folders from SimpMusic's files/download & cache/exoplayer
    storage_file = app_dir / "src/main/kotlin/moe/rukamori/archivetune/storage/StorageLocationRepository.kt"
    if storage_file.exists():
        st_text = storage_file.read_text()
        st_text = st_text.replace('SONG_CACHE(defaultDirectoryName = "exoplayer")', 'SONG_CACHE(defaultDirectoryName = "jusplayer_exoplayer")')
        st_text = st_text.replace('DOWNLOADS(defaultDirectoryName = "download")', 'DOWNLOADS(defaultDirectoryName = "jusplayer_download")')
        storage_file.write_text(st_text)

    # Provide empty icon_pack catalog asset so AppIconRepository works gracefully without IconPack aliases
    catalog = app_dir / "src/main/assets/icon_pack/catalog.json"
    catalog.parent.mkdir(parents=True, exist_ok=True)
    catalog.write_text("[]\n")

    # Remove JusPlayer's zones.config asset so Glyphix's own zones.config is the single source of truth
    dup_zones = app_dir / "src/main/assets/zones.config"
    if dup_zones.exists():
        dup_zones.unlink()


def prepare_jusplayer(jusplayer_dir: Path, glyphix_root: Path):
    """Transform the archived Greeny-Goblins tree into Gradle library modules ready for unified build."""
    app_dir = jusplayer_dir / "app"
    # 1. Rewrite all JVM submodule Gradle files
    for mod_name, rel_path in JUSPLAYER_SUBMODULES:
        gradle_file = jusplayer_dir / rel_path / "build.gradle.kts"
        if gradle_file.exists():
            _write_jvm_module_gradle(gradle_file, rel_path)

    # 2. Rewrite app/build.gradle.kts into :jusplayer library
    _write_jusplayer_library_gradle(app_dir, glyphix_root)

    # 3. Clean library manifest
    _write_library_manifest(app_dir)

    # 4. Generate settings search stub & merge FOSS cast stubs into main kotlin sources
    _generate_settings_search_stub(app_dir)
    _merge_foss_sources(app_dir)

    # 5. Write bridge & Hilt entry point files
    pkg_dir = app_dir / "src/main/kotlin/moe/rukamori/archivetune"
    (pkg_dir / "JusPlayerHostBridge.kt").write_text(JUSPLAYER_HOST_BRIDGE_KT)
    (pkg_dir / "JusPlayerEntryPoint.kt").write_text(JUSPLAYER_EMBEDDED_ENTRY_POINT_KT)

    # 6. Patch App.kt, MusicService.kt, PlaybackError.kt, Theme.kt, MainActivity.kt, and host intents
    _patch_app_kt(app_dir)
    _patch_music_service(app_dir)
    _patch_playback_error_ui(app_dir)
    _patch_theme_kt(app_dir)
    _patch_main_activity_for_embedding(app_dir)
    _patch_remaining_host_refs(app_dir)

    # 7. Remove duplicate debug/tv source sets not used in library mode
    for unused in ["src/tv", "src/debug", "src/gms"]:
        p = app_dir / unused
        if p.exists():
            shutil.rmtree(p)

    # 8. Remove resource files that collide with Glyphix launcher / app_name
    for res_rel in [
        "src/main/res/drawable/ic_launcher_foreground.xml",
        "src/main/res/drawable/ic_launcher_monochrome.xml",
        "src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
        "src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml",
    ]:
        rp = app_dir / res_rel
        if rp.exists():
            rp.unlink()

    return len(JUSPLAYER_SUBMODULES) + 1
