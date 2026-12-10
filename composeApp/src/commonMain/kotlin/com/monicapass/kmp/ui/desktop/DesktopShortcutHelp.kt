package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerLow,
        modifier = Modifier.testTag("desktop-shortcuts-dialog"),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(Res.string.desktop_shortcuts_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(Res.string.desktop_shortcuts_scope),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(Modifier.widthIn(min = 420.dp, max = 600.dp).heightIn(max = 560.dp).onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.L && event.isCtrlPressed &&
                    !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed && router.isAvailable(DesktopCommand.LOCK)) {
                    onExecute(DesktopCommand.LOCK); true
                } else false
            }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    query,
                    { query = it },
                    Modifier.fillMaxWidth().testTag("desktop-shortcuts-search").focusRequester(focus)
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
                        },
                    shape = DesktopExpressive.field,
                    singleLine = true,
                    label = { Text(stringResource(Res.string.desktop_shortcuts_search)) },
                    leadingIcon = { Icon(MonicaIcons.Action.search, null) },
                    trailingIcon = if (query.isNotEmpty()) ({
                        IconButton(onClick = { query = "" }) {
                            Icon(MonicaIcons.Action.clear, stringResource(Res.string.clear_search), Modifier.size(18.dp))
                        }
                    }) else null,
                )
                if (entries.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(Res.string.desktop_shortcuts_empty), color = colors.onSurfaceVariant)
                    }
                } else {
                    Box(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                        LazyColumn(
                            Modifier.fillMaxWidth().padding(end = 10.dp).testTag("desktop-shortcuts-actions"),
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(entries, key = { it.first }) { (command, label) ->
                                val enabled = router.isAvailable(command)
                                val isActive = entries.getOrNull(selected)?.first == command
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isActive) colors.secondaryContainer else colors.surfaceContainer,
                                    contentColor = if (isActive) colors.onSecondaryContainer else colors.onSurface,
                                    modifier = Modifier.fillMaxWidth()
                                        .testTag("desktop-shortcut-${command.name}")
                                        .alpha(if (enabled) 1f else 0.50f)
                                        .rowAction(enabled = enabled) { onExecute(command) },
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (!enabled) {
                                                Text(
                                                    stringResource(Res.string.desktop_shortcuts_unavailable),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        if (command.shortcut.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isActive) colors.surfaceContainerLowest.copy(alpha = 0.85f) else colors.surfaceContainerLowest,
                                                border = desktopCardBorder(),
                                            ) {
                                                Text(
                                                    command.shortcut,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    fontFamily = FontFamily.Monospace,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = colors.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                }
                HorizontalDivider(color = desktopHairlineColor())
                Text(
                    stringResource(Res.string.desktop_shortcuts_native),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.providers_close)) } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}
