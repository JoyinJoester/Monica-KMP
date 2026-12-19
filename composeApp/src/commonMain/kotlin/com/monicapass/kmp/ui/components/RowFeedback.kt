package com.monicapass.kmp.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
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
import com.monicapass.kmp.ui.desktop.desktopFeedback
import com.monicapass.kmp.ui.desktop.isDesktopUi

/** Desktop combinedClickable owns hover, focus and press. Touch keeps its native indication. */
@Composable
internal fun Modifier.vaultRowFeedback(source: MutableInteractionSource, enabled: Boolean = true): Modifier =
    if (isDesktopUi) rowMarker(source, enabled) else hoverable(source, enabled)

/** Draw in the leading gutter so focus stays visible alongside selection and destructive colors. */
@Composable
internal fun Modifier.rowMarker(source: InteractionSource, enabled: Boolean = true): Modifier {
    if (!enabled) return this
    val focus by source.collectIsFocusedAsState()
    val hover by source.collectIsHoveredAsState()
    val press by source.collectIsPressedAsState()
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val stateOpacity = desktopFeedback(when {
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
        if (focus || (!desktop && (press || hover))) {
            val width = 3.dp.toPx()
            val height = minOf(size.height, (if (focus || press) 24.dp else 14.dp).toPx())
            val inset = if (desktop) 1.dp.toPx() else 2.dp.toPx()
            val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - width
            drawRoundRect(
                color = if (focus || press) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.6f),
                topLeft = Offset(x, (size.height - height) / 2),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2),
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
