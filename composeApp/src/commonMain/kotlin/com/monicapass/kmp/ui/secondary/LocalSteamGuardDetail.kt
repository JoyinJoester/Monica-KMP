package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.localSteamAccountLabel
import com.monicapass.kmp.domain.localSteamRemark
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.MonicaVerificationDialogShell
import com.monicapass.kmp.ui.components.SensitiveDetailField
import com.monicapass.kmp.ui.components.DesktopDetailActionBar
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    val favorite = ActionStripItem(if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
        stringResource(if (item.isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
        { state.toggleSecureItemFavorite(item.id) }, modifier = Modifier.testTag("steam_detail_favorite"))
    val actions = listOf(edit, favorite,
        ActionStripItem(MonicaIcons.Action.exportFile, stringResource(Res.string.migration_auth_export_mafile), { showExport = true },
            enabled = !state.exchangeBusy, modifier = Modifier.testTag("steam_detail_export")),
        ActionStripItem(MonicaIcons.Action.delete, stringResource(Res.string.delete), { showDelete = true }, MaterialTheme.colorScheme.error))
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val detailScroll = rememberScrollState()
    Scaffold(
        modifier = modifier,
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (!LocalDesktopDetailOnly.current) Column(Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface),
                    title = {
                        Text(
                            stringResource(Res.string.nav_steam),
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    },
                    navigationIcon = { IconButton(onClick = onBack, modifier = Modifier.testTag("steam_detail_back")) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) } },
                    actions = { if (!desktop) {
                        IconButton(onClick = { state.openSecondaryEditor(item.id) }) { Icon(MonicaIcons.Action.edit, stringResource(Res.string.edit)) }
                        IconButton(onClick = { showExport = true }, enabled = !state.exchangeBusy, modifier = Modifier.testTag("steam_detail_export")) { Icon(MonicaIcons.Action.exportFile, stringResource(Res.string.migration_auth_export_mafile)) }
                        IconButton(onClick = { showDelete = true }) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete)) }
                    } },
                )
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
            }
        },
        bottomBar = { if (desktop) DesktopDetailActionBar(actions, edit) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(detailScroll).padding(horizontal = if (desktop) 24.dp else 16.dp, vertical = if (desktop) 20.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.then(if (desktop) Modifier.widthIn(max = 840.dp) else Modifier).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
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
                    if (item.notes.isNotBlank()) SecondaryEditorSection(stringResource(Res.string.notes)) {
                        if (desktop) SensitiveDetailField(stringResource(Res.string.notes), item.notes, showLabel = false)
                        else Text(item.notes)
                    }
                }
            }
            if (desktop) DesktopContentScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    if (showRemark) LocalSteamRemarkDialog(state, item) { showRemark = false }
    if (showBinding) LocalSteamBindingDialog(state, item) { showBinding = false }
    if (showDelete) AuthenticatorDeleteDialog(state, listOf(item), { showDelete = false }, onBack)
    if (showExport && desktop) MonicaVerificationDialogShell(
        title = stringResource(Res.string.migration_auth_export_mafile), icon = MonicaIcons.Settings.shield,
        confirmLabel = stringResource(Res.string.migration_auth_export_mafile), cancelLabel = stringResource(Res.string.cancel),
        confirmIcon = MonicaIcons.Action.exportFile, destructive = false, hasError = false, busy = state.exchangeBusy,
        canConfirm = !state.exchangeBusy, dialogTestTag = "steam_export_warning", actionTagPrefix = "steam_export",
        reduceAnimations = state.reduceAnimations, onDismiss = { showExport = false },
        onConfirm = { state.exportLocalSteamMaFile(item.id); showExport = false },
    ) { _, _, _ ->
        Text(stringResource(Res.string.migration_auth_export_warning), Modifier.padding(top = 16.dp))
    } else if (showExport) AlertDialog(
        onDismissRequest = { showExport = false },
        shape = DesktopExpressive.dialog,
        modifier = Modifier.testTag("steam_export_warning"),
        title = { Text(stringResource(Res.string.migration_auth_export_mafile), fontWeight = FontWeight.SemiBold) },
        text = { Text(stringResource(Res.string.migration_auth_export_warning)) },
        confirmButton = {
            Button(
                onClick = { state.exportLocalSteamMaFile(item.id); showExport = false },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("steam_export_confirm"),
            ) { Text(stringResource(Res.string.migration_auth_export_mafile)) }
        },
        dismissButton = { TextButton(onClick = { showExport = false }, modifier = Modifier.testTag("steam_export_cancel")) { Text(stringResource(Res.string.cancel)) } },
    )
}

