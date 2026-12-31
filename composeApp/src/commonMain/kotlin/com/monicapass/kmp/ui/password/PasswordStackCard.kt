package com.monicapass.kmp.ui.password

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.ui.components.MonicaExpandableBody
import com.monicapass.kmp.ui.components.monicaLerp
import com.monicapass.kmp.ui.components.rememberMonicaExpansionClock
import com.monicapass.kmp.ui.desktop.DesktopItemContextMenu
import com.monicapass.kmp.ui.desktop.DesktopMenuAction
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.collapse
import org.jetbrains.compose.resources.stringResource

/**
 * Single-clock critically damped spring expansion for stacked password groups.
 * Keeps the cover entry anchored while peeking deck layers tuck away and connected member rows
 * unfold smoothly inside a concentric Material 3 Expressive grouped container.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordStackCard(
    entries: List<VaultEntry>,
    expanded: Boolean,
    alwaysExpanded: Boolean,
    onToggleExpand: () -> Unit,
    selectedIds: Set<String>,
    detailId: String?,
    onSelect: (String) -> Unit,
    onLongClick: (String) -> Unit,
    onFavorite: (String) -> Unit,
    onCover: (String) -> Unit,
    customization: UiCustomizationPreferences,
    nowSeconds: Long,
    reduceAnimations: Boolean,
    modifier: Modifier = Modifier,
    onSelectGroup: (() -> Unit)? = null,
    onEdit: ((String) -> Unit)? = null,
    onModifiedSelect: ((String, Boolean, Boolean) -> Unit)? = null,
    contextActions: (VaultEntry) -> List<DesktopMenuAction> = { emptyList() },
    rowIndex: Int = 0,
    rowCount: Int = 1,
    boundAuthenticators: Map<String, VaultAuthenticatorData> = emptyMap(),
) {
    if (entries.isEmpty()) return
    var swipeOffset by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val selectionMode = selectedIds.isNotEmpty()
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val seamGap = if (desktop) 2.dp else 3.dp

    val renderEntry: @Composable (
        entry: VaultEntry,
        showAll: Boolean,
        itemIndex: Int,
        itemCount: Int,
        expandProgress: Float,
        onToggleBadge: (() -> Unit)?,
    ) -> Unit = { entry, showAll, itemIndex, itemCount, expandProgress, onToggleBadge ->
        DesktopItemContextMenu(contextActions(entry)) {
            val bound = boundAuthenticators[entry.id]
            val otp = if (customization.passwordCardShowAuthenticator) {
                remember(entry.authenticatorKey, bound) { entry.cardAuthenticator(bound) }
            } else null
            PasswordEntryCard(
                entry = entry,
                selected = if (selectionMode && !showAll && onSelectGroup != null) {
                    entries.all { it.id in selectedIds }
                } else if (selectionMode) {
                    entry.id in selectedIds
                } else {
                    entry.id == detailId
                },
                selectionMode = selectionMode,
                onClick = {
                    if (selectionMode && !showAll && onSelectGroup != null) onSelectGroup()
                    else if (!selectionMode && entries.size > 1 && !showAll) onToggleExpand()
                    else onSelect(entry.id)
                },
                onLongClick = {
                    if (!showAll && onSelectGroup != null) onSelectGroup()
                    else onLongClick(entry.id)
                },
                onToggleFavorite = { onFavorite(entry.id) },
                onToggleGroupCover = if (showAll && entries.size > 1) ({ onCover(entry.id) }) else null,
                customization = customization,
                authenticatorCode = otp?.cardCode(nowSeconds),
                authenticatorData = otp,
                stackCount = if (!showAll || onToggleBadge != null) entries.size else 1,
                nowSeconds = nowSeconds,
                expandedGroup = showAll && entries.size > 1,
                onDoubleClick = if (!selectionMode && onEdit != null) ({ onEdit(entry.id) }) else null,
                onModifiedClick = onModifiedSelect?.let { select ->
                    { control, shift -> select(entry.id, control, shift) }
                },
                rowIndex = itemIndex,
                rowCount = itemCount,
                reduceAnimations = reduceAnimations,
                stackProgress = expandProgress,
                onToggleStackBadge = onToggleBadge,
            )
        }
    }

    if (entries.size <= 1) {
        Box(modifier) {
            val single = entries.first()
            key(single.id) {
                renderEntry(single, true, rowIndex, rowCount, 0f, null)
            }
        }
        return
    }

    if (alwaysExpanded) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(if (desktop) 22.dp else 24.dp),
            color = colors.surfaceContainerLow,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
            shadowElevation = if (desktop) 0.dp else 1.dp,
        ) {
            Column(
                modifier = Modifier.padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(seamGap),
            ) {
                entries.forEachIndexed { index, entry ->
                    key(entry.id) {
                        renderEntry(entry, true, index, entries.size, 1f, null)
                    }
                }
            }
        }
        return
    }

    val clock = rememberMonicaExpansionClock(expanded = expanded, reduceAnimations = reduceAnimations)
    val progress = clock.spatialProgress()
    val clampedProgress = progress.coerceIn(0f, 1f)
    val deckAlpha = (1f - clampedProgress * 2.2f).coerceIn(0f, 1f)
    val peekLayers = entries.size.coerceAtMost(3) - 1
    val layerStep = if (desktop) 5f else 6f
    val bottomReserve = (peekLayers * layerStep * deckAlpha).dp

    val shellCorner = monicaLerp(if (desktop) 18f else 22f, if (desktop) 22f else 24f, clampedProgress).dp
    val shellPadding = monicaLerp(0f, 6f, clampedProgress).dp
    val shellColor = lerp(Color.Transparent, colors.surfaceContainerLow, clampedProgress)
    val shellBorderAlpha = (0.52f * clampedProgress).coerceIn(0f, 1f)
    val shellElevation = if (desktop) 0.dp else monicaLerp(2f, 1f, clampedProgress).dp
    val peekCorner = RoundedCornerShape(if (desktop) 18.dp else 22.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = bottomReserve),
    ) {
        if (deckAlpha > 0.01f) {
            for (layer in peekLayers downTo 1) {
                Surface(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val scale = 1f - layer * 0.035f
                            scaleX = scale
                            scaleY = scale
                            alpha = (0.90f - layer * 0.24f) * deckAlpha
                            translationY = (layer * layerStep).dp.toPx() * deckAlpha
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                    shape = peekCorner,
                    color = if (layer == 1) colors.surfaceContainerHigh else colors.surfaceContainerHighest,
                    border = BorderStroke(
                        width = 0.75.dp,
                        color = colors.outlineVariant.copy(alpha = if (layer == 1) 0.48f else 0.34f),
                    ),
                    shadowElevation = 0.dp,
                ) {}
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (expanded) {
                        Modifier.pointerInput(expanded) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDrag = { change, delta ->
                                    change.consume()
                                    if (delta.y > 0) {
                                        swipeOffset = (swipeOffset + delta.y).coerceAtMost(150f)
                                    }
                                },
                                onDragEnd = {
                                    if (swipeOffset > 80f) onToggleExpand()
                                    swipeOffset = 0f
                                },
                                onDragCancel = { swipeOffset = 0f },
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer {
                    translationY = if (expanded) swipeOffset * 0.45f else 0f
                    if (expanded && !reduceAnimations && swipeOffset > 0f) {
                        val dragScale = 1f - (swipeOffset / 150f) * 0.015f
                        scaleX = dragScale
                        scaleY = dragScale
                    }
                },
            shape = RoundedCornerShape(shellCorner),
            color = shellColor,
            border = if (shellBorderAlpha > 0.01f) {
                BorderStroke(1.dp, colors.outlineVariant.copy(alpha = shellBorderAlpha))
            } else {
                null
            },
            shadowElevation = shellElevation,
        ) {
            Column(modifier = Modifier.padding(shellPadding)) {
                val cover = entries.first()
                key(cover.id) {
                    renderEntry(
                        cover,
                        expanded,
                        0,
                        if (expanded) entries.size else 1,
                        clampedProgress,
                        if (expanded && !selectionMode) onToggleExpand else null,
                    )
                }
                MonicaExpandableBody(clock = clock, interactive = expanded) {
                    Column(
                        modifier = Modifier.padding(top = seamGap),
                        verticalArrangement = Arrangement.spacedBy(seamGap),
                    ) {
                        entries.drop(1).forEachIndexed { index, entry ->
                            key(entry.id) {
                                renderEntry(
                                    entry,
                                    true,
                                    index + 1,
                                    entries.size,
                                    1f,
                                    null,
                                )
                            }
                        }
                        TextButton(
                            onClick = onToggleExpand,
                            modifier = Modifier.align(Alignment.End),
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Icon(MonicaIcons.Action.expandLess, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(Res.string.collapse))
                        }
                    }
                }
            }
        }
    }
}
