package com.monicapass.kmp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled

@Composable
internal fun vaultRowColor(selected: Boolean, hovered: Boolean = false): Color {
    val colors = MaterialTheme.colorScheme
    val target = when {
        selected -> colors.secondaryContainer
        hovered -> colors.surfaceContainerHigh
        else -> colors.surfaceContainerLow
    }
    val motion = desktopMotionEnabled()
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "VaultRowColor",
    )
    return if (motion) animated else target
}

/** Expressive M3E corner morph when a desktop list row becomes active/selected. */
@Composable
internal fun vaultRowShape(selected: Boolean): Shape {
    val target = if (selected) DesktopExpressive.rowRadiusSelected else DesktopExpressive.rowRadiusIdle
    val motion = desktopMotionEnabled()
    val radius by animateDpAsState(
        targetValue = target,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "VaultRowRadius",
    )
    return RoundedCornerShape(if (motion) radius else target)
}

@Composable
internal fun Modifier.vaultSelectionMark(selected: Boolean): Modifier {
    if (!selected) return this
    val accent = MaterialTheme.colorScheme.primary
    return drawBehind {
        val width = 3.dp.toPx()
        val height = 20.dp.toPx().coerceAtMost(size.height * 0.52f)
        val inset = 5.dp.toPx()
        val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - width
        drawRoundRect(
            color = accent,
            topLeft = Offset(x, (size.height - height) / 2f),
            size = Size(width, height),
            cornerRadius = CornerRadius(width / 2f),
        )
    }
}
