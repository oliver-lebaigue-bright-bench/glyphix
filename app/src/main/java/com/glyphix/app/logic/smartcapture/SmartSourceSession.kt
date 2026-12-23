package com.glyphix.app.logic.smartcapture

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import com.glyphix.app.logic.AudioProcessor
import com.glyphix.app.service.GlyphNotificationListener

/** Polled by the service, so playback continues when the activity is closed. */
class SmartSourceSession(context: Context, pushFrame: (FloatArray) -> Unit) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, GlyphNotificationListener::class.java)
    private val orchestrator = SmartCaptureOrchestrator(context, SmartCapturePlaybackEngine(pushFrame))
    private var lastPoll = 0L

    @Volatile private var builtInArtist: String = ""
    @Volatile private var builtInTitle: String = ""
    @Volatile private var builtInDurationMs: Long = 0L
    @Volatile private var builtInPositionMs: Long = 0L
    @Volatile private var builtInUpdatedAtMs: Long = 0L
    @Volatile private var builtInPlaying: Boolean = false

    fun updateIntegratedTrack(artist: String?, title: String?, durationMs: Long, positionMs: Long, playing: Boolean) {
        builtInArtist = artist.orEmpty()
        builtInTitle = title.orEmpty()
        builtInDurationMs = durationMs.coerceAtLeast(0L)
        builtInPositionMs = positionMs.coerceAtLeast(0L)
        builtInUpdatedAtMs = SystemClock.elapsedRealtime()
        builtInPlaying = playing
    }

    fun isBuiltInTrackPlaying(): Boolean = builtInPlaying && builtInTitle.isNotBlank()

    fun tick(config: AudioProcessor.VisualizerConfig, device: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPoll < 250) return
        lastPoll = now

        // 1. Prefer Glyphix's own integrated music player when it is actively playing
        //    (works immediately without requiring Android Notification Listener permission).
        if (builtInPlaying && builtInTitle.isNotBlank() && builtInDurationMs > 0L) {
            val elapsed = (now - builtInUpdatedAtMs).coerceAtLeast(0L)
            val pos = (builtInPositionMs + elapsed).coerceIn(0L, builtInDurationMs)
            orchestrator.onSongChanged(
                artist = builtInArtist.ifBlank { "Unknown" },
                title = builtInTitle,
                durationMs = builtInDurationMs,
                startPositionMs = pos,
                config = config,
                deviceType = device,
                audioSessionId = 0,
            )
            orchestrator.updatePlayback(pos, true, 1f)
            return
        }

        // 2. Otherwise inspect active system MediaSessions (Spotify, YT Music, Apple Music, etc.)
        try {
            val controllers = manager?.getActiveSessions(component).orEmpty()
            val controller = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: controllers.firstOrNull()
            val metadata = controller?.metadata
            val state = controller?.playbackState
            val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
            val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (title.isBlank() || artist.isBlank() || duration <= 0 || state == null || state.position < 0) {
                orchestrator.onPlaybackStopped()
                return
            }
            val playing = state.state == PlaybackState.STATE_PLAYING
            val speed = if (state.playbackSpeed > 0f) state.playbackSpeed else 1f
            val elapsed = if (playing && state.lastPositionUpdateTime > 0) (now - state.lastPositionUpdateTime).coerceAtLeast(0) else 0L
            val position = (state.position + (elapsed * speed).toLong()).coerceIn(0, duration)
            orchestrator.onSongChanged(artist, title, duration, position, config, device, 0)
            orchestrator.updatePlayback(position, playing, speed)
        } catch (_: SecurityException) {
            // Notification access is optional; live audio fallback remains active.
            orchestrator.onPlaybackStopped()
        }
    }

    fun isDatabasePlayback() = orchestrator.isDatabasePlayback()
    fun statusDescription(hasLiveAudio: Boolean) = orchestrator.statusDescription(hasLiveAudio, isBuiltInTrackPlaying())
    fun recordLiveFrame(magnitudes: FloatArray) = orchestrator.recordLiveFrame(magnitudes)
    fun stop() = orchestrator.onPlaybackStopped()
    fun close() = orchestrator.close()
}
