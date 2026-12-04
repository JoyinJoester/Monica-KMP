package com.monicapass.kmp.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.components.MorphShape
import com.monicapass.kmp.ui.components.RoundedPolygonShape

private val paletteBadgeMorph by lazy { Morph(ExpressiveShapeTokens.Circle, ExpressiveShapeTokens.Cookie9) }

/** Android-parity three-pigment swatch that morphs from Circle to Cookie9 when selected. */
@Composable
internal fun PaletteGlyph(
    colors: ColorScheme,
    selected: Boolean,
    modifier: Modifier = Modifier,
    motion: Boolean = true,
) {
    val target = if (selected) 1f else 0f
    val progress = if (motion) {
        val animated by animateFloatAsState(target, tween(300), label = "palette_badge_morph")
        animated
    } else target
    val shape = remember(progress) {
        when {
            progress <= 0.001f -> RoundedPolygonShape(ExpressiveShapeTokens.Circle)
            progress >= 0.999f -> RoundedPolygonShape(ExpressiveShapeTokens.Cookie9)
            else -> MorphShape(paletteBadgeMorph, progress)
        }
    }
    Column(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .border((0.5f + progress).dp, colors.outline.copy(alpha = 0.35f + 0.55f * progress), shape),
    ) {
        Spacer(Modifier.fillMaxWidth().weight(1f).background(colors.surfaceContainerHigh))
        Row(Modifier.fillMaxWidth().weight(1f)) {
            Spacer(Modifier.fillMaxHeight().weight(1f).background(colors.primary))
            Spacer(Modifier.fillMaxHeight().weight(1f).background(colors.tertiary))
        }
    }
}
