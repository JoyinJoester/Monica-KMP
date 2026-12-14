package com.monicapass.kmp.ui.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Mouse menu geometry; text still follows the user's density and font scale. */
internal object DesktopMenuDefaults {
    val minWidth = 160.dp
    val maxWidth = 300.dp
    @Composable
    fun scaledMaxWidth() = maxWidth * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)

    val padding = 4.dp
    val radius = 12.dp
    val rowRadius = 6.dp
    val rowHeight = 32.dp
    val iconSize = 18.dp
    val gap = 8.dp
    val trayWidth = 208.dp
    val trayHeight = 176.dp

    @Composable
    fun labelStyle() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)
}
