// SPDX-License-Identifier: GPL-3.0-only
package com.glyphix.app.music

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.glyphix.app.logic.AutoPresetEngine
import com.glyphix.app.service.AudioCaptureService
import com.glyphix.app.ui.MainViewModel
import com.maxrave.common.Config
import com.maxrave.domain.data.model.browse.album.Track
import com.maxrave.domain.data.model.searchResult.songs.Album as SimpAlbum
import com.maxrave.domain.data.model.searchResult.songs.Artist as SimpArtist
import com.maxrave.domain.data.model.searchResult.songs.Thumbnail as SimpThumbnail
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.domain.mediaservice.handler.PlayerEvent
import com.maxrave.domain.mediaservice.handler.PlaylistType
import com.maxrave.domain.mediaservice.handler.QueueData
import com.maxrave.domain.mediaservice.handler.SimpleMediaState
import com.maxrave.domain.repository.AccountRepository
import com.maxrave.domain.repository.HomeRepository
import com.maxrave.domain.repository.SearchRepository
import com.maxrave.domain.utils.Resource
import com.maxrave.media3.audio.GlyphixPcmBridge
import com.maxrave.media3.di.setServiceActivitySession
import com.maxrave.media3.di.startService
import com.maxrave.simpmusic.viewModel.SharedViewModel
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.JusPlayerEntryPoint
import moe.rukamori.archivetune.JusPlayerHostBridge
import moe.rukamori.archivetune.extensions.metadata
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.MusicService as JusPlayerMusicService
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.playback.queues.YouTubeQueue
import org.koin.core.context.loadKoinModules
import org.koin.core.context.unloadKoinModules
import org.koin.dsl.module
import org.koin.mp.KoinPlatform.getKoin

/**
 * Unified, lightweight dual-engine MusicFeature orchestrating:
 *  - Primary: JusPlayer (shubh72010/Greeny-Goblins) real playback & YouTube Music engine
 *  - Fallback / Switchable: SimpMusic (maxrave-dev/SimpMusic) real playback & YouTube Music engine
 *  - Shared Unified Google Sign-In synced automatically to BOTH engines + Glyphix profile
 *  - Native Nothing-style GlyphixMusicScreen (zero foreign UI shells, zero promo popups, zero raw error toasts)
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
    private val pendingSharedVideo = MutableStateFlow<String?>(null)
    override val activeIssue: StateFlow<MusicEngineIssue?> = _activeIssue.asStateFlow()

    // Koin services for SimpMusic backend (loaded lazily so cold startup stays instant)
    private val simpHandler: MediaPlayerHandler by lazy { getKoin().get() }
    private val simpViewModel: SharedViewModel by lazy { getKoin().get() }
    private val simpDataStore: DataStoreManager by lazy { getKoin().get() }
    private val simpAccountRepo: AccountRepository by lazy { getKoin().get() }
    private val simpHomeRepo: HomeRepository by lazy { getKoin().get() }
    private val simpSearchRepo: SearchRepository by lazy { getKoin().get() }

    // Unified Google Sign-In manager shared across Glyphix, JusPlayer, and SimpMusic
    private val googleAuth by lazy {
        UnifiedGoogleAuthManager(
            context = app,
            simpDataStore = { simpDataStore },
            simpAccountRepo = { simpAccountRepo },
        )
    }
    override val googleAccount: StateFlow<UnifiedGoogleAccount>
        get() = googleAuth.account

    // JusPlayer Hilt entry point & live PlayerConnection
    private val jusEntryPoint: JusPlayerEntryPoint by lazy {
        EntryPointAccessors.fromApplication(app, JusPlayerEntryPoint::class.java)
    }
    private val _jusPlayerConnection = MutableStateFlow<PlayerConnection?>(null)

    // Unified Music UI State
    private val _playbackState = MutableStateFlow(UnifiedPlaybackState())
    private val _shelves = MutableStateFlow<List<UnifiedShelf>>(emptyList())
    private val _isHomeLoading = MutableStateFlow(false)
    private val _homeError = MutableStateFlow<String?>(null)
    private val _searchQuery = MutableStateFlow("")
    private val _searchResults = MutableStateFlow<List<UnifiedTrack>>(emptyList())
    private val _isSearching = MutableStateFlow(false)
    private val _libraryTracks = MutableStateFlow<List<UnifiedTrack>>(emptyList())

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var simpMetadataJob: Job? = null
    private var jusMetadataJob: Job? = null
    private var jusIssueJob: Job? = null
    private var libraryJob: Job? = null
    private var searchJob: Job? = null
    private var homeJob: Job? = null
    private var positionTickerJob: Job? = null

    @Volatile private var lastRequestedTrack: UnifiedTrack? = null
    @Volatile private var pendingTrackForJusPlayer: UnifiedTrack? = null
    @Volatile private var pendingTrackForSimpMusic: UnifiedTrack? = null
    @Volatile private var lastFailoverTrackId: String? = null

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
                observeJusPlayerState(activity.applicationContext, connection)
                pendingTrackForJusPlayer?.let { track ->
                    pendingTrackForJusPlayer = null
                    applicationScope.launch {
                        delay(350)
                        if (_activeEngine.value == MusicEngine.JUSPLAYER) {
                            playTrackOnJusPlayer(track, listOf(track))
                        }
                    }
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                _jusPlayerConnection.value?.dispose()
                _jusPlayerConnection.value = null
                jusServiceBound = false
            }
        }
        jusBinding = jpConnection
        runCatching {
            check(activity.bindService(
                Intent(activity, JusPlayerMusicService::class.java),
                jpConnection,
                Context.BIND_AUTO_CREATE,
            )) { "JusPlayer service unavailable" }
        }.onFailure {
            jusServiceBound = false
            jusBinding = null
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
                pendingTrackForSimpMusic?.let { track ->
                    pendingTrackForSimpMusic = null
                    playTrackOnSimpMusic(track, listOf(track))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                simpViewModel.isServiceRunning = false
                simpServiceStarted = false
            }
        }
        simpBinding = smConnection
        // Set up optional engine dependencies inside the same failure boundary as service startup.
        runCatching {
        simpHandler.pushPlayerError = { error ->
            Log.w(TAG, "SimpMusic player error: ${error.errorCodeName} / ${error.message}")
            if (_activeEngine.value == MusicEngine.SIMPMUSIC) {
                val track = _playbackState.value.track ?: lastRequestedTrack
                _activeIssue.value = MusicEngineIssue(
                    engine = MusicEngine.SIMPMUSIC,
                    title = track?.title,
                    artist = track?.artist,
                    message = error.message?.takeIf { it.isNotBlank() } ?: "Playback hiccup (${error.errorCodeName})",
                )
            }
        }
        simpHandler.showToast = { type ->
            Log.d(TAG, "SimpMusic status event: $type")
        }
        observeSimpMusicState(activity.applicationContext)
        startService(activity, smConnection)
        }.onFailure {
            simpServiceStarted = false
            simpBinding = null
            Log.w(TAG, "Unable to start SimpMusic service", it)
        }
    }

    override fun attach(activity: ComponentActivity, onOpenMusic: () -> Unit) {
        owner = activity
        openMusic = onOpenMusic
        JusPlayerHostBridge.hostActivityClass = activity.javaClass

        // Wire direct PCM taps from BOTH engines into Glyphix AudioCaptureService (works in Built-in Music AND Smart Source!)
        JusPlayerHostBridge.pcmSink = { samples, rate ->
            if (_activeEngine.value == MusicEngine.JUSPLAYER) {
                AudioCaptureService.sInstance?.submitIntegratedMusicPcm(samples, rate)
            }
        }
        GlyphixPcmBridge.stereoRequested = { com.glyphix.app.logic.worlds.StereoVisualPreview.requested() }
        GlyphixPcmBridge.sink = { samples, rate, left, right ->
            if (_activeEngine.value == MusicEngine.SIMPMUSIC) {
                AudioCaptureService.sInstance?.submitIntegratedMusicPcm(samples, rate, left, right)
            }
        }

        JusPlayerHostBridge.onRequestSwitchToSimpMusic = { _ ->
            switchEngineAndContinue(MusicEngine.SIMPMUSIC)
            openMusic?.invoke()
        }

        activityModule = module { single<ComponentActivity> { activity } }.also { loadKoinModules(it) }
        observeJusPlayerHealth()
        observeLibrary()
        startPositionTicker()

        // Initialize unified Google auth reconciliation
        googleAuth

        // Bind only the active engine at startup for snappy cold launch
        when (_activeEngine.value) {
            MusicEngine.JUSPLAYER -> ensureJusPlayerBound(activity)
            MusicEngine.SIMPMUSIC -> ensureSimpMusicBound(activity)
        }
        onIntent(activity.intent)
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = applicationScope.launch {
            while (true) {
                delay(500)
                val engine = _activeEngine.value
                if (engine == MusicEngine.JUSPLAYER) {
                    val conn = _jusPlayerConnection.value
                    val player = conn?.player
                    if (player != null) {
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        val dur = player.duration.takeIf { it > 0L } ?: (_playbackState.value.track?.durationSec?.times(1000L) ?: 0L)
                        val playing = player.isPlaying
                        val buffering = player.playbackState == Player.STATE_BUFFERING
                        if (_playbackState.value.positionMs != pos || _playbackState.value.durationMs != dur || _playbackState.value.isBuffering != buffering) {
                            _playbackState.value = _playbackState.value.copy(
                                positionMs = pos,
                                durationMs = dur,
                                isPlaying = playing,
                                isBuffering = buffering,
                            )
                        }
                        val t = _playbackState.value.track
                        if (t != null) {
                            AudioCaptureService.sInstance?.updateIntegratedMusicMetadata(
                                t.artist, t.title, dur, pos, playing,
                            )
                        }
                    }
                } else if (simpServiceStarted) {
                    val pos = runCatching { simpHandler.getProgress() }.getOrDefault(0L).coerceAtLeast(0L)
                    val dur = runCatching { simpHandler.getPlayerDuration() }.getOrDefault(0L).coerceAtLeast(0L)
                    val playing = simpHandler.controlState.value.isPlaying
                    if (_playbackState.value.positionMs != pos || _playbackState.value.durationMs != dur) {
                        _playbackState.value = _playbackState.value.copy(
                            positionMs = pos,
                            durationMs = dur,
                        )
                    }
                    val t = _playbackState.value.track
                    if (t != null) {
                        AudioCaptureService.sInstance?.updateIntegratedMusicMetadata(
                            t.artist, t.title, dur, pos, playing,
                        )
                    }
                }
            }
        }
    }

    private fun observeLibrary() {
        libraryJob?.cancel()
        libraryJob = applicationScope.launch(Dispatchers.IO) {
            runCatching {
                combine(
                    jusEntryPoint.database().likedSongsByRowIdAsc(),
                    jusEntryPoint.database().songsByRowIdAsc(),
                ) { liked, all ->
                    (liked + all).distinctBy { it.song.id }.take(60).map { s ->
                        UnifiedTrack(
                            id = s.song.id,
                            title = s.song.title,
                            artist = s.artists.joinToString(", ") { it.name },
                            album = s.album?.title,
                            artworkUrl = s.song.thumbnailUrl,
                            durationSec = s.song.duration.coerceAtLeast(0),
                        )
                    }
                }.collectLatest { _libraryTracks.value = it }
            }.onFailure { Log.w(TAG, "Library observer skipped", it) }
        }
    }

    private fun observeJusPlayerState(applicationContext: Context, connection: PlayerConnection) {
        jusMetadataJob?.cancel()
        jusMetadataJob = applicationScope.launch {
            combine(
                connection.service.currentMediaMetadata,
                connection.isPlaying,
                connection.playbackState,
                connection.queueWindows,
                connection.currentWindowIndex,
            ) { meta, playing, pbState, windows, winIdx ->
                Triple(meta, playing to (pbState == Player.STATE_BUFFERING), windows to winIdx)
            }.collectLatest { (meta, playPair, queuePair) ->
                if (_activeEngine.value != MusicEngine.JUSPLAYER) return@collectLatest
                val (playing, buffering) = playPair
                val (windows, winIdx) = queuePair
                val track = meta?.let {
                    UnifiedTrack(
                        id = it.id,
                        title = it.title,
                        artist = it.artists.joinToString(", ") { a -> a.name },
                        album = it.album?.title,
                        artworkUrl = it.thumbnailUrl,
                        durationSec = it.duration.coerceAtLeast(0),
                    )
                }
                val queueTracks = windows.mapNotNull { w ->
                    val m = w.mediaItem.metadata ?: return@mapNotNull null
                    UnifiedTrack(
                        id = m.id,
                        title = m.title,
                        artist = m.artists.joinToString(", ") { a -> a.name },
                        album = m.album?.title,
                        artworkUrl = m.thumbnailUrl,
                        durationSec = m.duration.coerceAtLeast(0),
                    )
                }
                val lyrics = meta?.id?.let { id ->
                    withContext(Dispatchers.IO) {
                        runCatching { jusEntryPoint.database().lyrics(id).firstOrNull()?.lyrics }.getOrNull()
                    }
                }
                val durMs = connection.player.duration.takeIf { it > 0L } ?: ((track?.durationSec ?: 0) * 1000L)
                val posMs = connection.player.currentPosition.coerceAtLeast(0L)
                _playbackState.value = UnifiedPlaybackState(
                    track = track,
                    isPlaying = playing,
                    isBuffering = buffering,
                    positionMs = posMs,
                    durationMs = durMs,
                    isLiked = meta?.liked == true,
                    canPrevious = connection.canSkipPrevious.value,
                    canNext = connection.canSkipNext.value,
                    queue = queueTracks,
                    currentQueueIndex = winIdx,
                    lyrics = lyrics,
                )
                if (track != null) {
                    lastRequestedTrack = track
                    if (playing) {
                        _activeIssue.value = null
                        lastFailoverTrackId = null
                    }
                    AutoPresetEngine.getInstance().updateMediaMetadata(track.title, track.artist, track.album, null)
                    AudioCaptureService.sInstance?.updateIntegratedMusicMetadata(
                        track.artist, track.title, durMs, posMs, playing,
                    )
                    if (playing && !track.artworkUrl.isNullOrBlank()) {
                        val artwork = loadArtworkBitmap(applicationContext, track.artworkUrl)
                        MainViewModel.instance?.setMusicArtwork(artwork)
                    }
                }
            }
        }
    }

    private fun observeSimpMusicState(applicationContext: Context) {
        if (simpMetadataJob?.isActive == true) return
        simpMetadataJob = applicationScope.launch {
            combine(
                simpHandler.nowPlayingState,
                simpHandler.controlState,
                simpHandler.simpleMediaState,
                simpHandler.queueData,
            ) { nowPlaying, controls, mediaState, qData ->
                Pair(nowPlaying to controls, mediaState to qData)
            }.collectLatest { (npCtrl, stateQueue) ->
                if (_activeEngine.value != MusicEngine.SIMPMUSIC) return@collectLatest
                val (nowPlaying, controls) = npCtrl
                val (mediaState, qData) = stateQueue
                val mediaId = nowPlaying.mediaItem.mediaId
                val meta = nowPlaying.mediaItem.metadata
                val track = if (mediaId.isNotBlank()) {
                    UnifiedTrack(
                        id = mediaId,
                        title = meta.title.orEmpty().ifBlank { nowPlaying.track?.title.orEmpty() },
                        artist = meta.artist.orEmpty().ifBlank {
                            nowPlaying.track?.artists?.joinToString(", ") { it.name }.orEmpty()
                        },
                        album = meta.albumTitle,
                        artworkUrl = meta.artworkUri ?: nowPlaying.track?.thumbnails?.lastOrNull()?.url,
                        durationSec = nowPlaying.track?.durationSeconds ?: 0,
                    )
                } else null
                val queueTracks = qData?.data?.listTracks.orEmpty().map { t ->
                    UnifiedTrack(
                        id = t.videoId,
                        title = t.title,
                        artist = t.artists?.joinToString(", ") { it.name }.orEmpty(),
                        album = t.album?.name,
                        artworkUrl = t.thumbnails?.lastOrNull()?.url,
                        durationSec = t.durationSeconds ?: 0,
                    )
                }
                val durMs = runCatching { simpHandler.getPlayerDuration() }.getOrDefault(0L)
                    .takeIf { it > 0L } ?: ((track?.durationSec ?: 0) * 1000L)
                val posMs = runCatching { simpHandler.getProgress() }.getOrDefault(0L).coerceAtLeast(0L)
                val isBuffering = mediaState is SimpleMediaState.Buffering || mediaState is SimpleMediaState.Loading
                _playbackState.value = UnifiedPlaybackState(
                    track = track,
                    isPlaying = controls.isPlaying,
                    isBuffering = isBuffering,
                    positionMs = posMs,
                    durationMs = durMs,
                    isLiked = controls.isLiked,
                    canPrevious = controls.isPreviousAvailable,
                    canNext = controls.isNextAvailable,
                    queue = queueTracks,
                    currentQueueIndex = runCatching { simpHandler.currentOrderIndex() }.getOrDefault(-1),
                    lyrics = null,
                )
                if (track != null) {
                    lastRequestedTrack = track
                    if (controls.isPlaying) {
                        _activeIssue.value = null
                    }
                    AutoPresetEngine.getInstance().updateMediaMetadata(track.title, track.artist, track.album, null)
                    AudioCaptureService.sInstance?.updateIntegratedMusicMetadata(
                        track.artist, track.title, durMs, posMs, controls.isPlaying,
                    )
                    if (controls.isPlaying && !track.artworkUrl.isNullOrBlank()) {
                        val artwork = loadArtworkBitmap(applicationContext, track.artworkUrl)
                        MainViewModel.instance?.setMusicArtwork(artwork)
                    }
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
                val failingTrack = _playbackState.value.track ?: lastRequestedTrack
                // True automatic seamless failover: immediately play the same track on SimpMusic without interrupting the user
                if (_autoFailoverEnabled.value && failingTrack != null && lastFailoverTrackId != failingTrack.id) {
                    lastFailoverTrackId = failingTrack.id
                    Log.w(TAG, "JusPlayer error (${issue.message}) on ${failingTrack.id} — auto-failing over to SimpMusic")
                    switchEngineAndContinue(MusicEngine.SIMPMUSIC, explicitTrack = failingTrack)
                    return@collectLatest
                }
                _activeIssue.value = MusicEngineIssue(
                    engine = MusicEngine.JUSPLAYER,
                    title = issue.title,
                    artist = issue.artist,
                    message = issue.message,
                    timestampMs = issue.timestampMs,
                )
            }
        }
    }

    private fun loadHomeFeed(force: Boolean = false) {
        if (!force && _shelves.value.isNotEmpty()) return
        homeJob?.cancel()
        homeJob = applicationScope.launch {
            _isHomeLoading.value = true
            _homeError.value = null
            val loaded = withContext(Dispatchers.IO) {
                fetchHomeFromJusPlayer().ifEmpty { fetchHomeFromSimpMusic() }
            }
            if (loaded.isNotEmpty()) {
                _shelves.value = loaded
            } else {
                _homeError.value = "Couldn't load recommendations — search any song above"
            }
            _isHomeLoading.value = false
        }
    }

    private suspend fun fetchHomeFromJusPlayer(): List<UnifiedShelf> =
        runCatching {
            val page = YouTube.home().getOrNull() ?: return emptyList()
            page.sections.mapNotNull { section ->
                val tracks = section.items.filterIsInstance<SongItem>().map { item ->
                    UnifiedTrack(
                        id = item.id,
                        title = item.title,
                        artist = item.artists.joinToString(", ") { it.name },
                        album = item.album?.name,
                        artworkUrl = item.thumbnail,
                        durationSec = item.duration ?: 0,
                    )
                }
                if (tracks.isEmpty()) null else UnifiedShelf(section.title, tracks)
            }
        }.getOrElse {
            Log.w(TAG, "JusPlayer home fetch failed, will try SimpMusic", it)
            emptyList()
        }

    private suspend fun fetchHomeFromSimpMusic(): List<UnifiedShelf> =
        runCatching {
            val res = simpHomeRepo.getHomeData(params = null, viewString = "views", songString = "Song").lastOrNull()
            val items = (res as? Resource.Success)?.data?.second.orEmpty()
            items.mapNotNull { homeItem ->
                val tracks = homeItem.contents.filterNotNull().mapNotNull { c ->
                    val vid = c.videoId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    UnifiedTrack(
                        id = vid,
                        title = c.title,
                        artist = c.artists?.joinToString(", ") { it.name }.orEmpty(),
                        album = c.album?.name,
                        artworkUrl = c.thumbnails.lastOrNull()?.url,
                        durationSec = c.durationSeconds ?: 0,
                    )
                }
                if (tracks.isEmpty()) null else UnifiedShelf(homeItem.title, tracks)
            }
        }.getOrElse {
            Log.w(TAG, "SimpMusic home fetch failed", it)
            emptyList()
        }

    private fun performSearch(query: String, immediate: Boolean) {
        _searchQuery.value = query
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        searchJob = applicationScope.launch {
            if (!immediate) delay(320)
            _isSearching.value = true
            val found = withContext(Dispatchers.IO) {
                if (_activeEngine.value == MusicEngine.JUSPLAYER) {
                    searchJusPlayer(trimmed).ifEmpty { searchSimpMusic(trimmed) }
                } else {
                    searchSimpMusic(trimmed).ifEmpty { searchJusPlayer(trimmed) }
                }
            }
            _searchResults.value = found
            _isSearching.value = false
        }
    }

    private suspend fun searchJusPlayer(query: String): List<UnifiedTrack> =
        runCatching {
            val res = YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull() ?: return emptyList()
            res.items.filterIsInstance<SongItem>().map { item ->
                UnifiedTrack(
                    id = item.id,
                    title = item.title,
                    artist = item.artists.joinToString(", ") { it.name },
                    album = item.album?.name,
                    artworkUrl = item.thumbnail,
                    durationSec = item.duration ?: 0,
                )
            }
        }.getOrDefault(emptyList())

    private suspend fun searchSimpMusic(query: String): List<UnifiedTrack> =
        runCatching {
            val res = simpSearchRepo.getSearchDataSong(query).lastOrNull()
            val songs = (res as? Resource.Success)?.data.orEmpty()
            songs.map { s ->
                UnifiedTrack(
                    id = s.videoId,
                    title = s.title.orEmpty(),
                    artist = s.artists?.joinToString(", ") { it.name }.orEmpty(),
                    album = s.album?.name,
                    artworkUrl = s.thumbnails?.lastOrNull()?.url,
                    durationSec = s.durationSeconds ?: 0,
                )
            }
        }.getOrDefault(emptyList())

    private fun playTrack(track: UnifiedTrack, contextList: List<UnifiedTrack>) {
        lastRequestedTrack = track
        _activeIssue.value = null
        JusPlayerHostBridge.clearPlaybackIssue()
        _playbackState.value = _playbackState.value.copy(
            track = track,
            isBuffering = true,
            positionMs = 0L,
            durationMs = (track.durationSec * 1000L).coerceAtLeast(0L),
        )
        when (_activeEngine.value) {
            MusicEngine.JUSPLAYER -> playTrackOnJusPlayer(track, contextList)
            MusicEngine.SIMPMUSIC -> playTrackOnSimpMusic(track, contextList)
        }
    }

    private fun playTrackOnJusPlayer(track: UnifiedTrack, contextList: List<UnifiedTrack>) {
        val conn = _jusPlayerConnection.value
        if (conn == null) {
            pendingTrackForJusPlayer = track
            owner?.let { ensureJusPlayerBound(it) }
            return
        }
        val meta = MediaMetadata(
            id = track.id,
            title = track.title,
            artists = listOf(MediaMetadata.Artist(id = null, name = track.artist.ifBlank { "Unknown Artist" })),
            duration = track.durationSec.takeIf { it > 0 } ?: -1,
            thumbnailUrl = track.artworkUrl,
            album = track.album?.let { MediaMetadata.Album(id = "", title = it) },
        )
        conn.playQueue(YouTubeQueue.radio(meta))
    }

    private fun playTrackOnSimpMusic(track: UnifiedTrack, contextList: List<UnifiedTrack>) {
        if (!simpServiceStarted) {
            pendingTrackForSimpMusic = track
            owner?.let { ensureSimpMusicBound(it) }
            return
        }
        val simpTrack = track.toSimpTrack()
        val list = ArrayList(
            if (contextList.isNotEmpty() && contextList.any { it.id == track.id }) {
                contextList.map { it.toSimpTrack() }
            } else {
                listOf(simpTrack)
            },
        )
        simpHandler.setQueueData(
            QueueData.Data(
                listTracks = list,
                firstPlayedTrack = simpTrack,
                playlistId = "RDAMVM${track.id}",
                playlistName = track.title,
                playlistType = PlaylistType.RADIO,
                continuation = null,
            ),
        )
        simpViewModel.loadMediaItemFromTrack(simpTrack, Config.SONG_CLICK)
    }

    private fun UnifiedTrack.toSimpTrack(): Track =
        Track(
            album = album?.let { SimpAlbum(id = "", name = it) },
            artists = listOf(SimpArtist(id = "", name = artist.ifBlank { "Unknown Artist" })),
            duration = if (durationSec > 0) "%d:%02d".format(durationSec / 60, durationSec % 60) else null,
            durationSeconds = durationSec.takeIf { it > 0 },
            isAvailable = true,
            isExplicit = false,
            likeStatus = null,
            thumbnails = artworkUrl?.let { listOf(SimpThumbnail(height = 512, url = it, width = 512)) },
            title = title,
            videoId = id,
            videoType = null,
            category = "Song",
            feedbackTokens = null,
            resultType = "song",
        )

    private fun switchEngineAndContinue(target: MusicEngine, explicitTrack: UnifiedTrack? = null) {
        val trackToCarry = explicitTrack ?: _playbackState.value.track ?: lastRequestedTrack
        val wasPlayingOrCarry = explicitTrack != null || _playbackState.value.isPlaying || _playbackState.value.isBuffering
        selectEngine(target, carryTrackQuery = null)
        if (trackToCarry != null && wasPlayingOrCarry) {
            playTrack(trackToCarry, _playbackState.value.queue)
        }
    }

    override fun selectEngine(engine: MusicEngine, carryTrackQuery: String?) {
        val previous = _activeEngine.value
        if (previous == engine) {
            if (!carryTrackQuery.isNullOrBlank()) performSearch(carryTrackQuery, immediate = true)
            return
        }

        // Pause outgoing engine cleanly so audio never overlaps
        if (previous == MusicEngine.JUSPLAYER) {
            runCatching { _jusPlayerConnection.value?.player?.pause() }
        } else if (simpServiceStarted) {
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
            performSearch(carryTrackQuery, immediate = true)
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
        googleAuth.openLogin()
    }

    override fun signOutGoogle() {
        googleAuth.signOut()
    }

    override fun detach(activity: ComponentActivity) {
        if (owner !== activity) return
        positionTickerJob?.cancel()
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
        val track = _playbackState.value.track ?: return
        AutoPresetEngine.getInstance().updateMediaMetadata(track.title, track.artist, track.album, null)
    }

    override fun onIntent(intent: Intent) {
        val openOnly = runCatching {
            intent.action == "androidx.car.app.media.action.SHOW_MEDIA_PLAYBACK" ||
                intent.getBooleanExtra(JusPlayerHostBridge.EXTRA_OPEN_MUSIC, false)
        }.getOrDefault(false)
        if (openOnly) { openMusic?.invoke(); return }
        // MainActivity is exported. Treat data and extras as untrusted, including opaque URIs.
        val incoming = runCatching { intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT) }.getOrNull()
        val videoId = MusicDeepLinkPolicy.videoId(incoming) ?: return
        // Consume only an accepted music-link intent; Spotify callbacks and other actions are untouched.
        runCatching { intent.data = null; intent.removeExtra(Intent.EXTRA_TEXT) }
        pendingSharedVideo.value = videoId
        openMusic?.invoke()
        // Never start playback from an external intent. The visible confirmation below owns that action.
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

    private fun togglePlayPause() {
        if (_activeEngine.value == MusicEngine.JUSPLAYER) {
            val player = _jusPlayerConnection.value?.player ?: return
            if (player.isPlaying) player.pause() else player.play()
        } else if (simpServiceStarted) {
            applicationScope.launch { runCatching { simpHandler.onPlayerEvent(PlayerEvent.PlayPause) } }
        }
    }

    private fun skipNext() {
        if (_activeEngine.value == MusicEngine.JUSPLAYER) {
            _jusPlayerConnection.value?.seekToNext()
        } else if (simpServiceStarted) {
            applicationScope.launch { runCatching { simpHandler.onPlayerEvent(PlayerEvent.Next) } }
        }
    }

    private fun skipPrevious() {
        if (_activeEngine.value == MusicEngine.JUSPLAYER) {
            _jusPlayerConnection.value?.seekToPrevious()
        } else if (simpServiceStarted) {
            applicationScope.launch { runCatching { simpHandler.onPlayerEvent(PlayerEvent.Previous) } }
        }
    }

    private fun seekTo(positionMs: Long) {
        if (_activeEngine.value == MusicEngine.JUSPLAYER) {
            _jusPlayerConnection.value?.player?.seekTo(positionMs)
        } else if (simpServiceStarted) {
            val dur = _playbackState.value.durationMs.coerceAtLeast(1L)
            val pct = ((positionMs.toFloat() / dur.toFloat()) * 100f).coerceIn(0f, 100f)
            applicationScope.launch { runCatching { simpHandler.onPlayerEvent(PlayerEvent.UpdateProgress(pct)) } }
        }
    }

    private fun toggleLike() {
        if (_activeEngine.value == MusicEngine.JUSPLAYER) {
            _jusPlayerConnection.value?.toggleLike()
        } else if (simpServiceStarted) {
            applicationScope.launch { runCatching { simpHandler.onPlayerEvent(PlayerEvent.ToggleLike) } }
        }
    }

    private fun playQueueIndex(index: Int) {
        if (_activeEngine.value == MusicEngine.JUSPLAYER) {
            val player = _jusPlayerConnection.value?.player ?: return
            if (index in 0 until player.mediaItemCount) {
                player.seekToDefaultPosition(index)
                player.play()
            }
        } else if (simpServiceStarted) {
            runCatching { simpHandler.playMediaItemInMediaSource(index) }
        }
    }

    private fun toggleGlyphSyncForMusic() {
        val svc = AudioCaptureService.sInstance
        val vm = MainViewModel.instance
        if (svc == null || vm == null) return
        val synced = svc.isVisualizerRunning &&
            (svc.captureSource == AudioCaptureService.CaptureSource.SIMPMUSIC ||
                svc.captureSource == AudioCaptureService.CaptureSource.SMART)
        if (synced) {
            svc.stopVisualizer()
        } else {
            vm.setCaptureSource(AudioCaptureService.CaptureSource.SIMPMUSIC)
            svc.setCaptureSource(AudioCaptureService.CaptureSource.SIMPMUSIC)
            svc.startVisualizer()
        }
    }

    @Composable
    override fun Screen(modifier: Modifier) {
        val engine by activeEngine.collectAsStateWithLifecycle()
        val playback by _playbackState.collectAsStateWithLifecycle()
        val account by googleAccount.collectAsStateWithLifecycle()
        val issue by activeIssue.collectAsStateWithLifecycle()
        val shelves by _shelves.collectAsStateWithLifecycle()
        val isHomeLoading by _isHomeLoading.collectAsStateWithLifecycle()
        val homeError by _homeError.collectAsStateWithLifecycle()
        val query by _searchQuery.collectAsStateWithLifecycle()
        val searchResults by _searchResults.collectAsStateWithLifecycle()
        val isSearching by _isSearching.collectAsStateWithLifecycle()
        val library by _libraryTracks.collectAsStateWithLifecycle()

        val vm = MainViewModel.instance
        val isRunning by (vm?.runningState ?: remember { MutableStateFlow(false) }).collectAsStateWithLifecycle()
        val captureSource by (vm?.captureSource ?: remember { MutableStateFlow(AudioCaptureService.CaptureSource.SMART) })
            .collectAsStateWithLifecycle()
        val isGlyphSynced = isRunning &&
            (captureSource == AudioCaptureService.CaptureSource.SIMPMUSIC ||
                captureSource == AudioCaptureService.CaptureSource.SMART)

        LaunchedEffect(Unit) {
            loadHomeFeed(force = false)
        }

        GlyphixMusicScreen(
            activeEngine = engine,
            playback = playback,
            googleAccount = account,
            issue = issue,
            isGlyphSynced = isGlyphSynced,
            shelves = shelves,
            isHomeLoading = isHomeLoading,
            homeError = homeError,
            searchQuery = query,
            searchResults = searchResults,
            isSearching = isSearching,
            libraryTracks = library,
            onSearchQueryChange = { performSearch(it, immediate = false) },
            onSubmitSearch = { performSearch(it, immediate = true) },
            onRefreshHome = { loadHomeFeed(force = true) },
            onPlayTrack = { track, list -> playTrack(track, list) },
            onPlayQueueIndex = { playQueueIndex(it) },
            onPlayPause = { togglePlayPause() },
            onNext = { skipNext() },
            onPrevious = { skipPrevious() },
            onSeekTo = { seekTo(it) },
            onToggleLike = { toggleLike() },
            onToggleGlyphSync = { toggleGlyphSyncForMusic() },
            onSelectEngine = { target -> switchEngineAndContinue(target) },
            onOpenGoogleLogin = { openYouTubeMusicLogin() },
            onDismissIssue = { dismissIssue() },
            modifier = modifier,
        )
    }

    @Composable
    override fun Player(modifier: Modifier, onOpenMusic: () -> Unit) {
        val playback by _playbackState.collectAsStateWithLifecycle()
        val engine by activeEngine.collectAsStateWithLifecycle()
        val track = playback.track ?: return

        Surface(
            modifier = modifier
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onOpenMusic),
            shape = RoundedCornerShape(18.dp),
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
                Box(
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!track.artworkUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = track.artworkUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${track.artist.ifBlank { "Music" }} · ${engine.shortBadge}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { togglePlayPause() }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                    )
                }
                IconButton(onClick = { skipNext() }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next")
                }
            }
        }
    }

    @Composable
    override fun GlobalOverlays() {
        val sharedVideo by pendingSharedVideo.collectAsStateWithLifecycle()
        sharedVideo?.let { videoId ->
            AlertDialog(
                onDismissRequest = { pendingSharedVideo.compareAndSet(videoId, null) },
                title = { Text("Open shared music link?") },
                text = { Text("Video ID: $videoId. Playback starts only if you choose Play.") },
                confirmButton = {
                    TextButton(onClick = {
                        // Reject a stale press if another external intent replaced this request.
                        if (pendingSharedVideo.compareAndSet(videoId, null)) {
                            playTrack(UnifiedTrack(id = videoId, title = "Shared Track", artist = "YouTube Music"), emptyList())
                        }
                    }) { Text("Play") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingSharedVideo.compareAndSet(videoId, null) }) { Text("Cancel") }
                },
            )
        }
        googleAuth.LoginDialog(
            onSignedIn = { loadHomeFeed(force = true) },
        )
    }
}
