package com.monicapass.kmp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.M3eStandardEasing
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled

@Composable
internal fun vaultRowColor(selected: Boolean, hovered: Boolean = false): Color {
    val colors = MaterialTheme.colorScheme
    val target = when {
        selected -> lerp(colors.surfaceContainer, colors.secondaryContainer, .72f)
        hovered -> colors.surfaceContainerHigh
        else -> colors.surfaceContainerLow
    }
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = if (desktopMotionEnabled()) tween(140, easing = M3eStandardEasing) else snap(),
        label = "VaultRowColor",
    )
    return animated
}

@Composable
internal fun Modifier.vaultSelectionMark(selected: Boolean): Modifier {
    if (!selected) return this
    val accent = MaterialTheme.colorScheme.primary
    return drawBehind {
        val width = 3.5.dp.toPx()
        val height = 24.dp.toPx().coerceAtMost(size.height)
        val inset = 4.dp.toPx()
        val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - width
        drawRoundRect(accent, Offset(x, (size.height - height) / 2), Size(width, height), CornerRadius(width / 2))
    }
}
