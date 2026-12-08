package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

val LocalDesktopShortcutHelp = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The dialog contains action names only; closing/locking never retains vault content. */
@Composable
fun DesktopShortcutHelpHost(enabled: Boolean, content: @Composable () -> Unit) {
    if (!isDesktopUi) { content(); return }
    val router = LocalDesktopCommandRouter.current
    val window = LocalWindowInfo.current
    var visible by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<DesktopCommand?>(null) }
    val open = { visible = true; Unit }
    RegisterDesktopCommand(DesktopCommand.COMMANDS, enabled, open)
    RegisterDesktopCommand(DesktopCommand.HELP, enabled, open)
    LaunchedEffect(enabled, visible, window.isWindowFocused, pending) {
        if (!enabled) { visible = false; pending = null }
        else if (!visible && window.isWindowFocused) {
            val command = pending
            pending = null
            command?.let { router?.execute(it) }
        }
    }
    CompositionLocalProvider(LocalDesktopShortcutHelp provides open.takeIf { enabled }) {
        content()
        if (enabled && visible && router != null) DesktopShortcutDialog(router,
            onDismiss = { visible = false; pending = null },
            onExecute = { pending = it; visible = false })
    }
}

@Composable
internal fun desktopCommandLabel(command: DesktopCommand): String = when (command) {
    DesktopCommand.SEARCH -> stringResource(Res.string.desktop_shortcut_search_page)
    DesktopCommand.NEW -> stringResource(Res.string.providers_new_entry)
    DesktopCommand.SAVE -> stringResource(Res.string.save)
    DesktopCommand.LOCK -> stringResource(Res.string.providers_lock)
    DesktopCommand.EDIT -> stringResource(Res.string.edit)
    DesktopCommand.BACK -> stringResource(Res.string.desktop_shortcut_back)
    DesktopCommand.REFRESH -> stringResource(Res.string.providers_reload)
    DesktopCommand.NEW_FOLDER -> stringResource(Res.string.providers_new_folder)
    DesktopCommand.GENERATE -> stringResource(Res.string.regenerate)
    DesktopCommand.HISTORY -> stringResource(Res.string.history)
    DesktopCommand.SETTINGS -> stringResource(Res.string.nav_settings)
    DesktopCommand.CONNECTIONS -> stringResource(Res.string.providers_title)
    DesktopCommand.NEXT_PAGE -> stringResource(Res.string.desktop_shortcut_next_page)
    DesktopCommand.PREVIOUS_PAGE -> stringResource(Res.string.desktop_shortcut_previous_page)
    DesktopCommand.COMMANDS, DesktopCommand.HELP -> stringResource(Res.string.desktop_shortcuts_title)
    else -> stringResource(Res.string.desktop_shortcut_navigation_item, DesktopCommand.destinations.indexOf(command) + 1)
}

@Composable
internal fun DesktopShortcutDialog(router: DesktopCommandRouter, onDismiss: () -> Unit, onExecute: (DesktopCommand) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember(query) { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val entries = DesktopCommand.entries.filter { it != DesktopCommand.COMMANDS && it != DesktopCommand.HELP }
        .map { it to (router.label(it) ?: desktopCommandLabel(it)) }
        .filter { (command, label) -> label.contains(query.trim(), ignoreCase = true) || command.shortcut.contains(query.trim(), ignoreCase = true) }
    val available = entries.indices.filter { router.isAvailable(entries[it].first) }
    LaunchedEffect(query) { selected = available.firstOrNull() ?: -1; listState.scrollToItem(0) }
    fun move(forward: Boolean) {
        val index = available.indexOf(selected)
        selected = if (forward) available.getOrNull(index + 1) ?: available.lastOrNull() ?: -1
            else available.getOrNull(index - 1) ?: available.firstOrNull() ?: -1
        if (selected >= 0) scope.launch { listState.animateScrollToItem(selected) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        modifier = Modifier.testTag("desktop-shortcuts-dialog"),
        title = { Text(stringResource(Res.string.desktop_shortcuts_title)) },
        text = {
            Column(Modifier.widthIn(max = 600.dp).heightIn(max = 620.dp).onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.L && event.isCtrlPressed &&
                    !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed && router.isAvailable(DesktopCommand.LOCK)) {
                    onExecute(DesktopCommand.LOCK); true
                } else false
            }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("desktop-shortcuts-search").focusRequester(focus)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || event.isShiftPressed) false
                        else when (event.key) {
                            Key.DirectionDown -> { move(true); true }
                            Key.DirectionUp -> { move(false); true }
                            Key.Enter, Key.NumPadEnter -> {
                                entries.getOrNull(selected)?.first?.takeIf(router::isAvailable)?.let(onExecute); true
                            }
                            else -> false
                        }
                    }, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true,
                    label = { Text(stringResource(Res.string.desktop_shortcuts_search)) },
                    leadingIcon = { Icon(MonicaIcons.Action.search, null) })
                Text(stringResource(Res.string.desktop_shortcuts_scope), style = MaterialTheme.typography.bodySmall)
                if (entries.isEmpty()) Text(stringResource(Res.string.desktop_shortcuts_empty))
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().testTag("desktop-shortcuts-actions"), state = listState) {
                    items(entries, key = { it.first }) { (command, label) ->
                        val enabled = router.isAvailable(command)
                        ListItem(headlineContent = { Text(label) },
                            supportingContent = if (!enabled) ({ Text(stringResource(Res.string.desktop_shortcuts_unavailable)) }) else null,
                            trailingContent = { Text(command.shortcut, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium) },
                            colors = ListItemDefaults.colors(containerColor = if (entries.getOrNull(selected)?.first == command)
                                MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.testTag("desktop-shortcut-${command.name}").alpha(if (enabled) 1f else 0.55f)
                                .rowAction(enabled = enabled) { onExecute(command) })
                    }
                }
                Text(stringResource(Res.string.desktop_shortcuts_native), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.providers_close)) } })
    LaunchedEffect(Unit) { focus.requestFocus() }
}
