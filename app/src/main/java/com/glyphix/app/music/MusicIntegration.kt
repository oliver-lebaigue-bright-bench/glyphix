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
        subtitle = "Primary · Greeny-Goblins",
    ),
    SIMPMUSIC(
        displayName = "SimpMusic",
        shortBadge = "SM",
        subtitle = "Fallback · SimpMusic",
    ),
}

data class MusicEngineIssue(
    val engine: MusicEngine,
    val title: String?,
    val artist: String?,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

/** Saved music-service session state only. It never authenticates the Glyphix/Firebase profile. */
data class UnifiedGoogleAccount(
    val isSignedIn: Boolean = false,
    val displayName: String? = null,
    val email: String? = null,
    val avatarUrl: String? = null,
    val isMusicSynced: Boolean = false,
)

/** Native dual-engine music integration installed by the integration build's Application. */
interface MusicFeature {
    val activeEngine: StateFlow<MusicEngine> get() = MutableStateFlow(MusicEngine.JUSPLAYER)
    val autoFailoverEnabled: StateFlow<Boolean> get() = MutableStateFlow(true)
    val activeIssue: StateFlow<MusicEngineIssue?> get() = MutableStateFlow(null)
    val googleAccount: StateFlow<UnifiedGoogleAccount> get() = MutableStateFlow(UnifiedGoogleAccount())

    fun attach(activity: androidx.activity.ComponentActivity, onOpenMusic: () -> Unit) {}
    fun detach(activity: androidx.activity.ComponentActivity) {}
    fun onIntent(intent: android.content.Intent) {}
    fun onSourceSelected() {}
    fun selectEngine(engine: MusicEngine, carryTrackQuery: String? = null) {}
    fun setAutoFailover(enabled: Boolean) {}
    fun dismissIssue() {}
    fun openYouTubeMusicLogin() {}
    fun signOutGoogle() {}

    @Composable fun Screen(modifier: Modifier)
    @Composable fun Player(modifier: Modifier, onOpenMusic: () -> Unit)
    @Composable fun GlobalOverlays() {}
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
