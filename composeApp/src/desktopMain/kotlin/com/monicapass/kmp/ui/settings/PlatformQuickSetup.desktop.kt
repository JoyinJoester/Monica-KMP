package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.NewConnection
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.LocalDesktopShortcutHelp
import com.monicapass.kmp.ui.desktop.RegisterLabeledDesktopCommand
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal actual val quickSetupDescription: StringResource get() = Res.string.desktop_setup_intro

@Composable
internal actual fun PlatformQuickSetup(state: VaultAppState) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val providers = state.providers
    val ready = !saving && !showLanguage
    fun leave(action: () -> Unit) {
        if (saving || showLanguage || !state.isUnlocked || !state.isQuickSetupVisible) return
        saving = true
        saveFailed = false
        scope.launch {
            try {
                if (state.finishQuickSetup()) action() else saveFailed = true
            } finally { saving = false }
        }
    }

    val newLabel = stringResource(Res.string.qs_local_login)
    val connectionsLabel = stringResource(Res.string.providers_title)
    val openConnections = { leave {
        if (providers.mdbx.visible) providers.mdbx.hide()
        providers.home()
        providers.show()
    } }
    RegisterLabeledDesktopCommand(DesktopCommand.NEW, newLabel, ready) { leave(state::requestNewLocalLogin) }
    RegisterLabeledDesktopCommand(DesktopCommand.CONNECTIONS, connectionsLabel,
        ready && providers.available && providers.canStartConnection, openConnections)
    val help = LocalDesktopShortcutHelp.current

    var pageHasFocus by remember { mutableStateOf(false) }
    var initialFocusPending by remember { mutableStateOf(true) }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("desktop-setup").onFocusChanged { pageHasFocus = it.hasFocus }
        .focusGroup(), contentAlignment = Alignment.TopCenter) {
        val columns = maxWidth >= 780.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val gutter = if (columns) 32.dp else 16.dp
        val scroll = rememberScrollState()
        Column(Modifier.widthIn(max = 1060.dp).fillMaxWidth().verticalScroll(scroll)
            .padding(horizontal = gutter, vertical = gutter), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(gutter), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.desktop_setup_title), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(Res.string.desktop_setup_intro), style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = { leave { state.selectDestination(VaultDestination.PASSWORDS) } }, enabled = ready,
                        modifier = Modifier.focusRequester(first).testTag("setup-workspace")) {
                        Text(stringResource(Res.string.desktop_setup_open))
                    }
                }
            }
            if (saveFailed) Text(stringResource(Res.string.qs_save_failed), color = MaterialTheme.colorScheme.error)
            val vaults: @Composable () -> Unit = {
                SetupSection(stringResource(Res.string.desktop_setup_vaults), "vaults") {
                    SetupItem(newLabel, MonicaIcons.Field.key, "local", ready, DesktopCommand.NEW.shortcut) { leave(state::requestNewLocalLogin) }
                    for (connection in NewConnection.entries) if (providers.supports(connection)) {
                        val keepass = connection == NewConnection.KEEPASS
                        SetupItem(stringResource(if (keepass) Res.string.qs_open_kdbx else Res.string.qs_connect_bw),
                            if (keepass) MonicaIcons.Action.folder else MonicaIcons.Action.login, connection.name,
                            ready && providers.canStartConnection) { leave { providers.startConnection(connection) } }
                    }
                    if (providers.mdbx.available) SetupItem(stringResource(Res.string.qs_open_mdbx), MonicaIcons.Action.archive,
                        "mdbx", ready && providers.canStartConnection) { leave { providers.show(); providers.mdbx.show() } }
                    if (providers.available) SetupItem(connectionsLabel, MonicaIcons.Action.link, "connections",
                        ready && providers.canStartConnection, DesktopCommand.CONNECTIONS.shortcut, openConnections)
                }
            }
            val tools: @Composable () -> Unit = {
                SetupSection(stringResource(Res.string.desktop_setup_tools), "tools") {
                    SetupItem(stringResource(Res.string.desktop_setup_import), MonicaIcons.Action.importFile, "import", ready) {
                        leave { state.openSettingsPage(SettingsPage.IMPORT.name) }
                    }
                    SetupItem(stringResource(Res.string.qs_open_autofill_settings), MonicaIcons.Navigation.settings, "autofill", ready) {
                        leave { state.openSettingsPage(SettingsPage.AUTOFILL.name) }
                    }
                    if (help != null) SetupItem(stringResource(Res.string.desktop_shortcuts_title), MonicaIcons.Action.list,
                        "shortcuts", ready, DesktopCommand.HELP.shortcut, help)
                    SetupItem(stringResource(Res.string.language), MonicaIcons.Field.website, "language", ready,
                        languageDisplayName(state.language)) { showLanguage = true }
                }
            }
            if (columns) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1.1f)) { vaults() }
                Column(Modifier.weight(1f)) { tools() }
            } else { vaults(); tools() }
        }
        DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(windowFocused) {
            if (windowFocused && initialFocusPending) {
                // Let the command host take its fallback focus and the button finish layout first.
                withFrameNanos { }
                if (!pageHasFocus) first.requestFocus()
                initialFocusPending = false
            }
        }
    }
    if (showLanguage) LanguageSelectionDialog(state.language, {
        state.updateLanguage(it)
        showLanguage = false
    }, { showLanguage = false })
}

@Composable
private fun SetupSection(label: String, tag: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("setup-section-" + tag), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
private fun SetupItem(label: String, icon: ImageVector, tag: String, enabled: Boolean, hint: String? = null, action: () -> Unit) {
    Surface(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("setup-" + tag),
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Text(hint, Modifier.widthIn(max = 102.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
