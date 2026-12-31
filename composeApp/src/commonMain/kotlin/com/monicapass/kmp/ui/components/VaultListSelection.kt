package com.monicapass.kmp.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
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

@Composable
internal fun VaultSelectionBar(
    tag: String,
    count: Int,
    allSelected: Boolean,
    allFavorite: Boolean,
    onAll: () -> Unit,
    onFavorite: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    extra: ActionStripItem? = null,
) {
    val colors = MaterialTheme.colorScheme
    val actions = listOfNotNull(
        ActionStripItem(MonicaIcons.Action.checklist, stringResource(if (allSelected) Res.string.deselect_all else Res.string.select_all),
            onAll, modifier = Modifier.testTag("${tag}_selection_all")),
        ActionStripItem(if (allFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
            stringResource(if (allFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites), onFavorite,
            modifier = Modifier.testTag("${tag}_selection_favorite")),
        extra,
        ActionStripItem(MonicaIcons.Action.folder, stringResource(Res.string.move_to_category), onMove,
            modifier = Modifier.testTag("${tag}_selection_move")),
        ActionStripItem(MonicaIcons.Action.delete, stringResource(Res.string.delete), onDelete, tint = colors.error,
            modifier = Modifier.testTag("${tag}_selection_delete")),
    )
    Surface(modifier.testTag("${tag}_selection_bar"), shape = RoundedCornerShape(26.dp),
        color = colors.surfaceContainerLowest, shadowElevation = 6.dp) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = selectionBadgeShape(active = true), color = colors.primary, contentColor = colors.onPrimary) {
                Box(Modifier.defaultMinSize(38.dp, 38.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Text(count.toString(), Modifier.testTag("${tag}_selection_count"),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                actions.forEachIndexed { index, action ->
                    DesktopConnectedAction(action, first = index == 0, last = index == actions.lastIndex,
                        active = index == 0 && allSelected || index == 1 && allFavorite, compact = true)
                }
            }
            DesktopConnectedAction(ActionStripItem(MonicaIcons.Action.clear, stringResource(Res.string.kmp_ui_cancel_selection),
                onClose, modifier = Modifier.testTag("${tag}_selection_exit")), first = true, last = true, compact = true)
        }
    }
}
