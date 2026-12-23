// SPDX-License-Identifier: GPL-3.0-only
package com.glyphix.app.music

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.eygraber.uri.toKmpUriOrNull
import com.glyphix.app.logic.AutoPresetEngine
import com.glyphix.app.service.AudioCaptureService
import com.glyphix.app.ui.MainViewModel
import com.maxrave.domain.data.model.intent.GenericIntent
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.domain.mediaservice.handler.PlayerEvent
import com.maxrave.domain.mediaservice.handler.ToastType
import com.maxrave.media3.audio.GlyphixPcmBridge
import com.maxrave.media3.di.setServiceActivitySession
import com.maxrave.media3.di.startService
import com.maxrave.simpmusic.App as SimpMusicApp
import com.maxrave.simpmusic.viewModel.SharedViewModel
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.JusPlayerEmbeddedHost
import moe.rukamori.archivetune.JusPlayerEntryPoint
import moe.rukamori.archivetune.JusPlayerHostBridge
import moe.rukamori.archivetune.playback.MusicService as JusPlayerMusicService
import moe.rukamori.archivetune.playback.PlayerConnection
import org.koin.core.context.loadKoinModules
import org.koin.core.context.unloadKoinModules
import org.koin.dsl.module
import org.koin.mp.KoinPlatform.getKoin

/**
 * Seamless dual-engine MusicFeature orchestrating:
 *  - Primary: JusPlayer (shubh72010/Greeny-Goblins) with direct ExoPlayer PCM tee
 *  - Fallback / Switchable: SimpMusic (maxrave-dev/SimpMusic) with instant failover & track handoff
 */
class NativeMusicFeature(
    private val app: Application,
) : MusicFeature {

    companion object {
        private const val TAG = "GlyphixDualMusic"
        private const val PREFS_NAME = "glyphix_music_engine_prefs"
        private const val KEY_ACTIVE_ENGINE = "active_engine"
        private const val KEY_AUTO_FAILOVER = "auto_failover_enabled"
    }

    private val prefs by lazy { app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private val _activeEngine = MutableStateFlow(
        runCatching {
            MusicEngine.valueOf(prefs.getString(KEY_ACTIVE_ENGINE, MusicEngine.JUSPLAYER.name) ?: MusicEngine.JUSPLAYER.name)
        }.getOrDefault(MusicEngine.JUSPLAYER),
    )
    override val activeEngine: StateFlow<MusicEngine> = _activeEngine.asStateFlow()

    private val _autoFailoverEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_FAILOVER, true))
    override val autoFailoverEnabled: StateFlow<Boolean> = _autoFailoverEnabled.asStateFlow()

    private val _activeIssue = MutableStateFlow<MusicEngineIssue?>(null)
    override val activeIssue: StateFlow<MusicEngineIssue?> = _activeIssue.asStateFlow()

    // SimpMusic Koin graph
    private val simpHandler: MediaPlayerHandler by lazy { getKoin().get() }
    private val simpViewModel: SharedViewModel by lazy { getKoin().get() }

    // JusPlayer Hilt entry point & live PlayerConnection
    private val jusEntryPoint: JusPlayerEntryPoint by lazy {
        EntryPointAccessors.fromApplication(app, JusPlayerEntryPoint::class.java)
    }
    private val _jusPlayerConnection = MutableStateFlow<PlayerConnection?>(null)
    private val _jusOpenLoginCounter = MutableStateFlow(0)
    private val _jusSearchRequest = MutableStateFlow<Pair<Int, String>?>(null)

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var simpMetadataJob: Job? = null
    private var jusMetadataJob: Job? = null
    private var jusIssueJob: Job? = null

    private var owner: ComponentActivity? = null
    private var openMusic: (() -> Unit)? = null
    private var activityModule: org.koin.core.module.Module? = null
    private var simpBinding: ServiceConnection? = null
    private var jusBinding: ServiceConnection? = null
    private var simpServiceStarted = false
    private var jusServiceBound = false

    private fun ensureJusPlayerBound(activity: ComponentActivity) {
        if (jusServiceBound) return
        jusServiceBound = true
        val jpConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val binder = service as? JusPlayerMusicService.MusicBinder ?: return
                val connection = PlayerConnection(
                    context = activity,
                    binder = binder,
                    database = jusEntryPoint.database(),
                    uiScope = activity.lifecycleScope,
                )
                _jusPlayerConnection.value = connection
                observeJusPlayerMetadata(activity.applicationContext, connection)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                _jusPlayerConnection.value?.dispose()
                _jusPlayerConnection.value = null
                jusServiceBound = false
            }
        }
        jusBinding = jpConnection
        runCatching {
            activity.bindService(
                Intent(activity, JusPlayerMusicService::class.java),
                jpConnection,
                Context.BIND_AUTO_CREATE,
            )
        }.onFailure {
            jusServiceBound = false
            Log.w(TAG, "Unable to bind JusPlayer MusicService", it)
        }
    }

    private fun ensureSimpMusicBound(activity: ComponentActivity) {
        if (simpServiceStarted) return
        simpServiceStarted = true
        val smConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                setServiceActivitySession(activity, com.glyphix.app.ui.MainActivity::class.java, binder)
                simpViewModel.isServiceRunning = true
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                simpViewModel.isServiceRunning = false
                simpServiceStarted = false
            }
        }
        simpBinding = smConnection
        simpHandler.pushPlayerError = { error -> simpViewModel.makeToast(error.message ?: error.errorCodeName) }
        simpHandler.showToast = { type ->
            simpViewModel.makeToast(
                when (type) {
                    is ToastType.ExplicitContent -> "Explicit content is blocked by your music settings."
                    is ToastType.PlayerError -> type.error
                    is ToastType.SponsorBlockSkip -> "Skipped ${type.category}"
                },
            )
        }
        observeSimpMusicMetadata(activity.applicationContext)
        runCatching { startService(activity, smConnection) }
            .onFailure {
                simpServiceStarted = false
                Log.w(TAG, "Unable to start SimpMusic service", it)
            }
        runCatching { simpViewModel.runSmartDownloadsIfDue() }
    }

    override fun attach(activity: ComponentActivity, onOpenMusic: () -> Unit) {
        owner = activity
        openMusic = onOpenMusic
        JusPlayerHostBridge.hostActivityClass = activity.javaClass

        // Wire direct PCM taps from BOTH engines; only the active engine submits frames
        JusPlayerHostBridge.pcmSink = { samples, rate ->
            if (_activeEngine.value == MusicEngine.JUSPLAYER) {
                AudioCaptureService.sInstance?.submitIntegratedMusicPcm(samples, rate)
            }
        }
        GlyphixPcmBridge.sink = { samples, rate ->
            if (_activeEngine.value == MusicEngine.SIMPMUSIC) {
                AudioCaptureService.sInstance?.submitIntegratedMusicPcm(samples, rate)
            }
        }

        // Wire JusPlayer PlaybackError "Switch to SimpMusic" button directly to our switcher
        JusPlayerHostBridge.onRequestSwitchToSimpMusic = { query ->
            val handoff = query?.takeIf { it.isNotBlank() } ?: currentJusPlayerTrackQuery()
            selectEngine(MusicEngine.SIMPMUSIC, carryTrackQuery = handoff)
            openMusic?.invoke()
        }

        // Register activity in Koin once so SimpMusic is ready whenever needed
        activityModule = module { single<ComponentActivity> { activity } }.also { loadKoinModules(it) }
        observeJusPlayerHealth()

        // Bind ONLY the active engine at startup to keep cold start fast and avoid dual-MediaSession contention;
        // the standby engine binds on demand when the user switches or failover triggers.
        when (_activeEngine.value) {
            MusicEngine.JUSPLAYER -> ensureJusPlayerBound(activity)
            MusicEngine.SIMPMUSIC -> ensureSimpMusicBound(activity)
        }
        onIntent(activity.intent)
    }

    private fun observeJusPlayerMetadata(applicationContext: Context, connection: PlayerConnection) {
        jusMetadataJob?.cancel()
        jusMetadataJob = applicationScope.launch {
            combine(
                connection.service.currentMediaMetadata,
                connection.isPlaying,
            ) { meta, playing -> meta to playing }.collectLatest { (meta, playing) ->
                if (_activeEngine.value != MusicEngine.JUSPLAYER) return@collectLatest
                if (meta != null && AudioCaptureService.sInstance?.captureSource == AudioCaptureService.CaptureSource.SIMPMUSIC) {
                    AutoPresetEngine.getInstance().updateMediaMetadata(
                        meta.title,
                        meta.artists.joinToString(", ") { it.name },
                        meta.album?.title,
                        null,
                    )
                }
                if (playing && meta?.thumbnailUrl != null) {
                    val artwork = loadArtworkBitmap(applicationContext, meta.thumbnailUrl)
                    MainViewModel.instance?.setMusicArtwork(artwork)
                }
            }
        }
    }

    private fun observeSimpMusicMetadata(applicationContext: Context) {
        if (simpMetadataJob?.isActive == true) return
        simpMetadataJob = applicationScope.launch {
            combine(
                simpHandler.nowPlayingState,
                simpHandler.controlState.map { it.isPlaying }.distinctUntilChanged(),
            ) { track, playing -> track to playing }.collectLatest { (track, playing) ->
                if (_activeEngine.value != MusicEngine.SIMPMUSIC) return@collectLatest
                val metadata = track.mediaItem.metadata
                if (AudioCaptureService.sInstance?.captureSource == AudioCaptureService.CaptureSource.SIMPMUSIC) {
                    AutoPresetEngine.getInstance().updateMediaMetadata(
                        metadata.title,
                        metadata.artist,
                        metadata.albumTitle,
                        null,
                    )
                }
                if (playing) {
                    val artwork = loadArtworkBitmap(applicationContext, metadata.artworkUri)
                    MainViewModel.instance?.setMusicArtwork(artwork)
                }
            }
        }
    }

    private fun observeJusPlayerHealth() {
        if (jusIssueJob?.isActive == true) return
        jusIssueJob = applicationScope.launch {
            JusPlayerHostBridge.playbackIssue.collectLatest { issue ->
                if (issue == null) {
                    if (_activeIssue.value?.engine == MusicEngine.JUSPLAYER) {
                        _activeIssue.value = null
                    }
                    return@collectLatest
                }
                if (_activeEngine.value != MusicEngine.JUSPLAYER) return@collectLatest
                _activeIssue.value = MusicEngineIssue(
                    engine = MusicEngine.JUSPLAYER,
                    title = issue.title,
                    artist = issue.artist,
                    message = issue.message,
                    timestampMs = issue.timestampMs,
                )
                // Auto-failover on repeated failures so playback stays resilient
                if (_autoFailoverEnabled.value && issue.consecutiveCount >= 2) {
                    val query = listOfNotNull(issue.title, issue.artist).joinToString(" ").trim()
                    selectEngine(MusicEngine.SIMPMUSIC, carryTrackQuery = query.ifBlank { null })
                    Toast.makeText(
                        app,
                        "JusPlayer hit a playback error — switched seamlessly to SimpMusic",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private suspend fun loadArtworkBitmap(context: Context, data: Any?): android.graphics.Bitmap? {
        if (data == null) return null
        return try {
            context.imageLoader.execute(
                ImageRequest.Builder(context)
                    .data(data)
                    .size(256)
                    .allowHardware(false)
                    .build(),
            ).image?.toBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Artwork load skipped", error)
            null
        }
    }

    private fun currentJusPlayerTrackQuery(): String? {
        val meta = _jusPlayerConnection.value?.service?.currentMediaMetadata?.value ?: return null
        return listOfNotNull(
            meta.title.takeIf { it.isNotBlank() },
            meta.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() },
        ).joinToString(" ").trim().takeIf { it.isNotBlank() }
    }

    private fun currentSimpMusicTrackQuery(): String? {
        val meta = simpHandler.nowPlayingState.value.mediaItem.metadata
        return listOfNotNull(
            meta.title?.takeIf { it.isNotBlank() },
            meta.artist?.takeIf { it.isNotBlank() },
        ).joinToString(" ").trim().takeIf { it.isNotBlank() }
    }

    override fun selectEngine(engine: MusicEngine, carryTrackQuery: String?) {
        val previous = _activeEngine.value
        if (previous == engine) {
            if (!carryTrackQuery.isNullOrBlank()) {
                handoffQueryToEngine(engine, carryTrackQuery)
            }
            return
        }

        // Pause outgoing engine cleanly so audio sources never overlap
        if (previous == MusicEngine.JUSPLAYER) {
            runCatching { _jusPlayerConnection.value?.player?.pause() }
        } else {
            applicationScope.launch {
                if (simpHandler.controlState.value.isPlaying) {
                    runCatching { simpHandler.onPlayerEvent(PlayerEvent.PlayPause) }
                }
            }
        }

        _activeEngine.value = engine
        _activeIssue.value = null
        JusPlayerHostBridge.clearPlaybackIssue()
        prefs.edit { putString(KEY_ACTIVE_ENGINE, engine.name) }
        owner?.let { act ->
            when (engine) {
                MusicEngine.JUSPLAYER -> ensureJusPlayerBound(act)
                MusicEngine.SIMPMUSIC -> ensureSimpMusicBound(act)
            }
        }
        onSourceSelected()

        if (!carryTrackQuery.isNullOrBlank()) {
            handoffQueryToEngine(engine, carryTrackQuery)
        }
    }

    private fun handoffQueryToEngine(engine: MusicEngine, query: String) {
        when (engine) {
            MusicEngine.JUSPLAYER -> {
                val nextId = (_jusSearchRequest.value?.first ?: 0) + 1
                _jusSearchRequest.value = nextId to query
            }
            MusicEngine.SIMPMUSIC -> {
                // Deliver YouTube Music search URI to SimpMusic so user lands right on the track
                val searchUri = "https://music.youtube.com/search?q=${android.net.Uri.encode(query)}".toUri()
                runCatching {
                    simpViewModel.setIntent(GenericIntent(Intent.ACTION_VIEW, searchUri.toKmpUriOrNull(), null))
                }
            }
        }
    }

    override fun setAutoFailover(enabled: Boolean) {
        _autoFailoverEnabled.value = enabled
        prefs.edit { putBoolean(KEY_AUTO_FAILOVER, enabled) }
    }

    override fun dismissIssue() {
        _activeIssue.value = null
        JusPlayerHostBridge.clearPlaybackIssue()
    }

    override fun openYouTubeMusicLogin() {
        openMusic?.invoke()
        if (_activeEngine.value == MusicEngine.JUSPLAYER) {
            _jusOpenLoginCounter.value += 1
        }
    }

    override fun detach(activity: ComponentActivity) {
        if (owner !== activity) return
        jusBinding?.let {
            try { activity.unbindService(it) } catch (_: IllegalArgumentException) {}
        }
        jusBinding = null
        jusServiceBound = false
        _jusPlayerConnection.value?.dispose()
        _jusPlayerConnection.value = null

        simpBinding?.let {
            try { activity.unbindService(it) } catch (_: IllegalArgumentException) {}
        }
        simpBinding = null
        simpServiceStarted = false
        activityModule?.let { unloadKoinModules(it) }
        activityModule = null
        owner = null
        openMusic = null
    }

    override fun onSourceSelected() {
        when (_activeEngine.value) {
            MusicEngine.JUSPLAYER -> {
                val meta = _jusPlayerConnection.value?.service?.currentMediaMetadata?.value ?: return
                AutoPresetEngine.getInstance().updateMediaMetadata(
                    meta.title,
                    meta.artists.joinToString(", ") { it.name },
                    meta.album?.title,
                    null,
                )
            }
            MusicEngine.SIMPMUSIC -> {
                val meta = simpHandler.nowPlayingState.value.mediaItem.metadata
                AutoPresetEngine.getInstance().updateMediaMetadata(
                    meta.title,
                    meta.artist,
                    meta.albumTitle,
                    null,
                )
            }
        }
    }

    override fun onIntent(intent: Intent) {
        if (intent.action == "androidx.car.app.media.action.SHOW_MEDIA_PLAYBACK" ||
            intent.getBooleanExtra(JusPlayerHostBridge.EXTRA_OPEN_MUSIC, false)
        ) {
            openMusic?.invoke()
            return
        }
        val data = intent.data ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.toUri() ?: return
        if (data.scheme == "glyphix") return
        openMusic?.invoke()
        if (_activeEngine.value == MusicEngine.SIMPMUSIC) {
            simpViewModel.setIntent(GenericIntent(intent.action, data.toKmpUriOrNull(), intent.type))
        }
    }

    @Composable
    override fun Screen(modifier: Modifier) {
        val engine by activeEngine.collectAsStateWithLifecycle()
        val issue by activeIssue.collectAsStateWithLifecycle()
        val jpConnection by _jusPlayerConnection.collectAsStateWithLifecycle()
        val openLoginReq by _jusOpenLoginCounter.collectAsStateWithLifecycle()
        val searchReq by _jusSearchRequest.collectAsStateWithLifecycle()
        val hostActivity = owner

        Column(modifier = modifier.fillMaxSize()) {
            // Sleek Nothing-style dual-engine switcher bar
            DualEngineSwitchBar(
                activeEngine = engine,
                hasIssue = issue != null,
                onSelectEngine = { target ->
                    val carry = if (target == MusicEngine.SIMPMUSIC) currentJusPlayerTrackQuery() else currentSimpMusicTrackQuery()
                    selectEngine(target, carryTrackQuery = carry)
                },
            )

            // Non-intrusive failover banner whenever JusPlayer reports a playback/stream issue
            AnimatedVisibility(
                visible = issue != null && engine == MusicEngine.JUSPLAYER,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                issue?.let { currentIssue ->
                    FailoverRecoveryBanner(
                        issue = currentIssue,
                        onSwitchToSimpMusic = {
                            val query = listOfNotNull(currentIssue.title, currentIssue.artist).joinToString(" ").trim()
                            selectEngine(MusicEngine.SIMPMUSIC, carryTrackQuery = query.ifBlank { null })
                        },
                        onDismiss = { dismissIssue() },
                    )
                }
            }

            // Native full-featured embedded music UI (JusPlayer primary <-> SimpMusic fallback)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Crossfade(targetState = engine, label = "music_engine_crossfade") { active ->
                    when (active) {
                        MusicEngine.JUSPLAYER -> {
                            if (hostActivity != null) {
                                JusPlayerEmbeddedHost(
                                    hostActivity = hostActivity,
                                    database = jusEntryPoint.database(),
                                    downloadUtil = jusEntryPoint.downloadUtil(),
                                    syncUtils = jusEntryPoint.syncUtils(),
                                    playerConnection = jpConnection,
                                    inheritHostTheme = true,
                                    openLoginRequest = openLoginReq,
                                    searchQueryRequest = searchReq,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        MusicEngine.SIMPMUSIC -> {
                            SimpMusicApp(
                                viewModel = simpViewModel,
                                inheritHostTheme = true,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    override fun Player(modifier: Modifier, onOpenMusic: () -> Unit) {
        val engine by activeEngine.collectAsStateWithLifecycle()
        when (engine) {
            MusicEngine.JUSPLAYER -> JusPlayerMiniBar(modifier, onOpenMusic)
            MusicEngine.SIMPMUSIC -> SimpMusicMiniBar(modifier, onOpenMusic)
        }
    }

    @Composable
    private fun JusPlayerMiniBar(modifier: Modifier, onOpenMusic: () -> Unit) {
        val connection by _jusPlayerConnection.collectAsStateWithLifecycle()
        val conn = connection ?: return
        val metadata by conn.service.currentMediaMetadata.collectAsStateWithLifecycle()
        val isPlaying by conn.isPlaying.collectAsStateWithLifecycle()
        val canPrev by conn.canSkipPrevious.collectAsStateWithLifecycle()
        val canNext by conn.canSkipNext.collectAsStateWithLifecycle()
        val meta = metadata ?: return

        UnifiedMiniPlayerSurface(
            modifier = modifier,
            title = meta.title,
            artist = meta.artists.joinToString(", ") { it.name },
            artworkUrl = meta.thumbnailUrl,
            engineBadge = "JP",
            isPlaying = isPlaying,
            canPrevious = canPrev,
            canNext = canNext,
            onOpenMusic = onOpenMusic,
            onPrevious = { conn.seekToPrevious() },
            onPlayPause = {
                if (conn.player.isPlaying) {
                    conn.player.pause()
                } else {
                    conn.player.play()
                }
            },
            onNext = { conn.seekToNext() },
            onQuickSwitchEngine = {
                selectEngine(MusicEngine.SIMPMUSIC, carryTrackQuery = currentJusPlayerTrackQuery())
                onOpenMusic()
            },
        )
    }

    @Composable
    private fun SimpMusicMiniBar(modifier: Modifier, onOpenMusic: () -> Unit) {
        val track by simpHandler.nowPlayingState.collectAsStateWithLifecycle()
        val controls by simpHandler.controlState.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        if (track.mediaItem.mediaId.isBlank()) return

        UnifiedMiniPlayerSurface(
            modifier = modifier,
            title = track.mediaItem.metadata.title.orEmpty(),
            artist = track.mediaItem.metadata.artist.orEmpty(),
            artworkUrl = track.mediaItem.metadata.artworkUri,
            engineBadge = "SM",
            isPlaying = controls.isPlaying,
            canPrevious = controls.isPreviousAvailable,
            canNext = controls.isNextAvailable,
            onOpenMusic = onOpenMusic,
            onPrevious = { scope.launch { simpHandler.onPlayerEvent(PlayerEvent.Previous) } },
            onPlayPause = { scope.launch { simpHandler.onPlayerEvent(PlayerEvent.PlayPause) } },
            onNext = { scope.launch { simpHandler.onPlayerEvent(PlayerEvent.Next) } },
            onQuickSwitchEngine = {
                selectEngine(MusicEngine.JUSPLAYER, carryTrackQuery = currentSimpMusicTrackQuery())
                onOpenMusic()
            },
        )
    }
}

@Composable
private fun DualEngineSwitchBar(
    activeEngine: MusicEngine,
    hasIssue: Boolean,
    onSelectEngine: (MusicEngine) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MusicEngine.entries.forEach { engine ->
                    val selected = engine == activeEngine
                    Surface(
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .clickable { onSelectEngine(engine) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            engine == MusicEngine.JUSPLAYER && hasIssue -> MaterialTheme.colorScheme.error
                                            selected -> MaterialTheme.colorScheme.onPrimary
                                            else -> MaterialTheme.colorScheme.outline
                                        },
                                    ),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = engine.displayName,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 12.sp,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FailoverRecoveryBanner(
    issue: MusicEngineIssue,
    onSwitchToSimpMusic: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "JusPlayer playback hiccup",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
                Text(
                    text = issue.message,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(
                onClick = onSwitchToSimpMusic,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text("Use SimpMusic", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun UnifiedMiniPlayerSurface(
    modifier: Modifier,
    title: String,
    artist: String,
    artworkUrl: Any?,
    engineBadge: String,
    isPlaying: Boolean,
    canPrevious: Boolean,
    canNext: Boolean,
    onOpenMusic: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onQuickSwitchEngine: () -> Unit,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onOpenMusic),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (artworkUrl != null) {
                AsyncImage(
                    model = artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Text(
                            text = engineBadge,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                    Text(
                        text = title.ifBlank { "Playing" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
                Text(
                    text = artist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onQuickSwitchEngine, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = "Switch Music Engine", modifier = Modifier.size(18.dp))
            }
            IconButton(enabled = canPrevious, onClick = onPrevious, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous track")
            }
            IconButton(onClick = onPlayPause, modifier = Modifier.size(38.dp)) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                )
            }
            IconButton(enabled = canNext, onClick = onNext, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next track")
            }
        }
    }
}
