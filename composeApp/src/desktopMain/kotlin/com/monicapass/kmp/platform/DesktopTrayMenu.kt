package com.monicapass.kmp.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopMenuDefaults
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Local actions only. Target descriptors and authenticated values stay in the controller. */
@Composable
internal fun DesktopTrayMenu(
    onShowFill: () -> Unit,
    onOpenMonica: () -> Unit,
    onLock: () -> Unit,
    onExit: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fillSupported: Boolean = true,
) {
    val focus = remember { List(4) { FocusRequester() } }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(fillSupported) { focus[if (fillSupported) 0 else 1].requestFocus() }
    Surface(modifier.fillMaxSize().testTag("desktop_tray_menu").onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown) false else when (it.key) {
            Key.Escape -> { onDismiss(); true }
            Key.DirectionDown -> { focusManager.moveFocus(FocusDirection.Next); true }
            Key.DirectionUp -> { focusManager.moveFocus(FocusDirection.Previous); true }
            Key.MoveHome -> { focus[if (fillSupported) 0 else 1].requestFocus(); true }
            Key.MoveEnd -> { focus.last().requestFocus(); true }
            else -> false
        }
    }, shape = RoundedCornerShape(DesktopMenuDefaults.radius), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(DesktopMenuDefaults.padding),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Monica", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            if (fillSupported) TrayMenuAction(stringResource(Res.string.global_fill_title), Icons.Default.AutoAwesome,
                onShowFill, Modifier.focusRequester(focus[0]).testTag("desktop_tray_fill"), emphasized = true)
            TrayMenuAction(stringResource(Res.string.global_fill_open_monica), Icons.AutoMirrored.Filled.OpenInNew,
                onOpenMonica, Modifier.focusRequester(focus[1]).testTag("desktop_tray_open"))
            TrayMenuAction(stringResource(Res.string.global_fill_lock), Icons.Default.Lock,
                onLock, Modifier.focusRequester(focus[2]).testTag("desktop_tray_lock"))
            TrayMenuAction(stringResource(Res.string.global_fill_exit), Icons.AutoMirrored.Filled.ExitToApp,
                onExit, Modifier.focusRequester(focus[3]).testTag("desktop_tray_exit"))
        }
    }
}

@Composable
private fun TrayMenuAction(label: String, icon: ImageVector, onClick: () -> Unit,
                           modifier: Modifier, emphasized: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val background = when {
        focused || hovered -> colors.surfaceContainerHighest
        emphasized -> colors.primaryContainer
        else -> Color.Transparent
    }
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(DesktopMenuDefaults.rowRadius)).background(background)
        .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick)
        .heightIn(min = DesktopMenuDefaults.rowHeight).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesktopMenuDefaults.gap)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(DesktopMenuDefaults.iconSize),
            tint = if (emphasized) colors.primary else colors.onSurfaceVariant)
        Text(label, style = DesktopMenuDefaults.labelStyle(), color = colors.onSurface,
            modifier = Modifier.weight(1f))
    }
}
