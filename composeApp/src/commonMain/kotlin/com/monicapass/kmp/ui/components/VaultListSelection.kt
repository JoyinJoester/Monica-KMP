package com.monicapass.kmp.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun vaultRowColor(selected: Boolean) = with(MaterialTheme.colorScheme) {
    if (selected) lerp(surfaceContainerLow, secondaryContainer, .55f) else surfaceContainerLow
}

@Composable
internal fun Modifier.vaultSelectionMark(selected: Boolean): Modifier {
    if (!selected) return this
    val accent = MaterialTheme.colorScheme.primary
    return drawBehind {
        val width = 3.dp.toPx()
        val height = 24.dp.toPx().coerceAtMost(size.height)
        val inset = 3.dp.toPx()
        val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - width
        drawRoundRect(accent, Offset(x, (size.height - height) / 2), Size(width, height), CornerRadius(width / 2))
    }
}
