/*
 * Adapted from ImageToolbox FancySlider.kt and Monica for Android's MonicaSlider.
 * Copyright (c) 2026 T8RIN (Malik Mukhametzyanov)
 * Licensed under the Apache License, Version 2.0.
 * https://www.apache.org/licenses/LICENSE-2.0
 * Distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND.
 *
 * Modified for Monica KMP, 2026-12-03: common Compose drawing and Material input,
 * desktop hover/keyboard interaction, and app/framework motion preferences.
 * See composeResources/files/licenses/ImageToolbox-NOTICE.txt.
 */
package com.monicapass.kmp.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.PI

internal val LocalSliderAnimationsEnabled = staticCompositionLocalOf { true }

/** The Android filled track and rolling thumb, retaining Material's input and semantics. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MonicaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(
        activeTrackColor = MaterialTheme.colorScheme.primaryContainer,
        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        thumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
        activeTickColor = MaterialTheme.colorScheme.onPrimaryContainer,
        inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val layoutDirection = LocalLayoutDirection.current
    val durationScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motion = LocalSliderAnimationsEnabled.current && durationScale > 0f
    var trackWidth by remember { mutableIntStateOf(0) }
    val thumbDiameter = with(LocalDensity.current) { 26.dp.toPx() }
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f
    val direction = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
    val targetRotation = direction * fraction * trackWidth / (PI.toFloat() * thumbDiameter) * 360f
    // Enter at the measured position without a startup spin; interpolate discrete detents
    // so repeating petals remain visibly rolling. Reduced motion keeps the wheel fixed.
    val wheelRotation by if (motion && trackWidth > 0) {
        animateFloatAsState(targetRotation, tween(80, easing = LinearEasing), label = "sliderWheelRotation")
    } else {
        rememberUpdatedState(0f)
    }

    val sliderState = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    sliderState.value = value
    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        modifier = modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp),
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interactionSource,
        thumb = {
            Spacer(Modifier.zIndex(1f).size(26.dp)
                .graphicsLayer { rotationZ = wheelRotation }
                .indication(interactionSource, ripple(bounded = false, radius = 24.dp))
                .hoverable(interactionSource, enabled)
                .background(if (enabled) colors.thumbColor else colors.disabledThumbColor, SliderWheelShape))
        },
        track = {
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxWidth().height(38.dp).onSizeChanged { trackWidth = it.width }) {
                    val active = if (enabled) colors.activeTrackColor else colors.disabledActiveTrackColor
                    val inactive = if (enabled) colors.inactiveTrackColor else colors.disabledInactiveTrackColor
                    val activeTick = if (enabled) colors.activeTickColor else colors.disabledActiveTickColor
                    val inactiveTick = if (enabled) colors.inactiveTickColor else colors.disabledInactiveTickColor
                    val isRtl = layoutDirection == LayoutDirection.Rtl
                    val cap = size.height / 2f
                    drawRoundRect(inactive, Offset(-cap, 0f), Size(size.width + cap * 2, size.height), CornerRadius(cap))
                    val left = if (isRtl) size.width * (1f - fraction) - cap else -cap
                    drawRoundRect(active, Offset(left, 0f), Size(size.width * fraction + cap * 2, size.height), CornerRadius(cap))
                    if (steps > 0) {
                        val intervals = (steps.toLong() + 1).coerceAtMost(100).toInt()
                        for (index in 0..intervals) {
                            val tick = index.toFloat() / intervals
                            val visual = if (isRtl) 1f - tick else tick
                            drawCircle(if (tick <= fraction) activeTick else inactiveTick,
                                radius = 1.dp.toPx(), center = Offset(size.width * visual, center.y))
                        }
                    }
                }
            }
        },
    )
}
