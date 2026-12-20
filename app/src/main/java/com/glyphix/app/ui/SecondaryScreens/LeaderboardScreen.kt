package com.glyphix.app.ui.SecondaryScreens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.glyphix.app.R
import com.glyphix.app.model.LeaderboardEntry
import com.glyphix.app.ui.ExpressiveCard
import com.glyphix.app.ui.ScreenTitle
import com.glyphix.app.ui.*
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*

@Composable
internal fun LeaderboardScreen(
    entries: List<LeaderboardEntry>,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit = {},
    showTopBar: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (showTopBar) {
        BackHandler { onDismiss() }
    }
    var selectedImageUrl by remember { mutableStateOf<String?>(null) }

    if (selectedImageUrl != null) {
        Dialog(onDismissRequest = { selectedImageUrl = null }) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { selectedImageUrl = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = selectedImageUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentScale = ContentScale.Crop
                )
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            if (showTopBar) {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlyphixBackButton(onClick = onDismiss)
                    Spacer(modifier = Modifier.width(16.dp))
                    ScreenTitle(text = "Leaderboard", modifier = Modifier.weight(1f).padding(bottom = 0.dp))
                    IconButton(onClick = { onRefresh() }) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = "Refresh",
                            tint = GlyphGreen,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(bottom = 160.dp)
            ) {
                item {
                    var podiumVisible by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { podiumVisible = true }

                    AnimatedVisibility(
                        visible = podiumVisible,
                        enter = expandVertically(tween(600, easing = EaseOutBack)) + fadeIn()
                    ) {
                        Box(modifier = Modifier.padding(bottom = 10.dp)) {
                            PodiumHeader(
                                entries = entries.take(3),
                                onImageClick = { selectedImageUrl = it }
                            )
                        }
                    }
                }

                if (entries.isEmpty()) {
                    item {
                        ExpressiveCard(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EmojiEvents,
                                    contentDescription = null,
                                    tint = GlyphGreen,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "Ready for the Community?",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Start the visualizer and play music to record your visualization time and climb the ranks!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    item {
                        Text(
                            text = "Community ranking",
                            style = MaterialTheme.typography.labelLarge,
                            color = GlyphGreen,
                            modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp)
                        )
                    }

                    if (entries.size > 3) {
                        itemsIndexed(entries.drop(3)) { index, entry ->
                            var isVisible by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) {
                                isVisible = true
                            }

                            AnimatedVisibility(
                                visible = isVisible,
                                enter = fadeIn(tween(400, delayMillis = index * 50)) +
                                        slideInVertically(tween(400, delayMillis = index * 50)) { it / 2 }
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    LeaderboardItem(
                                        rank = index + 4,
                                        entry = entry,
                                        shape = segmentedShape(index, entries.size - 3)
                                    ) {
                                        selectedImageUrl = entry.profilePictureUrl
                                    }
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
private fun PodiumHeader(
    entries: List<LeaderboardEntry>,
    onImageClick: (String) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom
        ) {
            // Rank 2 (Left)
            if (entries.size >= 2) {
                PodiumItem(
                    entry = entries[1],
                    rank = 2,
                    modifier = Modifier.weight(1f),
                    onImageClick = onImageClick
                )
            } else {
                PodiumPlaceholderItem(
                    rank = 2,
                    modifier = Modifier.weight(1f)
                )
            }

            // Rank 1 (Center)
            if (entries.isNotEmpty()) {
                PodiumItem(
                    entry = entries[0],
                    rank = 1,
                    modifier = Modifier.weight(1.2f),
                    onImageClick = onImageClick
                )
            } else {
                PodiumPlaceholderItem(
                    rank = 1,
                    modifier = Modifier.weight(1.2f)
                )
            }

            // Rank 3 (Right)
            if (entries.size >= 3) {
                PodiumItem(
                    entry = entries[2],
                    rank = 3,
                    modifier = Modifier.weight(1f),
                    onImageClick = onImageClick
                )
            } else {
                PodiumPlaceholderItem(
                    rank = 3,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PodiumPlaceholderItem(
    rank: Int,
    modifier: Modifier = Modifier
) {
    val rankColor = when (rank) {
        1 -> Color(0xFFFFD700)
        2 -> Color(0xFFC0C0C0)
        else -> Color(0xFFCD7F32)
    }
    val avatarSize = if (rank == 1) 88.dp else 68.dp

    Column(
        modifier = modifier.padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(contentAlignment = Alignment.BottomCenter) {
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(BorderStroke(1.dp, rankColor), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = rankColor.copy(alpha = 0.3f),
                    modifier = Modifier.size(avatarSize / 2)
                )
            }

            Surface(
                modifier = Modifier.offset(y = 12.dp),
                shape = CircleShape,
                color = rankColor.copy(alpha = 0.6f),
                shadowElevation = 2.dp
            ) {
                Text(
                    text = "#$rank",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Open Spot",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
            maxLines = 1,
            textAlign = TextAlign.Center
        )

        Text(
            text = "--",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)
        )
    }
}

@Composable
private fun PodiumItem(
    entry: LeaderboardEntry,
    rank: Int,
    modifier: Modifier = Modifier,
    onImageClick: (String) -> Unit
) {
    val rankColor = when (rank) {
        1 -> Color(0xFFFFD700)
        2 -> Color(0xFFC0C0C0)
        else -> Color(0xFFCD7F32)
    }

    val avatarSize = if (rank == 1) 88.dp else 68.dp

    Column(
        modifier = modifier
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(contentAlignment = Alignment.BottomCenter) {
            if (rank == 1) {
                // Crown for Rank 1
                Icon(
                    imageVector = Icons.Rounded.WorkspacePremium,
                    contentDescription = null,
                    tint = rankColor,
                    modifier = Modifier
                        .size(24.dp)
                        .offset(y = -(avatarSize / 2 + 12.dp))
                )
            }

            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(BorderStroke(if (rank == 1) 3.dp else 2.dp, rankColor), CircleShape)
                    .clickable { entry.profilePictureUrl?.let { onImageClick(it) } },
                contentAlignment = Alignment.Center
            ) {
                if (entry.profilePictureUrl != null) {
                    AsyncImage(
                        model = entry.profilePictureUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = rankColor,
                        modifier = Modifier.size(avatarSize / 2)
                    )
                }
            }
            
            Surface(
                modifier = Modifier.offset(y = 12.dp),
                shape = CircleShape,
                color = rankColor,
                shadowElevation = 4.dp
            ) {
                Text(
                    text = "#$rank",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = entry.name,
            style = if (rank == 1) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            textAlign = TextAlign.Center
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.EmojiEvents,
                contentDescription = null,
                modifier = Modifier.size(10.dp),
                tint = rankColor
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = formatDuration(entry.totalTimeMs),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun LeaderboardItem(
    rank: Int,
    entry: LeaderboardEntry,
    shape: CornerBasedShape = RoundedCornerShape(24.dp),
    onImageClick: () -> Unit
) {
    ExpressiveCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = shape
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = rank.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                modifier = Modifier.width(28.dp)
            )

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled = entry.profilePictureUrl != null) { onImageClick() },
                contentAlignment = Alignment.Center
            ) {
                if (entry.profilePictureUrl != null) {
                    AsyncImage(
                        model = entry.profilePictureUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = formatDuration(entry.totalTimeMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                )
            }

        }
    }
}

private fun formatDuration(ms: Long): String {
    val hours = TimeUnit.MILLISECONDS.toHours(ms)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(ms) % 60
    val seconds = TimeUnit.MILLISECONDS.toSeconds(ms) % 60
    
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}
