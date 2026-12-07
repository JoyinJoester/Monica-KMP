package com.monicapass.kmp.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** App value binding with Material's track, handle, interaction feedback and semantics. */
@Composable
internal fun MonicaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    state.value = value
    Slider(
        state = state,
        onValueChange = onValueChange,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interactionSource,
        thumb = {
            // Slider measures its input surface from the thumb slot. Keep the official
            // 44 dp handle centered in a 48 dp slot so desktop edge clicks also work.
            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                SliderDefaults.Thumb(interactionSource, colors = colors, enabled = enabled)
            }
        },
        track = { sliderState ->
            if (steps > 12) {
                SliderDefaults.Track(
                    sliderState = sliderState,
                    colors = colors,
                    enabled = enabled,
                    drawTick = { _, _ -> },
                )
            } else {
                SliderDefaults.Track(
                    sliderState = sliderState,
                    colors = colors,
                    enabled = enabled,
                )
            }
        },
    )
}
