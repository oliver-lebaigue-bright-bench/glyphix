package com.glyphix.app.ui.PrimaryScreens

import androidx.activity.compose.BackHandler

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glyphix.app.R
import com.glyphix.app.model.HapticMode
import com.glyphix.app.ui.*
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HapticsScreen(
    hapticMotorEnabled: Boolean,
    onHapticMotorEnabledChanged: (Boolean) -> Unit,
    hapticMode: HapticMode,
    onHapticModeChanged: (HapticMode) -> Unit,
    hapticFreqMin: Float,
    hapticFreqMax: Float,
    onHapticFreqRangeChanged: (Float, Float) -> Unit,
    hapticMultiplier: Float,
    onHapticMultiplierChanged: (Float) -> Unit,
    hapticAudioGain: Float,
    onHapticAudioGainChanged: (Float) -> Unit,
    hapticGamma: Float,
    onHapticGammaChanged: (Float) -> Unit,
    hapticBeatSensitivity: Float,
    onHapticBeatSensitivityChanged: (Float) -> Unit,
    hapticBeatGamma: Float,
    onHapticBeatGammaChanged: (Float) -> Unit,
    hapticAmplitudeProvider: () -> Float,
    isBeatDetectedProvider: () -> Boolean,
    padding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(),
    onDismiss: (() -> Unit)? = null,
) {
    if (onDismiss != null) {
        BackHandler { onDismiss() }
    }
    val scrollState = rememberScrollState()
    val haptics = LocalHapticFeedback.current

    StaggeredEntranceColumn(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = LocalAppSpacing.current.edge),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onDismiss != null) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            AnimatedItem {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlyphixBackButton(onClick = onDismiss)
                    Spacer(modifier = Modifier.width(16.dp))
                    ScreenTitle(text = "Haptics", modifier = Modifier.padding(bottom = 0.dp))
                }
            }
        }

        AnimatedItem {
            AnimatedToggleCard(
                title = stringResource(R.string.haptics_motor_title),
                checked = hapticMotorEnabled,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onHapticMotorEnabledChanged(enabled)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        AnimatedVisibility(
            visible = hapticMotorEnabled,
            enter = fadeIn(animationSpec = tween(durationMillis = 320)) +
                slideInVertically(
                    animationSpec = tween(durationMillis = 420),
                    initialOffsetY = { fullHeight -> fullHeight / 3 }
                ),
            exit = fadeOut(animationSpec = tween(durationMillis = 220)) +
                slideOutVertically(
                    animationSpec = tween(durationMillis = 280),
                    targetOffsetY = { fullHeight -> fullHeight / 5 }
                )
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                AnimatedItem {
                    ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                        CardHeader(
                            title = stringResource(
                                R.string.haptics_amplitude_label,
                                hapticMultiplier
                            )
                        )
                        ExpressiveSlider(
                            value = hapticMultiplier,
                            onValueChange = onHapticMultiplierChanged,
                            valueRange = 0.3f..1.5f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        BodyText(
                            text = stringResource(R.string.haptics_motor_multiplier_desc),
                            size = 12.sp,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }

                AnimatedItem {
                    ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                        CardHeader(
                            title = stringResource(
                                R.string.haptics_frequency_label,
                                hapticFreqMin.toInt(),
                                hapticFreqMax.toInt()
                            )
                        )

                        val currentRange =
                            invLerpLog(hapticFreqMin, 20f, 1000f)..invLerpLog(hapticFreqMax, 20f, 1000f)

                        ExpressiveRangeSlider(
                            value = currentRange,
                            onValueChange = { newRange ->
                                val newMin = lerpLog(newRange.start, 20f, 1000f)
                                val newMax = lerpLog(newRange.endInclusive, 20f, 1000f)

                                if (newMax - newMin >= 10f) {
                                    onHapticFreqRangeChanged(newMin, newMax)
                                }
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier.fillMaxWidth()
                        )

                        BodyText(
                            text = stringResource(R.string.haptics_frequency_desc),
                            size = 12.sp
                        )
                    }
                }

                AnimatedItem {
                    ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                        CardHeader(title = stringResource(R.string.haptics_mode_label))
                        ExpressiveSplitButton(
                            items = HapticMode.entries,
                            selectedItem = hapticMode,
                            onItemSelection = onHapticModeChanged,
                            labelProvider = { mode ->
                                stringResource(
                                    when (mode) {
                                        HapticMode.BASS_TO_AMPLITUDE -> R.string.haptics_mode_bass
                                        HapticMode.BEAT_DETECTION -> R.string.haptics_mode_beat
                                    }
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (hapticMode == HapticMode.BASS_TO_AMPLITUDE) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        AnimatedItem {
                            ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                                CardHeader(
                                    title = stringResource(
                                        R.string.haptics_audio_gain_label,
                                        hapticAudioGain
                                    )
                                )
                                ExpressiveSlider(
                                    value = hapticAudioGain,
                                    onValueChange = onHapticAudioGainChanged,
                                    valueRange = 0.5f..4.0f,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        AnimatedItem {
                            ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                                CardHeader(
                                    title = stringResource(
                                        R.string.haptics_gamma_label,
                                        hapticGamma
                                    )
                                )
                                ExpressiveSlider(
                                    value = hapticGamma,
                                    onValueChange = onHapticGammaChanged,
                                    valueRange = 1.0f..3.0f,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                if (hapticMode == HapticMode.BEAT_DETECTION) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        AnimatedItem {
                            ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                                CardHeader(
                                    title = stringResource(
                                        R.string.haptics_sensitivity_label,
                                        hapticBeatSensitivity
                                    )
                                )
                                ExpressiveSlider(
                                    value = hapticBeatSensitivity,
                                    onValueChange = onHapticBeatSensitivityChanged,
                                    valueRange = 0.3f..6.0f,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        AnimatedItem {
                            ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                                CardHeader(
                                    title = stringResource(
                                        R.string.haptics_speed_label,
                                        hapticBeatGamma
                                    )
                                )
                                ExpressiveSlider(
                                    value = hapticBeatGamma,
                                    onValueChange = onHapticBeatGammaChanged,
                                    valueRange = 4.0f..15.0f,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        AnimatedItem {
                            BodyText(
                                text = stringResource(R.string.haptics_beat_detection_desc),
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                }

                AnimatedItem {
                    ExpressiveCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
                    ) {
                        CardHeader(title = "Haptic Monitor")

                        val primaryColor = MaterialTheme.colorScheme.primary
                        val isBeatDetected = isBeatDetectedProvider()

                        val flashColor by animateColorAsState(
                            targetValue = if (isBeatDetected) Color.White else primaryColor.copy(
                                alpha = 0.8f
                            ),
                            animationSpec = if (isBeatDetected) snap() else spring(stiffness = Spring.StiffnessVeryLow),
                            label = "flashColor"
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .drawBehind {
                                    val amplitude = hapticAmplitudeProvider()
                                    drawRect(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                flashColor.copy(alpha = 0.1f * amplitude),
                                                Color.Transparent
                                            ),
                                            center = center,
                                            radius = 300f
                                        )
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            MorphingPolygon(
                                isBeatDetectedProvider = isBeatDetectedProvider,
                                amplitudeProvider = hapticAmplitudeProvider,
                                color = flashColor,
                                modifier = Modifier.size(110.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(110.dp))
    }
}
