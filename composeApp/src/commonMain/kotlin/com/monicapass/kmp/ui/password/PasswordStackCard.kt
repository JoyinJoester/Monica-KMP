package com.monicapass.kmp.ui.password

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.ui.components.MonicaExpandableBody
import com.monicapass.kmp.ui.components.monicaLerp
import com.monicapass.kmp.ui.components.rememberMonicaExpansionClock
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.desktop.*

/**
 * Single-clock critically damped spring expansion for stacked password groups.
 * Keeps the cover entry anchored while additional entries smoothly unfold beneath it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordStackCard(
    entries: List<VaultEntry>, expanded: Boolean, alwaysExpanded: Boolean, onToggleExpand: () -> Unit,
    selectedIds: Set<String>, detailId: String?, onSelect: (String) -> Unit, onLongClick: (String) -> Unit,
    onFavorite: (String) -> Unit, onCover: (String) -> Unit,
    customization: UiCustomizationPreferences, nowSeconds: Long, reduceAnimations: Boolean,
    modifier: Modifier = Modifier,
    onSelectGroup: (() -> Unit)? = null,
    onEdit: ((String) -> Unit)? = null,
    onModifiedSelect: ((String, Boolean, Boolean) -> Unit)? = null,
    contextActions: (VaultEntry) -> List<DesktopMenuAction> = { emptyList() },
) {
    var swipeOffset by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val selectionMode = selectedIds.isNotEmpty()
    val renderEntry: @Composable (VaultEntry, Boolean) -> Unit = { entry, showAll ->
        DesktopItemContextMenu(contextActions(entry)) {
            PasswordEntryCard(
                entry = entry,
                selected = if (selectionMode && !showAll && onSelectGroup != null) entries.all { it.id in selectedIds }
                else if (selectionMode) entry.id in selectedIds else entry.id == detailId,
                selectionMode = selectionMode,
                onClick = {
                    if (selectionMode && !showAll && onSelectGroup != null) onSelectGroup()
                    else if (!selectionMode && entries.size > 1 && !showAll) onToggleExpand()
                    else onSelect(entry.id)
                },
                onLongClick = { if (!showAll && onSelectGroup != null) onSelectGroup() else onLongClick(entry.id) },
                onToggleFavorite = { onFavorite(entry.id) },
                onToggleGroupCover = if (showAll && entries.size > 1) ({ onCover(entry.id) }) else null,
                customization = customization,
                authenticatorCode = entry.authenticatorCardCode(nowSeconds),
                stackCount = if (!showAll) entries.size else 1,
                nowSeconds = nowSeconds,
                expandedGroup = showAll && entries.size > 1,
                onDoubleClick = if (!selectionMode && onEdit != null) ({ onEdit(entry.id) }) else null,
                onModifiedClick = onModifiedSelect?.let { select -> { control, shift -> select(entry.id, control, shift) } },
            )
        }
    }
    if (entries.size <= 1 || alwaysExpanded) {
        Box(modifier) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEach { entry -> key(entry.id) { renderEntry(entry, true) } }
            }
        }
        return
    }
    val clock = rememberMonicaExpansionClock(expanded = expanded, reduceAnimations = reduceAnimations)
    val progress = clock.spatialProgress()
    val stackAlpha = 1f - progress
    val elevation = monicaLerp(6f, 4f, progress).dp
    val corner = monicaLerp(14f, 18f, progress).dp
    val innerPad = (8f * progress).dp
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth()) {
        for (i in (entries.size.coerceAtMost(3) - 1) downTo 1) Card(
            modifier = Modifier.fillMaxWidth().padding(top = (i * 4).dp).graphicsLayer {
                scaleX = 1f - i * 0.02f; scaleY = 1f - i * 0.02f
                alpha = (0.7f - i * 0.2f) * stackAlpha
                translationY = (i * 4).dp.toPx() * (1f - stackAlpha)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerHigh else colors.surfaceContainer),
            elevation = CardDefaults.cardElevation(defaultElevation = if (desktop) 0.dp else (i * 1.5f).dp),
        ) { Box(Modifier.height(if (desktop) 64.dp else 76.dp)) }
        Card(
            modifier = Modifier.fillMaxWidth().then(if (expanded) Modifier.pointerInput(expanded) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                    onDrag = { change, delta -> change.consume(); if (delta.y > 0) swipeOffset = (swipeOffset + delta.y).coerceAtMost(150f) },
                    onDragEnd = { if (swipeOffset > 80f) onToggleExpand(); swipeOffset = 0f },
                    onDragCancel = { swipeOffset = 0f },
                )
            } else Modifier).graphicsLayer { translationY = if (expanded) swipeOffset * 0.5f else 0f },
            shape = RoundedCornerShape(corner),
            elevation = CardDefaults.cardElevation(defaultElevation = if (desktop) 0.dp else elevation),
            colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
        ) {
            Column(Modifier.padding(innerPad)) {
                val cover = entries.first()
                key(cover.id) { renderEntry(cover, expanded) }
                MonicaExpandableBody(clock = clock, interactive = expanded) {
                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        entries.drop(1).forEach { entry -> key(entry.id) { renderEntry(entry, true) } }
                        TextButton(
                            onClick = onToggleExpand,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Icon(MonicaIcons.Action.expandLess, null)
                            Text(stringResource(Res.string.collapse))
                        }
                    }
                }
            }
        }
    }
}
