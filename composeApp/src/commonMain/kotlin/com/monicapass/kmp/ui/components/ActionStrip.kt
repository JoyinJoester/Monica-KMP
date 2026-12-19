package com.monicapass.kmp.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.monicapass.kmp.ui.desktop.desktopFeedback
import com.monicapass.kmp.ui.icons.MonicaIcons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopTooltip

data class ActionStripItem(
    val icon: ImageVector,
    val contentDescription: String,
    val onClick: () -> Unit,
    val tint: Color? = null,
    val enabled: Boolean = true,
    val modifier: Modifier = Modifier,
)

@Composable
fun ActionStrip(
    actions: List<ActionStripItem>,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Surface(
        modifier = modifier.height(56.dp),
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            actions.forEach { action ->
                IconButton(onClick = action.onClick, enabled = action.enabled, modifier = action.modifier) {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = action.contentDescription,
                        tint = if (action.enabled) action.tint ?: LocalContentColor.current else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f),
                    )
                }
            }
        }
    }
}

/** Connected buttons share their inner corners and keep a fixed hit area during the morph. */
@Composable
internal fun DesktopConnectedAction(
    action: ActionStripItem,
    first: Boolean,
    last: Boolean,
    active: Boolean = false,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    val emphasis by desktopFeedback(if (pressed || active) 1f else 0f)
    val outer = ((if (compact) 19 else 22) - 10 * emphasis).dp
    val inner = (5 + 5 * emphasis).dp
    val start = if (first) outer else inner
    val end = if (last) outer else inner
    val shape = RoundedCornerShape(start, end, end, start)
    val destructive = action.tint == colors.error
    DesktopTooltip(action.contentDescription) {
        FilledTonalIconButton(
            onClick = action.onClick,
            enabled = action.enabled,
            modifier = action.modifier.size(if (compact) 38.dp else 44.dp)
                .then(if (focused) Modifier.border(2.dp, colors.primary, shape) else Modifier),
            shape = shape,
            interactionSource = source,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = when {
                    destructive -> colors.errorContainer
                    active -> colors.primaryContainer
                    compact -> colors.surfaceContainerHigh
                    else -> colors.secondaryContainer
                },
                contentColor = when {
                    destructive -> colors.onErrorContainer
                    active -> colors.onPrimaryContainer
                    else -> action.tint ?: if (compact) colors.onSurfaceVariant else colors.onSecondaryContainer
                },
            ),
        ) {
            Icon(action.icon, action.contentDescription, Modifier.size(if (compact) 18.dp else 21.dp))
        }
    }
}

/** The primary action may also be present in the mobile strip. Render it exactly once at every width. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopDetailActionBar(
    actions: List<ActionStripItem>,
    primaryAction: ActionStripItem? = null,
    modifier: Modifier = Modifier,
    keepPrimaryLabel: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val secondary = actions.filterNot { it == primaryAction }
    Surface(modifier = modifier.fillMaxWidth(), color = colors.surface) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            val secondaryWidth = (secondary.size * 46).dp
            val showLabel = keepPrimaryLabel || (maxWidth >= secondaryWidth + 128.dp && LocalDensity.current.fontScale <= 1.3f)
            val primaryWidth = when {
                primaryAction == null -> 0.dp
                keepPrimaryLabel -> 128.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                else -> 56.dp
            }
            val wrap = maxWidth < secondaryWidth + primaryWidth
            val group: @Composable () -> Unit = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    secondary.forEachIndexed { index, action ->
                        DesktopConnectedAction(action, first = index == 0, last = index == secondary.lastIndex,
                            active = action.icon == MonicaIcons.Action.favorite)
                    }
                }
            }
            val primary: @Composable () -> Unit = {
                if (primaryAction != null) DesktopTooltip(primaryAction.contentDescription) {
                    Button(
                        onClick = primaryAction.onClick,
                        enabled = primaryAction.enabled,
                        modifier = primaryAction.modifier.widthIn(min = 44.dp, max = if (showLabel) 260.dp else 44.dp).heightIn(min = 44.dp),
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = if (showLabel) 22.dp else 12.dp, vertical = 8.dp),
                    ) {
                        Icon(primaryAction.icon, primaryAction.contentDescription, Modifier.size(20.dp))
                        if (showLabel) {
                            Spacer(Modifier.width(8.dp))
                            Text(primaryAction.contentDescription, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (wrap) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                group()
                if (primaryAction != null) Box(Modifier.align(Alignment.End)) { primary() }
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                group()
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { primary() }
            }
        }
    }
}

/** Empty detail placeholder using Material's expressive shape collection and calm editorial spacing. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopEmptyDetailPane(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.size(104.dp),
                shape = CircleShape,
                color = colors.primaryContainer.copy(alpha = 0.24f),
            ) {}
            Surface(
                modifier = Modifier.size(76.dp),
                shape = MaterialShapes.Cookie9Sided.toShape(),
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                        tint = colors.onPrimaryContainer,
                    )
                }
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp),
            )
        }
    }
}
