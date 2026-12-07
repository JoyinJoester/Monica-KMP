package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Monica Desktop Material 3 Expressive surface and shape system.
 * Uses calm symmetrical containers, subtle tonal washes, and clear depth tiers
 * instead of heavy solid accent slabs.
 */
internal object DesktopExpressive {
    val pane: Shape = RoundedCornerShape(22.dp)
    val identity: Shape = RoundedCornerShape(24.dp)
    val badge: Shape = RoundedCornerShape(16.dp)
    val dialog: Shape = RoundedCornerShape(28.dp)
    val chipRadiusIdle = 12.dp
    val chipRadiusSelected = 20.dp
    val rowRadiusIdle = 14.dp
    val rowRadiusSelected = 20.dp
}

/**
 * Editorial tonal hero wash for desktop detail headers (Passwords, Passkeys,
 * KeePass, Bitwarden, MDBX). Carries the active palette's primary hue with
 * restraint so titles, icons, and metadata stay razor-legible in Light, Dark,
 * and OLED Pure Black modes.
 */
@Composable
internal fun Modifier.desktopHeroContainer(shape: Shape = DesktopExpressive.identity): Modifier {
    val colors = MaterialTheme.colorScheme
    val brush = Brush.horizontalGradient(
        colors = listOf(
            colors.primaryContainer.copy(alpha = 0.30f),
            colors.surfaceContainerLow,
        ),
    )
    return this
        .clip(shape)
        .background(colors.surfaceContainerLow)
        .background(brush)
        .border(BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.30f)), shape)
}

/** Subtle border stroke that gives tonal cards crisp separation on desktop displays and OLED black. */
@Composable
internal fun desktopCardBorder(): BorderStroke =
    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f))
