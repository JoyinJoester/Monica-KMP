package com.monicapass.kmp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.CompactVaultNavigation
import com.monicapass.kmp.ui.navigation.ExpandedVaultNavigation
import com.monicapass.kmp.ui.password.PasswordDetailPane
import com.monicapass.kmp.ui.password.PasswordEditorPane
import com.monicapass.kmp.ui.password.PasswordListPane
import com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen
import com.monicapass.kmp.ui.secondary.PasskeyVaultScreen
import com.monicapass.kmp.ui.secondary.NoteVaultScreen
import com.monicapass.kmp.ui.secondary.SendVaultScreen
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.ui.secondary.GeneratorVaultScreen
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import com.monicapass.kmp.ui.secondary.VaultV2Screen
import com.monicapass.kmp.ui.settings.SettingsScreen

@Composable
fun PasswordVaultScreen(state: VaultAppState) {
    var compactDetailVisible by remember { mutableStateOf(false) }
    var editingEntryId by remember { mutableStateOf<String?>(null) }

    fun openEditor(entryId: String?) {
        editingEntryId = entryId
        state.isAddDialogOpen = true
    }

    fun closeEditor() {
        editingEntryId = null
        state.isAddDialogOpen = false
    }

    val passwordEditorContent = remember(state) {
        movableContentOf<Modifier> { contentModifier ->
            PasswordEditorPane(
                entry = editingEntryId?.let { id -> state.entries.firstOrNull { it.id == id } },
                onBack = ::closeEditor,
                onSave = { draft -> state.saveEntry(editingEntryId, draft) },
                onGeneratePassword = state::generatePassword,
                appDiscoveryAvailable = state.appDiscoveryAvailable,
                faviconDiscoveryAvailable = state.faviconDiscoveryAvailable,
                onDiscoverApps = state::discoverApps,
                onDiscoverFavicon = state::discoverFavicon,
                modifier = contentModifier,
            )
        }
    }
    val secondaryContent = remember(state) {
        movableContentOf<Modifier> { contentModifier ->
            SecondaryDestinationContent(state, contentModifier)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val expanded = maxWidth >= 900.dp

        if (expanded) {
            Row(Modifier.fillMaxSize()) {
                ExpandedVaultNavigation(
                    current = state.currentDestination,
                    destinations = state.visibleDestinations,
                    onSelect = {
                        closeEditor()
                        state.selectDestination(it)
                    },
                )
                VerticalDivider()
                if (state.currentDestination == VaultDestination.PASSWORDS) {
                    Box(Modifier.widthIn(min = 340.dp, max = 420.dp).fillMaxHeight()) {
                        PasswordListPane(
                            state = state,
                            onEntrySelected = state::select,
                            modifier = Modifier.fillMaxSize(),
                        )
                        FloatingActionButton(
                            onClick = { openEditor(null) },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
                        ) {
                            Icon(MonicaIcons.Action.add, contentDescription = "新增密码")
                        }
                    }
                    VerticalDivider()
                    if (state.isAddDialogOpen) {
                        passwordEditorContent(Modifier.weight(1f).fillMaxHeight())
                    } else {
                        PasswordDetailPane(
                            entry = state.selectedEntry,
                            onBack = null,
                            onToggleFavorite = state::toggleFavorite,
                            onEdit = { openEditor(state.selectedEntryId) },
                            onToggleArchive = state::toggleArchived,
                            onDelete = state::deleteSelected,
                            onAddAttachment = { state.selectedEntryId?.let(state::addAttachment) },
                            onExportAttachment = { id -> state.selectedEntryId?.let { state.exportAttachment(it, id) } },
                            onDeleteAttachment = { id -> state.selectedEntryId?.let { state.deleteAttachment(it, id) } },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                } else {
                    secondaryContent(Modifier.weight(1f).fillMaxHeight())
                }
            }
        } else {
            if (state.isAddDialogOpen && state.currentDestination == VaultDestination.PASSWORDS) {
                passwordEditorContent(Modifier.fillMaxSize())
            } else if (compactDetailVisible && state.currentDestination == VaultDestination.PASSWORDS) {
                PasswordDetailPane(
                    entry = state.selectedEntry,
                    onBack = { compactDetailVisible = false },
                    onToggleFavorite = state::toggleFavorite,
                    onEdit = { openEditor(state.selectedEntryId) },
                    onToggleArchive = state::toggleArchived,
                    onDelete = {
                        state.deleteSelected()
                        compactDetailVisible = false
                    },
                    onAddAttachment = { state.selectedEntryId?.let(state::addAttachment) },
                    onExportAttachment = { id -> state.selectedEntryId?.let { state.exportAttachment(it, id) } },
                    onDeleteAttachment = { id -> state.selectedEntryId?.let { state.deleteAttachment(it, id) } },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        CompactVaultNavigation(
                            current = state.currentDestination,
                            destinations = state.visibleDestinations,
                            onSelect = {
                                closeEditor()
                                state.selectDestination(it)
                                compactDetailVisible = false
                            },
                        )
                    },
                    floatingActionButton = {
                        if (state.currentDestination == VaultDestination.PASSWORDS) {
                            FloatingActionButton(onClick = { openEditor(null) }) {
                                Icon(MonicaIcons.Action.add, contentDescription = "新增密码")
                            }
                        }
                    },
                ) { padding ->
                    if (state.currentDestination == VaultDestination.PASSWORDS) {
                        PasswordListPane(
                            state = state,
                            onEntrySelected = { entryId ->
                                state.select(entryId)
                                compactDetailVisible = true
                            },
                            modifier = Modifier.fillMaxSize().padding(padding),
                        )
                    } else {
                        secondaryContent(Modifier.fillMaxSize().padding(padding))
                    }
                }
            }
        }
    }

    state.operationError?.let { message ->
        AlertDialog(
            onDismissRequest = state::clearOperationError,
            title = { Text("保存失败") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = state::clearOperationError) {
                    Text("确定")
                }
            },
        )
    }

    state.pendingShareInput?.let { input ->
        AlertDialog(
            onDismissRequest = state::dismissShareInput,
            title = { Text("导入分享内容") },
            text = { Text(input.fileName ?: input.mimeType) },
            confirmButton = {
                Button(onClick = state::importPendingShare) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = state::dismissShareInput) { Text("取消") }
            },
        )
    }

    state.pendingQrImport?.let { preview ->
        AlertDialog(
            onDismissRequest = state::dismissQrImport,
            title = { Text("导入${preview.title}") },
            text = { Text(preview.summary) },
            confirmButton = {
                Button(onClick = state::confirmQrImport) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = state::dismissQrImport) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SecondaryDestinationContent(
    state: VaultAppState,
    modifier: Modifier = Modifier,
) {
    when (state.currentDestination) {
        VaultDestination.VAULT_V2 -> VaultV2Screen(state, modifier)
        VaultDestination.AUTHENTICATOR -> AuthenticatorVaultScreen(state, modifier)
        VaultDestination.PASSKEY -> PasskeyVaultScreen(state, modifier)
        VaultDestination.NOTES -> NoteVaultScreen(state, modifier)
        VaultDestination.SEND -> SendVaultScreen(state, modifier)
        VaultDestination.WALLET -> WalletVaultScreen(state, modifier)
        VaultDestination.GENERATOR -> GeneratorVaultScreen(state, modifier)
        VaultDestination.STEAM -> SteamVaultScreen(state, modifier)
        VaultDestination.SETTINGS -> SettingsScreen(state, modifier)
        VaultDestination.PASSWORDS -> Unit
    }
}
