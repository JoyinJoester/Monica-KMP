package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.DesktopToolbarAdd
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.DesktopPageToolbar
import com.monicapass.kmp.ui.components.DesktopToolbarSearch
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopVaultToolbar(state: VaultAppState, onBack: (() -> Unit)?) {
    var newItem by remember(state.desktopSessionVersion) { mutableStateOf(false) }
    val enabled = !state.editorSaveBusy
    RegisterDesktopCommand(DesktopCommand.NEW, enabled) { newItem = true }
    DesktopPageToolbar(
        tag = "vault-toolbar",
        leading = { _, wide ->
            if (onBack != null) {
                val back = stringResource(Res.string.nav_v2_vault_short)
                DesktopTooltip(back) {
                    IconButton(onBack, Modifier.size(38.dp).testTag("return-to-unified-vault"), enabled = enabled) {
                        Icon(MonicaIcons.Navigation.back, back, Modifier.size(20.dp))
                    }
                }
            }
            if (wide) {
                val prefs = state.vaultV2Preferences
                val folder = state.categoryRecords.firstOrNull { it.id == prefs.categoryId }
                val heading = folder?.name ?: when (val source = state.unifiedVaultSource) {
                    null -> stringResource(Res.string.providers_all)
                    "local" -> stringResource(Res.string.category_selection_menu_local_database)
                    else -> state.providers.sourceTiles().firstOrNull { it.key == source }?.name
                        ?: stringResource(Res.string.providers_all)
                }
                Text(heading, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        search = { wide ->
            key(state.desktopSessionVersion) {
                DesktopToolbarSearch(state.unifiedVaultQuery, { state.unifiedVaultQuery = it }, stringResource(Res.string.search), wide,
                    clearTag = "vault-search-clear", hint = stringResource(Res.string.vault_search_syntax), limit = 256)
            }
        },
        actions = { compact, wide ->
            Box(Modifier.widthIn(max = if (wide) 220.dp else 144.dp)) {
                val label = stringResource(Res.string.providers_new_entry)
                DesktopToolbarAdd(label, Modifier.testTag("vault-new"), enabled, compact,
                    tooltip = "$label · ${DesktopCommand.NEW.shortcut}") { newItem = true }
                VaultCreateMenu(state, newItem) { newItem = false }
            }
            VaultMoreButton(state)
        },
    )
}
