// SPDX-License-Identifier: GPL-3.0-only
package com.glyphix.app.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.glyphix.app.ui.NDot55FontFamily
import com.glyphix.app.ui.mockupAccentColor
import com.glyphix.app.ui.mockupSubtextColor
import com.glyphix.app.ui.mockupSurfaceColor
import com.glyphix.app.ui.mockupTextColor

data class UnifiedTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val artworkUrl: String? = null,
    val durationSec: Int = 0,
)

data class UnifiedShelf(
    val title: String,
    val tracks: List<UnifiedTrack>,
)

data class UnifiedPlaybackState(
    val track: UnifiedTrack? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isLiked: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val queue: List<UnifiedTrack> = emptyList(),
    val currentQueueIndex: Int = -1,
    val lyrics: String? = null,
)

private enum class MusicSectionTab(val label: String) {
    DISCOVER("Discover"),
    LIBRARY("Library"),
    QUEUE("Queue"),
}

/**
 * 100% Native Nothing-style Glyphix Music workspace.
 * Zero foreign stacked toolbars, zero promo popups, responsive down to 320dp widths,
 * backed directly by JusPlayer (primary) and SimpMusic (seamless fallback/switchable).
 */
@Composable
internal fun GlyphixMusicScreen(
    activeEngine: MusicEngine,
    playback: UnifiedPlaybackState,
    googleAccount: UnifiedGoogleAccount,
    issue: MusicEngineIssue?,
    isGlyphSynced: Boolean,
    shelves: List<UnifiedShelf>,
    isHomeLoading: Boolean,
    homeError: String?,
    searchQuery: String,
    searchResults: List<UnifiedTrack>,
    isSearching: Boolean,
    libraryTracks: List<UnifiedTrack>,
    onSearchQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onRefreshHome: () -> Unit,
    onPlayTrack: (UnifiedTrack, List<UnifiedTrack>) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLike: () -> Unit,
    onToggleGlyphSync: () -> Unit,
    onSelectEngine: (MusicEngine) -> Unit,
    onOpenGoogleLogin: () -> Unit,
    onDismissIssue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    var activeSection by remember { mutableStateOf(MusicSectionTab.DISCOVER) }
    var showFullPlayer by remember { mutableStateOf(false) }
    var showCarAudioInfo by remember { mutableStateOf(false) }
    if (showCarAudioInfo) {
        AlertDialog(
            onDismissRequest = { showCarAudioInfo = false },
            title = { Text("Android Auto · preview") },
            text = { Text("Prepare while parked. Select SimpMusic in the engine switch above, complete any music sign-in on your phone, then use the car's Android Auto media picker. The car host provides the audio controls; Glyph lights, visualizers and phone tools are not shown on the car screen. This dev build still needs head-unit compatibility testing.") },
            confirmButton = { TextButton(onClick = { showCarAudioInfo = false }) { Text("Done") } },
        )
    }


    val isSearchActive = searchQuery.isNotBlank()

    Column(modifier = modifier.fillMaxSize()) {
        // 1. Compact search bar (single slim row, fits small screens effortlessly)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier.weight(1f).height(44.dp),
                shape = RoundedCornerShape(14.dp),
                color = mockupSurfaceColor(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search",
                        tint = mockupSubtextColor(),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search songs or artists...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = mockupSubtextColor().copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = mockupTextColor()),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(mockupAccentColor()),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    onSubmitSearch(searchQuery)
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = mockupSubtextColor(),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            // Compact 1-tap Glyph Sync icon toggle
            Surface(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onToggleGlyphSync()
                    },
                shape = RoundedCornerShape(14.dp),
                color = if (isGlyphSynced) mockupAccentColor() else mockupSurfaceColor(),
                border = BorderStroke(
                    1.dp,
                    if (isGlyphSynced) mockupAccentColor() else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = if (isGlyphSynced) "Glyphs Synced" else "Sync Glyphs",
                        tint = if (isGlyphSynced) MaterialTheme.colorScheme.onPrimary else mockupTextColor(),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // 2. Slim combined navigation + engine switch strip (fits cleanly even at 320dp!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MusicSectionTab.entries.forEach { tab ->
                val selected = !isSearchActive && activeSection == tab
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    border = if (selected) null else BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            if (isSearchActive) onSearchQueryChange("")
                            activeSection = tab
                        },
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else mockupSubtextColor(),
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Sleek compact engine pill: tap to toggle JusPlayer <-> SimpMusic seamlessly
            Surface(
                shape = CircleShape,
                color = mockupSurfaceColor(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        val next = if (activeEngine == MusicEngine.JUSPLAYER) MusicEngine.SIMPMUSIC else MusicEngine.JUSPLAYER
                        onSelectEngine(next)
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (issue != null) MaterialTheme.colorScheme.error else mockupAccentColor()),
                    )
                    Text(
                        text = activeEngine.displayName,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = mockupTextColor(),
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = "Switch engine",
                        tint = mockupSubtextColor(),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        // A phone-side preparation guide, never a custom car screen or an automatic engine switch.
        TextButton(onClick = { showCarAudioInfo = true }, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text("Android Auto · preview")
        }

        // 3. Subtle inline recovery banner if an engine hits an error (NEVER a system Toast popup!)
        AnimatedVisibility(
            visible = issue != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            issue?.let { currentIssue ->
                val alternate = if (activeEngine == MusicEngine.JUSPLAYER) MusicEngine.SIMPMUSIC else MusicEngine.JUSPLAYER
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            text = currentIssue.message,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onSelectEngine(alternate) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Use ${alternate.displayName}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismissIssue, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // 4. Main scrollable content
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val bottomContentPadding = if (playback.track != null) 78.dp else 16.dp
            when {
                isSearchActive -> {
                    SearchResultsList(
                        query = searchQuery,
                        results = searchResults,
                        isSearching = isSearching,
                        activeTrackId = playback.track?.id,
                        bottomPadding = bottomContentPadding,
                        onPlayTrack = { track -> onPlayTrack(track, searchResults) },
                    )
                }
                activeSection == MusicSectionTab.DISCOVER -> {
                    DiscoverContent(
                        shelves = shelves,
                        isLoading = isHomeLoading,
                        error = homeError,
                        googleAccount = googleAccount,
                        activeTrackId = playback.track?.id,
                        bottomPadding = bottomContentPadding,
                        onRefresh = onRefreshHome,
                        onOpenGoogleLogin = onOpenGoogleLogin,
                        onPlayTrack = onPlayTrack,
                    )
                }
                activeSection == MusicSectionTab.LIBRARY -> {
                    LibraryContent(
                        tracks = libraryTracks,
                        activeTrackId = playback.track?.id,
                        bottomPadding = bottomContentPadding,
                        onPlayTrack = { track -> onPlayTrack(track, libraryTracks) },
                    )
                }
                activeSection == MusicSectionTab.QUEUE -> {
                    QueueContent(
                        queue = playback.queue,
                        currentIndex = playback.currentQueueIndex,
                        bottomPadding = bottomContentPadding,
                        onSelectIndex = onPlayQueueIndex,
                    )
                }
            }

            // 5. Sleek Native Now Playing bar docked just above Glyphix's floating bottom bar
            playback.track?.let { currentTrack ->
                NativeNowPlayingBar(
                    track = currentTrack,
                    engine = activeEngine,
                    isPlaying = playback.isPlaying,
                    isBuffering = playback.isBuffering,
                    onOpenSheet = { showFullPlayer = true },
                    onPlayPause = onPlayPause,
                    onNext = onNext,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
    }

    if (showFullPlayer && playback.track != null) {
        NativeFullPlayerDialog(
            track = playback.track,
            playback = playback,
            activeEngine = activeEngine,
            isGlyphSynced = isGlyphSynced,
            onDismiss = { showFullPlayer = false },
            onPlayPause = onPlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
            onSeekTo = onSeekTo,
            onToggleLike = onToggleLike,
            onToggleGlyphSync = onToggleGlyphSync,
            onSwitchEngine = { target -> onSelectEngine(target) },
        )
    }
}

@Composable
private fun DiscoverContent(
    shelves: List<UnifiedShelf>,
    isLoading: Boolean,
    error: String?,
    googleAccount: UnifiedGoogleAccount,
    activeTrackId: String?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onRefresh: () -> Unit,
    onOpenGoogleLogin: () -> Unit,
    onPlayTrack: (UnifiedTrack, List<UnifiedTrack>) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Optional music-service session prompt; independent of the Glyphix account.
        if (!googleAccount.isSignedIn) {
            item(key = "google_signin_prompt") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenGoogleLogin),
                    shape = RoundedCornerShape(16.dp),
                    color = mockupSurfaceColor(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            tint = mockupAccentColor(),
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connect music session",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = mockupTextColor(),
                            )
                            Text(
                                text = "Local music-service session; Glyphix account is separate",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = mockupSubtextColor(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = mockupSubtextColor(),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (isLoading && shelves.isEmpty()) {
            item(key = "loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                            color = mockupAccentColor(),
                        )
                        Text(
                            text = "Loading music...",
                            style = MaterialTheme.typography.bodySmall,
                            color = mockupSubtextColor(),
                        )
                    }
                }
            }
        } else if (shelves.isEmpty()) {
            item(key = "empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        tint = mockupSubtextColor(),
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = error ?: "Search above or tap Refresh to load mixes",
                        style = MaterialTheme.typography.bodyMedium,
                        color = mockupSubtextColor(),
                        textAlign = TextAlign.Center,
                    )
                    FilledTonalButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh")
                    }
                }
            }
        } else {
            shelves.forEachIndexed { idx, shelf ->
                if (idx == 0) {
                    // First shelf rendered as compact Quick Picks list for instant 1-tap play
                    item(key = "shelf_header_$idx") {
                        Text(
                            text = shelf.title.uppercase(),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = NDot55FontFamily,
                                letterSpacing = 1.4.sp,
                            ),
                            color = mockupSubtextColor(),
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    items(
                        items = shelf.tracks.take(8),
                        key = { "quick_${idx}_${it.id}" },
                    ) { track ->
                        TrackListRow(
                            track = track,
                            isActive = track.id == activeTrackId,
                            onClick = { onPlayTrack(track, shelf.tracks) },
                        )
                    }
                } else {
                    // Subsequent shelves rendered as sleek horizontal square cards
                    item(key = "shelf_carousel_$idx") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = shelf.title.uppercase(),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = NDot55FontFamily,
                                    letterSpacing = 1.4.sp,
                                ),
                                color = mockupSubtextColor(),
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(
                                    items = shelf.tracks.take(16),
                                    key = { "card_${idx}_${it.id}" },
                                ) { track ->
                                    TrackSquareCard(
                                        track = track,
                                        isActive = track.id == activeTrackId,
                                        onClick = { onPlayTrack(track, shelf.tracks) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultsList(
    query: String,
    results: List<UnifiedTrack>,
    isSearching: Boolean,
    activeTrackId: String?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onPlayTrack: (UnifiedTrack) -> Unit,
) {
    if (isSearching && results.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp, color = mockupAccentColor())
        }
        return
    }
    if (results.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "No results for \"$query\"",
                style = MaterialTheme.typography.bodyMedium,
                color = mockupSubtextColor(),
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(items = results, key = { "search_${it.id}" }) { track ->
            TrackListRow(
                track = track,
                isActive = track.id == activeTrackId,
                onClick = { onPlayTrack(track) },
            )
        }
    }
}

@Composable
private fun LibraryContent(
    tracks: List<UnifiedTrack>,
    activeTrackId: String?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onPlayTrack: (UnifiedTrack) -> Unit,
) {
    if (tracks.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.FavoriteBorder, contentDescription = null, tint = mockupSubtextColor(), modifier = Modifier.size(32.dp))
                Text(
                    text = "Songs you play or like will appear here",
                    style = MaterialTheme.typography.bodyMedium,
                    color = mockupSubtextColor(),
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(items = tracks, key = { "lib_${it.id}" }) { track ->
            TrackListRow(
                track = track,
                isActive = track.id == activeTrackId,
                onClick = { onPlayTrack(track) },
            )
        }
    }
}

@Composable
private fun QueueContent(
    queue: List<UnifiedTrack>,
    currentIndex: Int,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSelectIndex: (Int) -> Unit,
) {
    if (queue.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "Tap any song to start a queue",
                style = MaterialTheme.typography.bodyMedium,
                color = mockupSubtextColor(),
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        itemsIndexed(items = queue, key = { idx, t -> "q_${idx}_${t.id}" }) { idx, track ->
            TrackListRow(
                track = track,
                isActive = idx == currentIndex,
                onClick = { onSelectIndex(idx) },
            )
        }
    }
}

@Composable
private fun TrackListRow(
    track: UnifiedTrack,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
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
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = mockupSubtextColor(), modifier = Modifier.size(20.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                ),
                color = if (isActive) MaterialTheme.colorScheme.primary else mockupTextColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(track.artist.ifBlank { "Unknown Artist" })
                    if (track.durationSec > 0) {
                        append(" · ")
                        append(formatMusicTime(track.durationSec * 1000L))
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = mockupSubtextColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = if (isActive) Icons.Rounded.Equalizer else Icons.Rounded.PlayArrow,
            contentDescription = "Play",
            tint = if (isActive) MaterialTheme.colorScheme.primary else mockupSubtextColor().copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun TrackSquareCard(
    track: UnifiedTrack,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(126.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(122.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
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
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = mockupSubtextColor(), modifier = Modifier.size(28.dp))
            }
            if (isActive) {
                Surface(
                    shape = CircleShape,
                    color = mockupAccentColor(),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(26.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
        Text(
            text = track.title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (isActive) MaterialTheme.colorScheme.primary else mockupTextColor(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = track.artist.ifBlank { "YouTube Music" },
            style = MaterialTheme.typography.labelSmall,
            color = mockupSubtextColor(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NativeNowPlayingBar(
    track: UnifiedTrack,
    engine: MusicEngine,
    isPlaying: Boolean,
    isBuffering: Boolean,
    onOpenSheet: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenSheet),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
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
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = mockupTextColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${track.artist.ifBlank { "Music" }} · ${engine.shortBadge}",
                    style = MaterialTheme.typography.labelSmall,
                    color = mockupSubtextColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(horizontal = 10.dp).size(20.dp),
                    strokeWidth = 2.dp,
                    color = mockupAccentColor(),
                )
            } else {
                IconButton(onClick = onPlayPause, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = mockupTextColor(),
                    )
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = mockupTextColor())
            }
        }
    }
}

@Composable
private fun NativeFullPlayerDialog(
    track: UnifiedTrack,
    playback: UnifiedPlaybackState,
    activeEngine: MusicEngine,
    isGlyphSynced: Boolean,
    onDismiss: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLike: () -> Unit,
    onToggleGlyphSync: () -> Unit,
    onSwitchEngine: (MusicEngine) -> Unit,
) {
    var showLyrics by remember { mutableStateOf(false) }
    var draggingProgress by remember { mutableStateOf<Float?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close player", modifier = Modifier.size(28.dp))
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = NDot55FontFamily,
                            letterSpacing = 1.8.sp,
                        ),
                        color = mockupSubtextColor(),
                    )
                    Text(
                        text = activeEngine.displayName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = { showLyrics = !showLyrics }) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = "Lyrics",
                        tint = if (showLyrics) mockupAccentColor() else mockupSubtextColor(),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Responsive artwork or lyrics panel
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (showLyrics) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(20.dp),
                        color = mockupSurfaceColor(),
                    ) {
                        val lyricsText = playback.lyrics?.takeIf { it.isNotBlank() } ?: "No lyrics available for this track."
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item {
                                Text(
                                    text = lyricsText,
                                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                                    color = mockupTextColor(),
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight(0.88f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!track.artworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = track.artworkUrl,
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(64.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Track title & artist + like button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = mockupTextColor(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist.ifBlank { "Unknown Artist" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = mockupSubtextColor(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onToggleLike) {
                    Icon(
                        imageVector = if (playback.isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Like",
                        tint = if (playback.isLiked) mockupAccentColor() else mockupSubtextColor(),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Seek slider
            val safeDuration = playback.durationMs.coerceAtLeast(1L)
            val currentFrac = draggingProgress ?: (playback.positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
            Slider(
                value = currentFrac,
                onValueChange = { draggingProgress = it },
                onValueChangeFinished = {
                    val target = draggingProgress
                    draggingProgress = null
                    if (target != null && playback.durationMs > 0L) {
                        onSeekTo((target * playback.durationMs).toLong())
                    }
                },
                colors = SliderDefaults.colors(
                    thumbColor = mockupAccentColor(),
                    activeTrackColor = mockupAccentColor(),
                ),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = formatMusicTime((currentFrac * safeDuration).toLong()),
                    style = MaterialTheme.typography.labelSmall,
                    color = mockupSubtextColor(),
                )
                Text(
                    text = formatMusicTime(playback.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = mockupSubtextColor(),
                )
            }

            Spacer(Modifier.height(8.dp))

            // Transport controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(32.dp))
                }
                Surface(
                    shape = CircleShape,
                    color = mockupAccentColor(),
                    modifier = Modifier.size(64.dp).clip(CircleShape).clickable(onClick = onPlayPause),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (playback.isBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(32.dp))
                }
            }

            Spacer(Modifier.height(14.dp))

            // Bottom quick action chips: Sync Glyphs + Switch Engine (JusPlayer <-> SimpMusic)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val otherEngine = if (activeEngine == MusicEngine.JUSPLAYER) MusicEngine.SIMPMUSIC else MusicEngine.JUSPLAYER
                FilledTonalButton(
                    onClick = onToggleGlyphSync,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (isGlyphSynced) "Glyphs On" else "Sync Glyphs",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = { onSwitchEngine(otherEngine) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = otherEngine.displayName,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun formatMusicTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
