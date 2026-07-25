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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.monicapass.kmp.domain.UiCustomizationPreferences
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
                customization = state.uiCustomizationPreferences,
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
                        PasswordAddButton(
                            state = state,
                            onAddPassword = { openEditor(null) },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
                        )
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
                            securityReport = state.passwordSecurityReport,
                            showSecurityAnalysis = state.uiCustomizationPreferences.passwordDetailSecurityAnalysisEnabled,
                            separateUsernameAccountEnabled = state.uiCustomizationPreferences.separateUsernameAccountEnabled,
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
                    securityReport = state.passwordSecurityReport,
                    showSecurityAnalysis = state.uiCustomizationPreferences.passwordDetailSecurityAnalysisEnabled,
                    separateUsernameAccountEnabled = state.uiCustomizationPreferences.separateUsernameAccountEnabled,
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
                            PasswordAddButton(state = state, onAddPassword = { openEditor(null) })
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
private fun PasswordAddButton(
    state: VaultAppState,
    onAddPassword: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val customization = state.uiCustomizationPreferences
    val addButtonConfig = passwordAddButtonConfig(customization)
    val actions = addButtonConfig.actions
    val useExpandableMenu = addButtonConfig.useExpandableMenu

    Box(modifier) {
        FloatingActionButton(onClick = { if (useExpandableMenu) expanded = true else onAddPassword() }) {
            Icon(MonicaIcons.Action.add, contentDescription = if (useExpandableMenu) "新增项目" else "新增密码")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = {
                        Text(
                            when (action) {
                                UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> "银行卡"
                                UiCustomizationPreferences.ADD_ACTION_NOTE -> "笔记"
                                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> "验证器"
                                else -> "密码"
                            },
                        )
                    },
                    leadingIcon = {
                        Icon(
                            when (action) {
                                UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> MonicaIcons.Navigation.wallet
                                UiCustomizationPreferences.ADD_ACTION_NOTE -> MonicaIcons.Navigation.notes
                                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
                                else -> MonicaIcons.Navigation.passwords
                            },
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        expanded = false
                        when (action) {
                            UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> {
                                state.selectDestination(VaultDestination.WALLET)
                                state.openSecondaryEditor(null)
                            }
                            UiCustomizationPreferences.ADD_ACTION_NOTE -> {
                                state.selectDestination(VaultDestination.NOTES)
                                state.openSecondaryEditor(null)
                            }
                            UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> {
                                state.selectDestination(VaultDestination.AUTHENTICATOR)
                                state.openSecondaryEditor(null)
                            }
                            else -> onAddPassword()
                        }
                    },
                )
            }
        }
    }
}

internal data class PasswordAddButtonConfig(
    val actions: List<String>,
    val useExpandableMenu: Boolean,
)

internal fun passwordAddButtonConfig(customization: UiCustomizationPreferences): PasswordAddButtonConfig {
    val visibleActions = customization.passwordPageVisibleContentTypes.mapNotNullTo(linkedSetOf()) { contentType ->
        when (contentType) {
            UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> UiCustomizationPreferences.ADD_ACTION_PASSWORD
            UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> UiCustomizationPreferences.ADD_ACTION_BANK_CARD
            UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> UiCustomizationPreferences.ADD_ACTION_NOTE
            UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR ->
                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR
            else -> null
        }
    }
    val enabledActions = customization.addButtonMenuEnabledActions.toSet()
    val actions = customization.addButtonMenuOrder.filter { it in visibleActions && it in enabledActions }
    return PasswordAddButtonConfig(
        actions = actions,
        useExpandableMenu = customization.addButtonBehaviorMode ==
            UiCustomizationPreferences.ADD_BUTTON_EXPANDABLE_MENU && actions.isNotEmpty(),
    )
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
