package com.monicapass.kmp.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Draw in the leading gutter so focus stays visible alongside selection and destructive colors. */
@Composable
internal fun Modifier.rowMarker(source: InteractionSource, enabled: Boolean = true): Modifier {
    if (!enabled) return this
    val focus by source.collectIsFocusedAsState()
    val hover by source.collectIsHoveredAsState()
    val press by source.collectIsPressedAsState()
    val colors = MaterialTheme.colorScheme
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val visibility = com.monicapass.kmp.ui.desktop.desktopFeedback(if (focus || hover || press) 1f else 0f)
    val extent = com.monicapass.kmp.ui.desktop.desktopFeedback(if (focus || press) 24f else 14f)
    val stateOpacity = com.monicapass.kmp.ui.desktop.desktopFeedback(when {
        press -> .12f
        hover -> .06f
        focus -> .08f
        else -> 0f
    })
    return drawWithContent {
        if (desktop) drawRoundRect(colors.onSurface,
            cornerRadius = CornerRadius(8.dp.toPx()),
            alpha = if (press) .12f else stateOpacity.value)
        drawContent()
        // Keyboard focus and press are immediately visible; hover may fade in/out.
        val opacity = if (focus || press) 1f else if (desktop) visibility.value else if (hover) 1f else 0f
        if (opacity > 0f && (!desktop || focus)) {
            val width = 3.dp.toPx()
            val height = minOf(size.height, (if (focus || press) 24.dp else if (desktop) extent.value.dp else 14.dp).toPx())
            val inset = 2.dp.toPx()
            val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - width
            drawRoundRect(
                color = if (focus || press) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.6f),
                topLeft = Offset(x, (size.height - height) / 2),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2),
                alpha = opacity,
            )
        }
    }
}

@Composable
internal fun Modifier.rowAction(
    enabled: Boolean = true,
    role: Role? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    onClick: () -> Unit,
): Modifier = rowMarker(interactionSource, enabled)
    .clickable(interactionSource = interactionSource, indication = null, enabled = enabled, role = role, onClick = onClick)
