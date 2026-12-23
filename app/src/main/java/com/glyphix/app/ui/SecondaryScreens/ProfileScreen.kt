package com.glyphix.app.ui.SecondaryScreens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.glyphix.app.ui.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*

/**
 * User Profile Screen replicating `Assets/user.png` and `Assets/profile.png`
 * while adapting to all original themes (Nothing, Glass, Music, Material You, Monster, etc.).
 */
@Composable
fun ProfileScreen(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onOpenLeaderboard: () -> Unit,
    onGoogleSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onDismiss() }

    val isGlass = LocalIsGlassTheme.current
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val isAnonymous by viewModel.isAnonymous.collectAsStateWithLifecycle()
    val totalTimeMs by viewModel.totalVisualizedTime.collectAsStateWithLifecycle()
    val activeTimeMs by viewModel.totalActiveTime.collectAsStateWithLifecycle()
    val todayUsageMs by viewModel.todayUsageMs.collectAsStateWithLifecycle()
    val weeklyUsageMs by viewModel.weeklyUsageMs.collectAsStateWithLifecycle()
    val currentUserId by viewModel.userId.collectAsStateWithLifecycle()
    val leaderboardEntries by viewModel.leaderboardEntries.collectAsStateWithLifecycle(initialValue = emptyList())
    val haptics = LocalHapticFeedback.current

    var showEditNicknameDialog by remember { mutableStateOf(false) }
    var editNicknameText by remember { mutableStateOf("") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            uri?.let { viewModel.uploadProfilePicture(it) }
        }
    )

    val todayHours = (todayUsageMs / (1000 * 60 * 60)).coerceAtLeast(0L)
    val todayMins = ((todayUsageMs / (1000 * 60)) % 60).coerceAtLeast(0L)
    val todayDisplay = if (todayHours > 0) "${todayHours}h ${todayMins}m" else "${todayMins}m"

    val weeklyHours = (weeklyUsageMs / (1000 * 60 * 60)).coerceAtLeast(0L)
    val weeklyMins = ((weeklyUsageMs / (1000 * 60)) % 60).coerceAtLeast(0L)
    val weeklyDisplay = if (weeklyHours > 0) "${weeklyHours}h ${weeklyMins}m" else "${weeklyMins}m"

    val userRank = leaderboardEntries.indexOfFirst { it.userId == currentUserId }.takeIf { it >= 0 }?.let { it + 1 }
    val rankDisplay = if (userRank != null) "#$userRank" else if (totalTimeMs > 0 && leaderboardEntries.isNotEmpty()) "Unranked" else "--"

    val displayName = userProfile?.displayName?.takeIf { it.isNotBlank() } ?: "Anonymous"
    val userRole = if (isAnonymous) "Visualizer enthusiast (Guest)" else "Visualizer enthusiast"

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (isGlass) {
            GlyphixBackground()
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Floating Top App Bar replicating mockup
            FloatingTopBar(
                title = "Profile",
                onMenuClick = { onDismiss() },
                onProfileClick = { /* Already on profile */ },
                showBackButton = true,
                showProfileAction = false
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(28.dp)
            ) {
                // Large Circular Avatar with the camera badge outside the clip
                Box(modifier = Modifier.size(130.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(mockupAccentColor().copy(alpha = 0.15f))
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (!userProfile?.profilePictureUrl.isNullOrEmpty()) {
                            AsyncImage(
                                model = userProfile?.profilePictureUrl,
                                contentDescription = "Avatar",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = mockupAccentColor(),
                                modifier = Modifier.size(110.dp)
                            )
                        }
                    }

                    // Camera badge drawn on top, no longer clipped by the circle
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(32.dp)
                            .background(mockupAccentColor(), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = "Change photo",
                            tint = if (isGlass) Color.White else MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // User Display Name & Title
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.clickable {
                            editNicknameText = displayName
                            showEditNicknameDialog = true
                        }
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 28.sp
                            ),
                            color = mockupTextColor()
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit name",
                            tint = mockupSubtextColor(),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Text(
                        text = userRole,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        color = mockupSubtextColor()
                    )
                }

                // 3-Column Summary Stats Pill Card (Real Weekly & Today Usage)
                MockupCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Col 1: Weekly Usage
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = weeklyDisplay,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp
                                ),
                                color = mockupTextColor()
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Weekly Usage",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = mockupSubtextColor()
                            )
                        }

                        VerticalDivider(
                            modifier = Modifier
                                .height(40.dp)
                                .padding(horizontal = 4.dp),
                            color = mockupSubtextColor().copy(alpha = 0.2f)
                        )

                        // Col 2: Today's Usage
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = todayDisplay,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp
                                ),
                                color = mockupTextColor()
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Today's Usage",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = mockupSubtextColor()
                            )
                        }

                        VerticalDivider(
                            modifier = Modifier
                                .height(40.dp)
                                .padding(horizontal = 4.dp),
                            color = mockupSubtextColor().copy(alpha = 0.2f)
                        )

                        // Col 3: Global Leaderboard Position
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1.3f)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onOpenLeaderboard()
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EmojiEvents,
                                    contentDescription = null,
                                    tint = mockupAccentColor(),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = rankDisplay,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 20.sp
                                    ),
                                    color = mockupTextColor()
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Leaderboard\nPosition",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp
                                ),
                                textAlign = TextAlign.Center,
                                color = mockupSubtextColor()
                            )
                        }
                    }
                }

                // Account actions: Google Sign-In, Switch Account, or Sign Out
                if (isAnonymous) {
                    MockupCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onGoogleSignIn()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Login,
                                contentDescription = null,
                                tint = mockupAccentColor(),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Sign in with Google",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                    color = mockupTextColor()
                                )
                                Text(
                                    text = "Save stats, presets & leaderboard rank across devices",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = mockupSubtextColor()
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = mockupSubtextColor()
                            )
                        }
                    }
                } else {
                    val unifiedGoogle by viewModel.unifiedGoogleAccount.collectAsStateWithLifecycle()
                    val googleEmail = unifiedGoogle.email ?: remember(currentUserId) {
                        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email
                    }
                    MockupCard {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = mockupAccentColor(),
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Google Account Linked",
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                        color = mockupTextColor()
                                    )
                                    if (!googleEmail.isNullOrBlank()) {
                                        Text(
                                            text = googleEmail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = mockupSubtextColor()
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        onGoogleSignIn()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Switch Account")
                                }
                                OutlinedButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        viewModel.signOut()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Sign Out")
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(80.dp))
            }
        }
    }

    // Nickname Edit Dialog
    if (showEditNicknameDialog) {
        AlertDialog(
            onDismissRequest = { showEditNicknameDialog = false },
            title = { Text("Edit Display Name", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = editNicknameText,
                    onValueChange = { editNicknameText = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (editNicknameText.isNotBlank()) {
                            viewModel.updateDisplayName(editNicknameText.trim())
                        }
                        showEditNicknameDialog = false
                    }
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNicknameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
