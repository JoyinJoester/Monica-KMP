package com.monicapass.kmp.ui.password

import androidx.compose.animation.*
import androidx.compose.animation.core.*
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
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.desktop.*

/** StackedPasswordGroup/AnimatedStackCard motion values are copied from Android. */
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
    val transition = updateTransition(expanded, label = "password_stack_transition")
    val stackAlpha by transition.animateFloat(transitionSpec = { tween(if (reduceAnimations) 0 else 200) }, label = "stack_alpha") { if (it) 0f else 1f }
    val elevation by transition.animateDp(transitionSpec = { tween(if (reduceAnimations) 0 else 200) }, label = "elevation") { if (it) 4.dp else 6.dp }
    val shape by transition.animateDp(transitionSpec = { tween(if (reduceAnimations) 0 else 200) }, label = "shape") { if (it) 16.dp else 14.dp }
    var swipeOffset by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val selectionMode = selectedIds.isNotEmpty()
    val cards: @Composable (Boolean) -> Unit = { showAll ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (if (showAll) entries else entries.take(1)).forEach { entry -> key(entry.id) {
                DesktopItemContextMenu(contextActions(entry)) {
                PasswordEntryCard(entry = entry,
                    selected = if (selectionMode && !showAll && onSelectGroup != null) entries.all { it.id in selectedIds }
                        else if (selectionMode) entry.id in selectedIds else entry.id == detailId,
                    selectionMode = selectionMode,
                    onClick = { if (selectionMode && !showAll && onSelectGroup != null) onSelectGroup()
                        else if (!selectionMode && entries.size > 1 && !showAll) onToggleExpand() else onSelect(entry.id) },
                    onLongClick = { if (!showAll && onSelectGroup != null) onSelectGroup() else onLongClick(entry.id) }, onToggleFavorite = { onFavorite(entry.id) },
                    onToggleGroupCover = if (showAll && entries.size > 1) ({ onCover(entry.id) }) else null,
                    customization = customization, authenticatorCode = entry.authenticatorCardCode(nowSeconds),
                    stackCount = if (!showAll) entries.size else 1, nowSeconds = nowSeconds, expandedGroup = showAll && entries.size > 1,
                    onDoubleClick = if (!selectionMode && onEdit != null) ({ onEdit(entry.id) }) else null,
                    onModifiedClick = onModifiedSelect?.let { select -> { control, shift -> select(entry.id, control, shift) } })
                }
            } }
            if (showAll && !alwaysExpanded && entries.size > 1) TextButton(onClick = onToggleExpand, modifier = Modifier.align(Alignment.End)) {
                Icon(MonicaIcons.Action.expandLess, null)
                Text(stringResource(Res.string.collapse))
            }
        }
    }
    if (entries.size <= 1 || alwaysExpanded) { Box(modifier) { cards(true) }; return }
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
            border = if (desktop) desktopCardBorder() else null,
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
            shape = RoundedCornerShape(shape),
            border = if (desktop && expanded) desktopCardBorder() else null,
            elevation = CardDefaults.cardElevation(defaultElevation = if (desktop) 0.dp else elevation),
            colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
        ) {
            AnimatedContent(targetState = expanded, transitionSpec = {
                (fadeIn(tween(if (reduceAnimations) 0 else 180)) togetherWith fadeOut(tween(if (reduceAnimations) 0 else 140)))
                    .using(SizeTransform(clip = false) { initial, target -> tween(if (reduceAnimations) 0 else if (target.height < initial.height) 120 else 220, easing = FastOutSlowInEasing) })
            }, label = "content_switch") { showAll ->
                Box(Modifier.padding(if (showAll) 8.dp else 0.dp)) { cards(showAll) }
            }
        }
    }
}
