package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val field: Shape = RoundedCornerShape(14.dp)
    val banner: Shape = RoundedCornerShape(18.dp)
    val chipRadiusIdle = 12.dp
    val chipRadiusSelected = 20.dp
    val rowRadiusIdle = 14.dp
    val rowRadiusSelected = 20.dp
    val maxDetailWidth = 780.dp
    val maxEditorWidth = 760.dp
}

@Composable
internal fun Modifier.desktopHeroContainer(shape: Shape = DesktopExpressive.identity): Modifier {
    val colors = MaterialTheme.colorScheme
    return clip(shape).background(colors.surfaceContainer)
}

/** Subtle hairline divider color for internal card row separators on desktop. */
@Composable
internal fun desktopHairlineColor(): Color =
    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.20f)

/** Calm, underline-free filled field colors for desktop forms and editors. */
@Composable
internal fun desktopFilledTextFieldColors(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
): TextFieldColors = TextFieldDefaults.colors(
    focusedContainerColor = containerColor,
    unfocusedContainerColor = containerColor,
    disabledContainerColor = containerColor.copy(alpha = 0.6f),
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    errorIndicatorColor = Color.Transparent,
)

internal enum class DesktopBannerTone { INFO, WARNING, ERROR }

/** Structured tonal notice/error banner replacing loose text labels across desktop forms and auth flows. */
@Composable
internal fun DesktopInlineBanner(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    tone: DesktopBannerTone = DesktopBannerTone.INFO,
) {
    val colors = MaterialTheme.colorScheme
    val container = when (tone) {
        DesktopBannerTone.INFO -> colors.surfaceContainerHigh
        DesktopBannerTone.WARNING -> colors.tertiaryContainer
        DesktopBannerTone.ERROR -> colors.errorContainer
    }
    val textColor = when (tone) {
        DesktopBannerTone.INFO -> colors.onSurfaceVariant
        DesktopBannerTone.WARNING -> colors.onTertiaryContainer
        DesktopBannerTone.ERROR -> colors.onErrorContainer
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = DesktopExpressive.banner,
        color = container,
        contentColor = textColor,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                    )
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor,
                )
            }
        }
    }
}

/** Editorial section header with clear visual anchor and optional trailing accessory. */
@Composable
internal fun DesktopSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp), tint = accent)
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        trailing?.invoke(this)
    }
}

/** Compact pill badge for source, category, status, or keycap metadata. */
@Composable
internal fun DesktopMetaPill(
    label: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    icon: ImageVector? = null,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(13.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
