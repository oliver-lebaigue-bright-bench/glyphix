package com.glyphix.app.ui.PrimaryScreens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.glyphix.app.logic.LatencyWizard
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glyphix.app.BuildConfig
import com.glyphix.app.R
import com.glyphix.app.model.DeviceProfile
import com.glyphix.app.ui.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*

/**
 * Settings Screen replicating `Assets/settings.png` while maintaining
 * all original themes (Nothing, Glass, Music, Material You, Monster, etc.)
 * and full configuration features.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    viewModel: MainViewModel,
    idleBreathingEnabled: Boolean,
    onIdleBreathingEnabledChanged: (Boolean) -> Unit,
    idlePattern: String,
    onIdlePatternChanged: (String) -> Unit,
    strobeEnabled: Boolean,
    onStrobeEnabledChanged: (Boolean) -> Unit,
    disableGlyphsWhenSilent: Boolean,
    onDisableGlyphsWhenSilentChanged: (Boolean) -> Unit,
    onGoogleSignIn: () -> Unit,
    padding: PaddingValues = PaddingValues(),
    onOpenProfile: () -> Unit = {},
    onOpenMenu: () -> Unit = {},
    modifier: Modifier = Modifier,
    active: Boolean = true
) {
    val isGlass = LocalIsGlassTheme.current
    val haptics = LocalHapticFeedback.current
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val isAnonymous by viewModel.isAnonymous.collectAsStateWithLifecycle()
    val firebaseUser = remember(userProfile, isAnonymous) {
        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
    }
    val selectedTheme by viewModel.selectedTheme.collectAsStateWithLifecycle()
    val selectedFont by viewModel.selectedFont.collectAsStateWithLifecycle()
    val m3eEnabled by viewModel.m3eEnabled.collectAsStateWithLifecycle()
    val bananaMode by viewModel.bananaModeEnabled.collectAsStateWithLifecycle()
    val hideNoveltyMode by viewModel.hideNoveltyMode.collectAsStateWithLifecycle()
    val spectrumGain by viewModel.spectrumGain.collectAsStateWithLifecycle()
    val developerModeEnabled by viewModel.developerModeEnabled.collectAsStateWithLifecycle()
    val spoofedDevice by viewModel.spoofedDevice.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    var isThemeExpanded by remember { mutableStateOf(false) }
    var isFontExpanded by remember { mutableStateOf(false) }
    var isIdlePatternExpanded by remember { mutableStateOf(false) }
    var showWorlds by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) showWorlds = false }
    if (showWorlds) {
        Dialog(onDismissRequest = { showWorlds = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) { WorldsScreen(onDismiss = { showWorlds = false }, localVisuals = { if (viewModel.runningState.value) viewModel.fftState.value else floatArrayOf() }) }
        }
    }

    StaggeredEntranceColumn(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 0. Glyphix account (Firebase identity only)
        AnimatedItem {
            MockupCard {
                Text(
                    text = "Glyphix Account",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    color = mockupTextColor()
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            val photo = if (isAnonymous) null else userProfile?.profilePictureUrl ?: firebaseUser?.photoUrl?.toString()
                            if (!photo.isNullOrBlank()) {
                                coil3.compose.AsyncImage(
                                    model = photo,
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                                )
                            } else {
                                Icon(
                                    imageVector = if (isAnonymous) Icons.Rounded.PersonOutline else Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isAnonymous) "Guest Profile" else
                                userProfile?.displayName?.takeIf { it.isNotBlank() }
                                    ?: firebaseUser?.displayName?.takeIf { it.isNotBlank() }
                                    ?: "Glyphix User",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                            color = mockupTextColor(),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isAnonymous) {
                                "Sign in to sync your Glyphix profile and stats"
                            } else {
                                firebaseUser?.email?.takeIf { it.isNotBlank() } ?: "Glyphix account connected"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = mockupSubtextColor(),
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                if (isAnonymous) {
                    Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onGoogleSignIn()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Login,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Sign in with Google", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onOpenProfile()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Profile", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                viewModel.signOut()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Sign Out", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 0b. Built-in Music Engine & Failover Card
        val musicFeature = com.glyphix.app.music.MusicIntegration.feature
        if (musicFeature != null) {
            AnimatedItem {
                val activeEngine by musicFeature.activeEngine.collectAsStateWithLifecycle()
                val autoFailover by musicFeature.autoFailoverEnabled.collectAsStateWithLifecycle()
                val musicSession by musicFeature.googleAccount.collectAsStateWithLifecycle()
                var confirmMusicDisconnect by remember { mutableStateOf(false) }
                if (confirmMusicDisconnect) {
                    AlertDialog(
                        onDismissRequest = { confirmMusicDisconnect = false },
                        title = { Text("Disconnect music sessions?") },
                        text = { Text("This clears the active local JusPlayer and SimpMusic sessions. Your Glyphix account stays signed in and your provider account is not deleted.") },
                        confirmButton = {
                            TextButton(onClick = { confirmMusicDisconnect = false; musicFeature.signOutGoogle() }) { Text("Disconnect") }
                        },
                        dismissButton = { TextButton(onClick = { confirmMusicDisconnect = false }) { Text("Cancel") } },
                    )
                }

                MockupCard {
                    Text(
                        text = "Music Engine",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        ),
                        color = mockupTextColor()
                    )
                    Text(
                        text = "Switch playback engine or auto-failover seamlessly",
                        style = MaterialTheme.typography.bodySmall,
                        color = mockupSubtextColor()
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = when {
                            musicSession.isMusicSynced -> "Music session saved in both engines"
                            musicSession.isSignedIn -> "Saved local music session (check second engine)"
                            else -> "No saved music session"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = mockupTextColor()
                    )
                    Text(
                        text = "Optional service session for the music engines only. Does not sign in to Glyphix.",
                        style = MaterialTheme.typography.bodySmall,
                        color = mockupSubtextColor()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = { musicFeature.openYouTubeMusicLogin() }
                        ) { Text(if (musicSession.isSignedIn) "Reconnect" else "Connect music") }
                        if (musicSession.isSignedIn) OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = { confirmMusicDisconnect = true }
                        ) { Text("Disconnect") }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        com.glyphix.app.music.MusicEngine.entries.forEach { engine ->
                            val selected = engine == activeEngine
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        musicFeature.selectEngine(engine)
                                    },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                )
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = engine.displayName,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else mockupTextColor(),
                                        maxLines = 1
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = if (engine == com.glyphix.app.music.MusicEngine.JUSPLAYER) "Primary" else "Fallback",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else mockupSubtextColor(),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Auto-failover to SimpMusic",
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
                                color = mockupTextColor()
                            )
                            Text(
                                text = "Switch automatically if JusPlayer hits a stream error",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = mockupSubtextColor()
                            )
                        }
                        MockupPillToggle(
                            checked = autoFailover,
                            onCheckedChange = { musicFeature.setAutoFailover(it) }
                        )
                    }
                }
            }
        }

        // 1. Appearance Card (Replicating `settings.png` with animated inline drawers)
        AnimatedItem {
            MockupCard {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp
                    ),
                    color = mockupTextColor()
                )
                Spacer(Modifier.height(18.dp))

                // Row 1: Theme Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Theme",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            ),
                            color = mockupTextColor()
                        )
                        Text(
                            text = "App theme & color palette",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = mockupSubtextColor()
                        )
                    }
                    MockupPillButton(
                        text = selectedTheme,
                        onClick = { isThemeExpanded = !isThemeExpanded },
                        isExpanded = isThemeExpanded,
                        showChevron = true
                    )
                }

                AnimatedVisibility(
                    visible = isThemeExpanded,
                    enter = expandVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + fadeIn(),
                    exit = shrinkVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    ) + fadeOut()
                ) {
                    val themes = listOf(
                        "Default" to Icons.Rounded.Palette,
                        "Nothing" to Icons.Rounded.DarkMode,
                        "Nothing Red" to Icons.Rounded.LocalFireDepartment,
                        "Glass" to Icons.Rounded.AutoAwesome,
                        "Music" to Icons.Rounded.MusicNote,
                        "Material You" to Icons.Rounded.ColorLens,
                        "Monster Classic" to Icons.Rounded.FlashOn,
                        "Monster Ultra White" to Icons.Rounded.LightMode
                    )

                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = 2
                    ) {
                        themes.forEach { (theme, icon) ->
                            OptionTile(
                                label = theme,
                                icon = icon,
                                isSelected = selectedTheme == theme,
                                onClick = {
                                    viewModel.setSelectedTheme(theme)
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Row 2: Typography / Font Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Font",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            ),
                            color = mockupTextColor()
                        )
                        Text(
                            text = "Nothing typography style",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = mockupSubtextColor()
                        )
                    }
                    MockupPillButton(
                        text = selectedFont,
                        onClick = { isFontExpanded = !isFontExpanded },
                        isExpanded = isFontExpanded,
                        showChevron = true
                    )
                }

                AnimatedVisibility(
                    visible = isFontExpanded,
                    enter = expandVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + fadeIn(),
                    exit = shrinkVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    ) + fadeOut()
                ) {
                    val fonts = listOf(
                        "Rondana" to Icons.Rounded.FontDownload,
                        "NDot" to Icons.Rounded.TextFields,
                        "NType" to Icons.Rounded.Title,
                        "Default" to Icons.Rounded.FontDownload
                    )

                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = 2
                    ) {
                        fonts.forEach { (font, icon) ->
                            OptionTile(
                                label = font,
                                icon = icon,
                                isSelected = selectedFont == font,
                                onClick = {
                                    viewModel.setSelectedFont(font)
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Row 3: Material 3 Expressive Motion
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Expressive animations",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        ),
                        color = mockupTextColor()
                    )
                    MockupPillToggle(
                        checked = m3eEnabled,
                        onCheckedChange = { viewModel.setM3EEnabled(it) }
                    )
                }
            }
        }

        // 2. Visualizer Card (Replicating `settings.png`)
        AnimatedItem {
            MockupCard {
                Text(
                    text = "Visualizer",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp
                    ),
                    color = mockupTextColor()
                )
                Spacer(Modifier.height(16.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "sensitivity",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        ),
                        color = mockupTextColor()
                    )
                    val sensitivityLabel = when {
                        spectrumGain < 2.5f -> "Subtle"
                        spectrumGain < 5.0f -> "Balanced"
                        else -> "High"
                    }
                    Text(
                        text = sensitivityLabel,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = mockupSubtextColor()
                    )

                    Slider(
                        value = spectrumGain,
                        onValueChange = { viewModel.setSpectrumGain(it) },
                        valueRange = 1.0f..8.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = mockupAccentColor(),
                            activeTrackColor = mockupAccentColor(),
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Dedicated rapid strobe is unavailable; ordinary audio-reactive modes remain.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Strobe mode",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        ),
                        color = mockupTextColor()
                    )
                    Text("Unavailable", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    "Rapid alternation is disabled in this release. Other Glyph effects can still change brightness; stop if uncomfortable.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 5.dp)
                )

                Spacer(Modifier.height(14.dp))

                // Silence Glyphs toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Disable Glyphs when silent",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        ),
                        color = mockupTextColor()
                    )
                    MockupPillToggle(
                        checked = disableGlyphsWhenSilent,
                        onCheckedChange = { onDisableGlyphsWhenSilentChanged(it) }
                    )
                }
            }
        }

        // Glyphix 2 beta: visual-only opt-in local pairing preview.
        AnimatedItem { LiveMeshPreviewCard(active) }
        AnimatedItem { LiveMeshHostCard(viewModel, active) }
        AnimatedItem { StudioPreviewCard() }
        AnimatedItem {
            MockupCard {
                Text("Worlds", style = MaterialTheme.typography.titleLarge)
                Text("Explore three procedural visual spaces with low-motion controls and optional Live Mesh input.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { showWorlds = true }) { Text("Open Worlds") }
            }
        }

        // Latency Compensation Card (Exact original LatencyCard moved to Settings)
        AnimatedItem {
            LatencySettingsCard(viewModel = viewModel)
        }

        // 3. Idle Pulse Card (Replicating `settings.png`)
        AnimatedItem {
            MockupCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Idle Pulse",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp
                            ),
                            color = mockupTextColor()
                        )
                        Text(
                            text = "Subtle Glyph Patterns",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = mockupSubtextColor()
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MockupPillButton(
                            text = idlePattern.replaceFirstChar { it.uppercase() },
                            onClick = { isIdlePatternExpanded = !isIdlePatternExpanded },
                            isExpanded = isIdlePatternExpanded,
                            showChevron = true
                        )
                        MockupPillToggle(
                            checked = idleBreathingEnabled,
                            onCheckedChange = { onIdleBreathingEnabledChanged(it) }
                        )
                    }
                }

                AnimatedVisibility(
                    visible = isIdlePatternExpanded,
                    enter = expandVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + fadeIn(),
                    exit = shrinkVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    ) + fadeOut()
                ) {
                    val patterns = listOf(
                        "pulse" to Icons.Rounded.GraphicEq,
                        "wave" to Icons.Rounded.Waves,
                        "circular" to Icons.Rounded.RotateRight,
                        "sweep" to Icons.Rounded.BlurOn
                    )

                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = 2
                    ) {
                        patterns.forEach { (pattern, icon) ->
                            OptionTile(
                                label = pattern.replaceFirstChar { it.uppercase() },
                                icon = icon,
                                isSelected = idlePattern == pattern,
                                onClick = {
                                    onIdlePatternChanged(pattern)
                                }
                            )
                        }
                    }
                }
            }
        }

        // 4. Easter Eggs / Fun Modes Card
        AnimatedItem {
            MockupCard {
                Text(
                    text = "Fun Modes",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp
                    ),
                    color = mockupTextColor()
                )
                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🍌 Banana Mode",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        ),
                        color = mockupTextColor()
                    )
                    MockupPillToggle(
                        checked = bananaMode,
                        onCheckedChange = { viewModel.setBananaModeEnabled(it) }
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Hide novelty mode", color = mockupTextColor())
                    MockupPillToggle(
                        checked = hideNoveltyMode,
                        onCheckedChange = { viewModel.setHideNoveltyMode(it) }
                    )
                }

                Spacer(Modifier.height(14.dp))
                val aodEnabled by viewModel.aodEnabled.collectAsStateWithLifecycle()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.aod_title),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            ),
                            color = mockupTextColor()
                        )
                        Text(
                            text = stringResource(R.string.aod_desc),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = mockupSubtextColor()
                        )
                    }
                    MockupPillToggle(
                        checked = aodEnabled,
                        onCheckedChange = { viewModel.setAodEnabled(it) }
                    )
                }
            }
        }

        // 5. About Card
        AnimatedItem {
            MockupCard {
                Text(
                    text = "About",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp
                    ),
                    color = mockupTextColor()
                )
                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Version",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = mockupTextColor()
                    )
                    Text(
                        text = BuildConfig.VERSION_NAME,
                        style = MaterialTheme.typography.bodyMedium,
                        color = mockupSubtextColor()
                    )
                }

                Spacer(Modifier.height(12.dp))

                // App info & credits
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.showAbout() }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = mockupAccentColor(),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "App info & credits",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = mockupTextColor()
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Discord Link
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            uriHandler.openUri("https://discord.gg/Cq9Qff7Z7w")
                        }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = null,
                            tint = mockupAccentColor(),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Join Discord Community",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = mockupTextColor()
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = mockupSubtextColor(),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 6. Developer Options Card
        if (developerModeEnabled) {
            AnimatedItem {
                MockupCard {
                    Text(
                        text = "Developer Options",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp
                        ),
                        color = mockupTextColor()
                    )
                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Developer Mode",
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp
                                ),
                                color = mockupTextColor()
                            )
                            Text(
                                text = "Advanced spoofing & logs",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                color = mockupSubtextColor()
                            )
                        }
                        MockupPillToggle(
                            checked = developerModeEnabled,
                            onCheckedChange = { viewModel.setDeveloperModeEnabled(it) }
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    Text(
                        text = "Spoof Device",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        ),
                        color = mockupTextColor()
                    )
                    Text(
                        text = "Force app to use a specific device profile",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = mockupSubtextColor()
                    )

                    Spacer(Modifier.height(12.dp))

                    val devices = listOf(
                        "Phone (1)" to DeviceProfile.DEVICE_NP1,
                        "Phone (2)" to DeviceProfile.DEVICE_NP2,
                        "Phone (2a)" to DeviceProfile.DEVICE_NP2A,
                        "Phone (3)" to DeviceProfile.DEVICE_NP3,
                        "Phone (3a)" to DeviceProfile.DEVICE_NP3A,
                        "Phone (3a) Pro" to DeviceProfile.DEVICE_NP3APRO,
                        "Phone (4a) Pro" to DeviceProfile.DEVICE_NP4APRO,
                        "Phone (4a)" to DeviceProfile.DEVICE_NP4A,
                        "Phone (4b)" to DeviceProfile.DEVICE_NP4B
                    )

                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = 2
                    ) {
                        devices.forEach { (name, id) ->
                            OptionTile(
                                label = name,
                                icon = Icons.Rounded.Smartphone,
                                isSelected = spoofedDevice == id,
                                onClick = { viewModel.setSpoofedDevice(id) }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(110.dp))
    }
}

/**
 * Latency Compensation & Wizard Settings Card (Exact original LatencyCard)
 */
@Composable
private fun LatencySettingsCard(
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val latencyMs by viewModel.latencyMs.collectAsStateWithLifecycle()
    val latencyPresets by viewModel.latencyPresets.collectAsStateWithLifecycle()
    val autoDeviceEnabled by viewModel.autoDeviceMemorize.collectAsStateWithLifecycle()
    val latencyWizardState by viewModel.latencyWizardState.collectAsStateWithLifecycle()
    val connectedDeviceName = MainActivity.serviceStatic?.getActiveAudioRouteName()

    val wizardPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.runLatencyWizard()
        }
    }

    LatencyCard(
        latencyMs = latencyMs,
        onLatencyChanged = { viewModel.setLatencyMs(it) },
        latencyPresets = latencyPresets,
        onLatencyPresetsChanged = { viewModel.updateLatencyPresets(it) },
        wizardState = latencyWizardState,
        onRunWizard = {
            val status = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            if (status == PackageManager.PERMISSION_GRANTED) {
                viewModel.runLatencyWizard()
            } else {
                wizardPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onResetWizard = { viewModel.resetLatencyWizard() },
        autoDeviceEnabled = autoDeviceEnabled,
        onAutoDeviceToggle = { viewModel.setAutoDeviceMemorize(it) },
        connectedDeviceName = connectedDeviceName
    )
}
