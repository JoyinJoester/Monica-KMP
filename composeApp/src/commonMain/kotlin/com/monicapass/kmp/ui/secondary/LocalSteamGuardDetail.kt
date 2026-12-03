package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.localSteamAccountLabel
import com.monicapass.kmp.domain.localSteamRemark
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.DesktopDetailActionBar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalSteamGuardDetail(state: VaultAppState, item: VaultSecureItem, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val data = item.authenticator ?: return
    val clock = rememberAuthenticatorClock()
    val progress = rememberAuthenticatorClock(state.uiCustomizationPreferences.validatorSmoothProgress)
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    var showRemark by remember(item.id) { mutableStateOf(false) }
    var showBinding by remember(item.id) { mutableStateOf(false) }
    var showDelete by remember(item.id) { mutableStateOf(false) }
    var showExport by remember(item.id) { mutableStateOf(false) }
    val generation = state.localSteamEditGeneration
    val snackbar = remember { SnackbarHostState() }
    val onMessage: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) }; Unit }
    val bound = state.entries.firstOrNull { it.id == data.boundPasswordId && !it.isDeleted && !it.isArchived }
    val edit = ActionStripItem(MonicaIcons.Action.edit, stringResource(Res.string.edit), { state.openSecondaryEditor(item.id) })
    val actions = listOf(edit,
        ActionStripItem(MonicaIcons.Action.exportFile, stringResource(Res.string.migration_auth_export_mafile), { showExport = true },
            enabled = !state.exchangeBusy, modifier = Modifier.testTag("steam_detail_export")),
        ActionStripItem(MonicaIcons.Action.delete, stringResource(Res.string.delete), { showDelete = true }, MaterialTheme.colorScheme.error))
    Scaffold(modifier = modifier, snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        if (!LocalDesktopDetailOnly.current) TopAppBar(title = { Text(stringResource(Res.string.nav_steam), maxLines = 1) },
            navigationIcon = { IconButton(onClick = onBack, modifier = Modifier.testTag("steam_detail_back")) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) } },
            actions = { if (!isDesktopUi) {
                IconButton(onClick = { state.openSecondaryEditor(item.id) }) { Icon(MonicaIcons.Action.edit, stringResource(Res.string.edit)) }
                IconButton(onClick = { showExport = true }, enabled = !state.exchangeBusy, modifier = Modifier.testTag("steam_detail_export")) { Icon(MonicaIcons.Action.exportFile, stringResource(Res.string.migration_auth_export_mafile)) }
                IconButton(onClick = { showDelete = true }) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete)) }
            } })
    }, bottomBar = { if (isDesktopUi) DesktopDetailActionBar(actions, edit) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val displayItem = item.copy(title = localSteamRemark(item).ifBlank { localSteamAccountLabel(item) },
                authenticator = data.copy(accountName = localSteamAccountLabel(item)))
            AuthenticatorMigratedCodeCard(displayItem, clock.value + state.totpTimeOffsetSeconds * 1_000L, progress,
                state.uiCustomizationPreferences.copy(validatorUnifiedProgressBar = "DISABLED"), timeOffsetSeconds = state.totpTimeOffsetSeconds,
                onCopy = { code -> scope.launch { clipboard.copySensitive(code) } }, showActions = false)
            LocalSteamCredentialCard(item, bound, generation, state.reduceAnimations,
                onEditRemark = { showRemark = true }, onBind = { showBinding = true },
                onClear = { state.saveLocalSteamBinding(item, null, generation) }, onMessage = onMessage)
            key(item.id, generation) {
                LocalSteamIdentityCard(data.steamId, onMessage)
            }
            if (item.notes.isNotBlank()) SecondaryEditorSection(stringResource(Res.string.notes)) { Text(item.notes) }
        }
    }
    if (showRemark) LocalSteamRemarkDialog(state, item) { showRemark = false }
    if (showBinding) LocalSteamBindingDialog(state, item) { showBinding = false }
    if (showDelete) AuthenticatorDeleteDialog(state, listOf(item), { showDelete = false }, onBack)
    if (showExport) AlertDialog(onDismissRequest = { showExport = false }, modifier = Modifier.testTag("steam_export_warning"), title = { Text(stringResource(Res.string.migration_auth_export_mafile)) },
        text = { Text(stringResource(Res.string.migration_auth_export_warning)) },
        confirmButton = { TextButton(onClick = { state.exportLocalSteamMaFile(item.id); showExport = false }, modifier = Modifier.testTag("steam_export_confirm")) { Text(stringResource(Res.string.migration_auth_export_mafile)) } },
        dismissButton = { TextButton(onClick = { showExport = false }, modifier = Modifier.testTag("steam_export_cancel")) { Text(stringResource(Res.string.cancel)) } })
}

