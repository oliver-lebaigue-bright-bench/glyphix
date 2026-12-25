package com.glyphix.app.ui

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.geometry.Rect
import coil3.compose.AsyncImage
import com.glyphix.app.R
import com.glyphix.app.service.AudioCaptureService
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*

/**
 * Dynamic theme helper functions that respect the active theme
 * (Nothing, Glass, Music, Material You, Monster Classic/Ultra, etc.).
 */
@Composable
fun mockupSurfaceColor(): Color {
    val isGlass = LocalIsGlassTheme.current
    return if (isGlass) {
        Color.White.copy(alpha = 0.12f)
    } else {
        // Solid scheme color: an alpha-modified color does not match any
        // scheme role, so Surface fell back to black content color.
        MaterialTheme.colorScheme.surfaceContainerLow
    }
}

@Composable
fun mockupTextColor(): Color {
    val isGlass = LocalIsGlassTheme.current
    return if (isGlass) Color.White else MaterialTheme.colorScheme.onSurface
}

@Composable
fun mockupSubtextColor(): Color {
    val isGlass = LocalIsGlassTheme.current
    return if (isGlass) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun mockupAccentColor(): Color {
    return MaterialTheme.colorScheme.primary
}

/**
 * Flat top bar: no pill, no border, no shadow. Sits directly under the status
 * bar so the content owns the visual hierarchy.
 */
@Composable
fun FloatingTopBar(
    title: String,
    onMenuClick: () -> Unit,
    onProfileClick: () -> Unit,
    avatarUrl: String? = null,
    isProfileActive: Boolean = false,
    showBackButton: Boolean = false,
    showProfileAction: Boolean = true,
    onTitleLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val contentColor = mockupTextColor()
    val accentColor = mockupAccentColor()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 12.dp, top = 2.dp, bottom = 2.dp)
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Hamburger Menu Button or Back Button
        if (showBackButton) {
            GlyphixBackButton(
                onClick = onMenuClick,
                modifier = Modifier.size(40.dp)
            )
        } else {
            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onMenuClick()
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = "Menu",
                    tint = contentColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Title: small dot-matrix wordmark, left aligned
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = NDot55FontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                letterSpacing = 2.sp
            ),
            color = contentColor,
            textAlign = TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp)
                .then(
                    if (onTitleLongClick != null) {
                        Modifier.combinedClickable(
                            onClick = {},
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onTitleLongClick()
                            }
                        )
                    } else Modifier
                )
        )

        // Right: Profile Avatar Button
        if (showProfileAction) Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .then(
                    if (isProfileActive) {
                        Modifier.background(
                            color = accentColor.copy(alpha = 0.2f),
                            shape = CircleShape
                        )
                    } else Modifier
                )
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onProfileClick()
                },
            contentAlignment = Alignment.Center
        ) {
            if (!avatarUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = "Profile",
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = "Profile",
                    tint = if (isProfileActive) accentColor else contentColor,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

/**
 * Floating Dual Bottom Bar: 4-Item Nav Pill + Squircle FAB Button (`page 3.png`, `settings.png`).
 * Floats directly over page content with zero layout reservation.
 */
/**
 * Floating navigation toolbar: icon items in an M3 floating toolbar plus a
 * circular action button (adapted from Green_Goblins' FloatingNavigationToolbar).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FloatingBottomBar(
    selectedTab: Tab,
    onTabSelected: (Tab) -> Unit,
    isRunning: Boolean,
    onToggleVisualizer: () -> Unit,
    isFabMenuExpanded: Boolean,
    onToggleFabMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isGlass = LocalIsGlassTheme.current
    val haptics = LocalHapticFeedback.current
    val navItems = remember { getNavItemsForTab(Tab.Audio) }
    val accentColor = mockupAccentColor()

    val toolbarColor = if (isGlass) {
        Color.White.copy(alpha = 0.15f)
    } else {
        Color.Black
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        val compact = maxWidth < 420.dp
        val showSelectedLabel = maxWidth >= 480.dp
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp, Alignment.CenterHorizontally)
        ) {
            HorizontalFloatingToolbar(
                expanded = true,
                modifier = Modifier
                    // Weighted so the fixed-size action button is measured first;
                    // otherwise the toolbar eats the row and squashes it.
                    .weight(1f, fill = false)
                    .widthIn(max = 460.dp)
                    .shadow(if (isGlass) 0.dp else 12.dp, CircleShape),
                colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                    toolbarContainerColor = toolbarColor
                )
            ) {
                navItems.forEach { item ->
                    FloatingToolbarNavItem(
                        item = item,
                        selected = selectedTab == item.tab,
                        showLabel = showSelectedLabel,
                        compact = compact,
                        onSelect = onTabSelected
                    )
                }
            }

        // Opening eases in; closing snaps out faster.
        val fabOpen = isFabMenuExpanded
        val fabEnterSpec = tween<Float>(240, easing = FastOutSlowInEasing)
        val fabExitSpec = tween<Float>(170, easing = FastOutSlowInEasing)

        val fabBg by animateColorAsState(
            targetValue = when {
                isRunning -> MaterialTheme.colorScheme.error // Stop is Red
                fabOpen -> accentColor
                isGlass -> Color.White.copy(alpha = 0.25f)
                else -> GlyphGreen // Play is #d5fc2d
            },
            animationSpec = tween(if (fabOpen) 240 else 170, easing = FastOutSlowInEasing),
            label = "fabBg"
        )

        val fabRotation by animateFloatAsState(
            targetValue = if (fabOpen) 90f else 0f,
            animationSpec = if (fabOpen) fabEnterSpec else fabExitSpec,
            label = "fabRotation"
        )

        val fabScale by animateFloatAsState(
            targetValue = if (fabOpen) 1.05f else 1.0f,
            animationSpec = if (fabOpen) fabEnterSpec else fabExitSpec,
            label = "fabScale"
        )

        // Subtle idle breathing pulse when visualizer is idle and menu is closed
        val infiniteTransition = rememberInfiniteTransition(label = "fabIdleBreath")
        val idlePulse by infiniteTransition.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(
                animation = tween(1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "idlePulse"
        )

        Surface(
            modifier = Modifier
                .size(if (compact) 48.dp else 54.dp)
                .graphicsLayer {
                    scaleX = fabScale
                    scaleY = fabScale
                }
                .shadow(if (isGlass) 0.dp else 8.dp, CircleShape),
            shape = CircleShape,
            color = fabBg,
            contentColor = if (isRunning || isGlass) Color.White else MaterialTheme.colorScheme.onPrimary
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        if (isRunning && !isFabMenuExpanded) {
                            onToggleVisualizer()
                        } else {
                            onToggleFabMenu()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = when {
                        isFabMenuExpanded -> "CLOSE"
                        isRunning -> "STOP"
                        else -> "WAVEFORM"
                    },
                    transitionSpec = {
                        (scaleIn(
                            initialScale = 0.4f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ) + fadeIn(animationSpec = tween(180))) togetherWith (scaleOut(
                            targetScale = 0.4f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        ) + fadeOut(animationSpec = tween(120)))
                    },
                    label = "fabIconContent"
                ) { state ->
                    when (state) {
                        "CLOSE" -> {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close Menu",
                                modifier = Modifier
                                    .size(28.dp)
                                    .graphicsLayer { rotationZ = fabRotation }
                            )
                        }
                        "STOP" -> {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop Visualizer",
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        else -> {
                            androidx.compose.foundation.Image(
                                painter = painterResource(id = R.drawable.ic_waveform_selector),
                                contentDescription = "Input Selector / Start Visualizer",
                                colorFilter = ColorFilter.tint(if (isGlass) Color.White else Color.Black),
                                modifier = Modifier
                                    .size(32.dp)
                                    .graphicsLayer {
                                        scaleX = idlePulse
                                        scaleY = idlePulse
                                    }
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun FloatingToolbarNavItem(
    item: TabItem,
    selected: Boolean,
    showLabel: Boolean,
    compact: Boolean = false,
    onSelect: (Tab) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val transition = updateTransition(targetState = selected, label = "navItem_${item.tab.name}")

    val containerColor by transition.animateColor(
        transitionSpec = { spring(stiffness = Spring.StiffnessMedium) },
        label = "containerColor"
    ) { isSelected ->
        if (isSelected) {
            if (LocalIsGlassTheme.current) Color.White.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.12f)
        } else {
            Color.Transparent
        }
    }
    val contentColor by transition.animateColor(
        transitionSpec = { spring(stiffness = Spring.StiffnessMedium) },
        label = "contentColor"
    ) { isSelected ->
        if (isSelected) Color.White
        else if (LocalIsGlassTheme.current) Color.White.copy(alpha = 0.65f)
        else Color.White.copy(alpha = 0.82f)
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.91f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pressScale"
    )

    Row(
        modifier = Modifier
            .scale(pressScale)
            .clip(RoundedCornerShape(percent = 50))
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Tab
            ) {
                if (!selected) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelect(item.tab)
                }
            }
            .widthIn(min = if (compact) 42.dp else 48.dp)
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 10.dp else 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Crossfade(
            targetState = selected,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "iconCrossfade"
        ) { isSelected ->
            val icon = item.icon
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = item.label,
                    tint = if (isSelected) Color.White
                    else if (LocalIsGlassTheme.current) Color.White.copy(alpha = 0.65f)
                    else Color.White.copy(alpha = 0.82f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = selected && showLabel,
            enter = fadeIn(
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            ) + expandHorizontally(
                animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium),
                expandFrom = Alignment.Start
            ),
            exit = fadeOut(
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            ) + shrinkHorizontally(
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                shrinkTowards = Alignment.Start
            )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.label,
                    color = contentColor,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private data class TabItem(
    val tab: Tab,
    val icon: ImageVector? = null,
    val iconRes: Int? = null,
    val label: String
)

private fun getTabItem(tab: Tab): TabItem = when (tab) {
    Tab.Device -> TabItem(Tab.Device, icon = Icons.Rounded.Smartphone, label = "Device")
    Tab.Music -> TabItem(Tab.Music, icon = Icons.Rounded.LibraryMusic, label = "Music")
    Tab.Audio -> TabItem(Tab.Audio, icon = Icons.Rounded.GraphicEq, label = "Audio")
    Tab.Leaderboard -> TabItem(Tab.Leaderboard, icon = Icons.Rounded.EmojiEvents, label = "Leaderboard")
    Tab.Spotify -> TabItem(Tab.Spotify, icon = Icons.Rounded.MusicNote, label = "Spotify")
    Tab.Info -> TabItem(Tab.Info, icon = Icons.Rounded.Info, label = "Info")
    Tab.Settings -> TabItem(Tab.Settings, icon = Icons.Rounded.Settings, label = "Settings")
    else -> TabItem(tab, label = tab.label)
}

private fun getNavItemsForTab(tab: Tab): List<TabItem> {
    return com.glyphix.app.music.primaryGlyphixTabs().map { getTabItem(it) }
}

/**
 * Speed-Dial Capture Source Menu replicating `Assets/FAB menu.png`.
 * Sweeps in from the right edge with spring dynamics when the Play button is pressed.
 */
@Composable
fun SpeedDialFabMenu(
    isExpanded: Boolean,
    isRunning: Boolean = false,
    onToggleVisualizer: (() -> Unit)? = null,
    currentSource: AudioCaptureService.CaptureSource,
    onSelectSource: (AudioCaptureService.CaptureSource) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isExpanded) return

    val isGlass = LocalIsGlassTheme.current
    val accentColor = mockupAccentColor()
    val pillBg = if (isGlass) {
        Color.White.copy(alpha = 0.20f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.95f)
    }
    val pillTextColor = if (isGlass) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val haptics = LocalHapticFeedback.current

    val sources = remember(isRunning) {
        val list = mutableListOf<Triple<String, ImageVector, AudioCaptureService.CaptureSource>>()
        if (isRunning) {
            list.add(Triple("Stop Visualizer", Icons.Rounded.Stop, AudioCaptureService.CaptureSource.INTERNAL))
        }
        if (com.glyphix.app.music.MusicIntegration.available) {
            list.add(Triple("Built-in Music", Icons.Rounded.LibraryMusic, AudioCaptureService.CaptureSource.SIMPMUSIC))
        }
        list.addAll(listOf(
            Triple("Smart Source", Icons.Rounded.StarOutline, AudioCaptureService.CaptureSource.SMART),
            Triple("Screen Capture", Icons.Rounded.Image, AudioCaptureService.CaptureSource.INTERNAL),
            Triple("Android Visualizer", Icons.Rounded.MusicNote, AudioCaptureService.CaptureSource.VIZUALIZER),
            Triple("Microphone", Icons.Rounded.Mic, AudioCaptureService.CaptureSource.MIC),
            Triple("Spotify Player", Icons.Rounded.MusicNote, AudioCaptureService.CaptureSource.SPOTIFY),
            Triple("Desktop Companion (UDP)", Icons.Rounded.Wifi, AudioCaptureService.CaptureSource.NETWORK)
        ))
        list
    }

    val density = LocalDensity.current
    val xOffsetPx = with(density) { (-16).dp.roundToPx() }
    val yOffsetPx = with(density) { (-105).dp.roundToPx() }

    Popup(
        alignment = Alignment.BottomEnd,
        offset = IntOffset(xOffsetPx, yOffsetPx),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        AnimatedVisibility(
            visible = isExpanded,
            enter = slideInHorizontally(
                initialOffsetX = { fullWidth -> fullWidth + 400 },
                animationSpec = tween(260, easing = FastOutSlowInEasing)
            ) + fadeIn(animationSpec = tween(180)),
            exit = slideOutHorizontally(
                targetOffsetX = { fullWidth -> fullWidth + 400 },
                animationSpec = tween(160, easing = FastOutSlowInEasing)
            ) + fadeOut(animationSpec = tween(110))
        ) {
            StaggeredEntranceColumn(
                modifier = modifier.padding(end = 16.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.End
            ) {
                if (isRunning) {
                    AnimatedItem {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.error,
                            shadowElevation = if (isGlass) 0.dp else 4.dp,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                onToggleVisualizer?.invoke()
                                onDismiss()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = "Stop",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                                Text(
                                    text = "Stop Visualizer",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                sources.forEach { (name, icon, source) ->
                    AnimatedItem {
                        val itemBg = pillBg
                        val itemTextColor = pillTextColor

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = itemBg,
                            border = if (isGlass) {
                                BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))
                            } else {
                                BorderStroke(
                                    0.5.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                                )
                            },
                            shadowElevation = if (isGlass) 0.dp else 4.dp,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelectSource(source)
                                onDismiss()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = name,
                                    tint = itemTextColor,
                                    modifier = Modifier.size(24.dp)
                                )
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp
                                    ),
                                    color = itemTextColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hamburger Quick Configuration Dropdown Menu replicating `Assets/Hamburger Menu.png`.
 * Perfectly aligned directly beneath the top bar hamburger button with 0 gap and spring scale animation.
 */
@Composable
fun HamburgerDropdownMenu(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    onSelectGlyphs: () -> Unit,
    onSelectSpotify: () -> Unit = {},
    onSelectHaptics: () -> Unit,
    onSelectOverlays: () -> Unit,
    onSelectTorch: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isOpen) return

    val isGlass = LocalIsGlassTheme.current
    val menuBg = if (isGlass) Color.White.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surface
    val textPrimary = mockupTextColor()
    val textSecondary = mockupSubtextColor()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val xOffsetPx = with(density) { 16.dp.roundToPx() }
    val yOffsetPx = with(density) { 52.dp.roundToPx() }

    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(xOffsetPx, yOffsetPx),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        AnimatedVisibility(
            visible = isOpen,
            // Only the card animates: ease in on open, ease out on close.
            enter = scaleIn(
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f),
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                initialScale = 0.94f
            ) + fadeIn(animationSpec = tween(200)),
            exit = scaleOut(
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f),
                animationSpec = tween(180, easing = LinearOutSlowInEasing),
                targetScale = 0.94f
            ) + fadeOut(animationSpec = tween(140))
        ) {
            Surface(
                modifier = modifier
                    .width(230.dp)
                    .shadow(elevation = if (isGlass) 0.dp else 8.dp, shape = RoundedCornerShape(16.dp)),
                shape = RoundedCornerShape(16.dp),
                color = menuBg,
                border = if (isGlass) BorderStroke(1.dp, Color.White.copy(alpha = 0.40f)) else BorderStroke(0.5.dp, textPrimary.copy(alpha = 0.12f))
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HamburgerMenuItem(
                        title = "Glyphs Controls",
                        subtitle = "Zones, effects & calibration",
                        icon = Icons.AutoMirrored.Rounded.TrendingUp,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectGlyphs()
                            onDismiss()
                        }
                    )
                    HorizontalDivider(
                        color = textPrimary.copy(alpha = 0.06f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )

                    HamburgerMenuItem(
                        title = "Spotify Player",
                        subtitle = "Inbuilt music & search",
                        icon = Icons.Rounded.MusicNote,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectSpotify()
                            onDismiss()
                        }
                    )
                    HorizontalDivider(
                        color = textPrimary.copy(alpha = 0.06f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )

                    HamburgerMenuItem(
                        title = "Haptics",
                        subtitle = "Configure Haptic Viz",
                        icon = Icons.Rounded.GraphicEq,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectHaptics()
                            onDismiss()
                        }
                    )
                    HorizontalDivider(
                        color = textPrimary.copy(alpha = 0.06f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )

                    HamburgerMenuItem(
                        title = "Overlays",
                        subtitle = "Visuals & configurations",
                        icon = Icons.Rounded.Info,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectOverlays()
                            onDismiss()
                        }
                    )
                    HorizontalDivider(
                        color = textPrimary.copy(alpha = 0.06f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )

                    HamburgerMenuItem(
                        title = "Torch",
                        subtitle = "Configure Torch",
                        icon = Icons.Rounded.FlashlightOn,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectTorch()
                            onDismiss()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HamburgerMenuItem(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val textPrimary = mockupTextColor()
    val textSecondary = mockupSubtextColor()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = mockupAccentColor(),
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                ),
                color = textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = textSecondary
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = textSecondary.copy(alpha = 0.6f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Standard Mockup Card Container adapting to Glass & dynamic themes.
 */
@Composable
fun MockupCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    containerColor: Color = mockupSurfaceColor(),
    content: @Composable ColumnScope.() -> Unit
) {
    val isGlass = LocalIsGlassTheme.current

    if (isGlass) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .animateContentSize(spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow))
                .clip(shape)
        ) {
            // Original Glass Blur & Gradient Layer
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            renderEffect = RenderEffect.createBlurEffect(15f, 15f, Shader.TileMode.CLAMP).asComposeRenderEffect()
                        }
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.20f),
                                    Color.White.copy(alpha = 0.08f)
                                )
                            )
                        )
                )
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.White.copy(alpha = 0.12f))
                )
            }

            // Top specular edge highlight & Border
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawWithContent {
                        drawContent()
                        // Top edge highlight
                        drawPath(
                            path = androidx.compose.ui.graphics.Path().apply {
                                val r = 24.dp.toPx()
                                moveTo(0f, r)
                                quadraticTo(0f, 0f, r, 0f)
                                lineTo(size.width - r, 0f)
                                quadraticTo(size.width, 0f, size.width, r)
                            },
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.0f),
                                    Color.White.copy(alpha = 0.6f),
                                    Color.White.copy(alpha = 0.0f)
                                )
                            ),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
                        )
                    }
                    .border(
                        BorderStroke(0.5.dp, Color.White.copy(alpha = 0.35f)),
                        shape = shape
                    )
                    .padding(20.dp),
                content = content
            )
        }
    } else {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .animateContentSize(spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow))
                .shadow(elevation = 1.dp, shape = shape),
            shape = shape,
            color = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                content = content
            )
        }
    }
}

/**
 * Mockup Pill Button with theme colors and optional expandable chevron.
 */
@Composable
fun MockupPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isExpanded: Boolean = false,
    showChevron: Boolean = false
) {
    val isGlass = LocalIsGlassTheme.current
    val accentColor = mockupAccentColor()
    val pillBg = if (isExpanded) {
        if (isGlass) Color.White.copy(alpha = 0.35f) else accentColor
    } else {
        if (isGlass) Color.White.copy(alpha = 0.2f) else MaterialTheme.colorScheme.primaryContainer
    }
    val pillTextColor = if (isExpanded) {
        if (isGlass) Color.White else MaterialTheme.colorScheme.onPrimary
    } else {
        if (isGlass) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
    }
    val haptics = LocalHapticFeedback.current

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = pillBg,
        border = if (isGlass) BorderStroke(0.5.dp, Color.White.copy(alpha = 0.35f)) else null,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onClick()
        },
        modifier = modifier.widthIn(min = 110.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                ),
                color = pillTextColor
            )
            if (showChevron) {
                Spacer(Modifier.width(6.dp))
                val rotation by animateFloatAsState(
                    targetValue = if (isExpanded) 180f else 0f,
                    label = "chevron_rot"
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = pillTextColor,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = rotation }
                )
            }
        }
    }
}

/**
 * Mockup Pill Toggle with theme colors.
 */
@Composable
fun MockupPillToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val isGlass = LocalIsGlassTheme.current
    val accentColor = mockupAccentColor()
    val pillBg = if (checked) {
        if (isGlass) Color.White.copy(alpha = 0.35f) else accentColor
    } else {
        if (isGlass) Color.White.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surfaceVariant
    }
    val pillTextColor = if (checked) {
        if (isGlass) Color.White else MaterialTheme.colorScheme.onPrimary
    } else {
        mockupSubtextColor()
    }
    val haptics = LocalHapticFeedback.current

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = pillBg,
        border = if (isGlass) BorderStroke(0.5.dp, Color.White.copy(alpha = 0.3f)) else null,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onCheckedChange(!checked)
        },
        modifier = modifier
    ) {
        Text(
            text = if (checked) "ON" else "OFF",
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            ),
            color = pillTextColor,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
        )
    }
}
