package com.glyphix.app.music

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class MusicEngine(
    val displayName: String,
    val shortBadge: String,
    val subtitle: String,
) {
    JUSPLAYER(
        displayName = "JusPlayer",
        shortBadge = "JP",
        subtitle = "Primary · Dual-Engine YT Music, Local & Subsonic",
    ),
    SIMPMUSIC(
        displayName = "SimpMusic",
        shortBadge = "SM",
        subtitle = "Fallback · YT Music, AutoEq, 8D & SponsorBlock",
    ),
}

data class MusicEngineIssue(
    val engine: MusicEngine,
    val title: String?,
    val artist: String?,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

/** Native dual-engine music integration installed by the integration build's Application. */
interface MusicFeature {
    val activeEngine: StateFlow<MusicEngine> get() = MutableStateFlow(MusicEngine.JUSPLAYER)
    val autoFailoverEnabled: StateFlow<Boolean> get() = MutableStateFlow(true)
    val activeIssue: StateFlow<MusicEngineIssue?> get() = MutableStateFlow(null)

    fun attach(activity: androidx.activity.ComponentActivity, onOpenMusic: () -> Unit) {}
    fun detach(activity: androidx.activity.ComponentActivity) {}
    fun onIntent(intent: android.content.Intent) {}
    fun onSourceSelected() {}
    fun selectEngine(engine: MusicEngine, carryTrackQuery: String? = null) {}
    fun setAutoFailover(enabled: Boolean) {}
    fun dismissIssue() {}
    fun openYouTubeMusicLogin() {}

    @Composable fun Screen(modifier: Modifier)
    @Composable fun Player(modifier: Modifier, onOpenMusic: () -> Unit)
}

object MusicIntegration {
    var feature: MusicFeature? = null
        private set

    fun install(feature: MusicFeature) {
        check(this.feature == null)
        this.feature = feature
    }

    val available: Boolean get() = feature != null
}
