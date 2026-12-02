package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
actual fun DesktopItemContextMenu(actions: List<DesktopMenuAction>, keyboardOnly: Boolean, content: @Composable () -> Unit) = content()

@OptIn(ExperimentalFoundationApi::class)
actual fun Modifier.desktopItemClickable(onClick: () -> Unit, onLongClick: (() -> Unit)?,
    onDoubleClick: (() -> Unit)?, onModifiedClick: ((Boolean, Boolean) -> Unit)?, enabled: Boolean,
    desktopInteractionSource: MutableInteractionSource?): Modifier =
    combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
