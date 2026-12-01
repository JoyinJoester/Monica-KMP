package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.NativeSourceTiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun UnifiedVaultKind.label(): StringResource = when (this) {
    UnifiedVaultKind.ALL -> Res.string.filter_all
    UnifiedVaultKind.PASSWORD -> Res.string.nav_passwords
    UnifiedVaultKind.AUTHENTICATOR -> Res.string.nav_authenticator
    UnifiedVaultKind.NOTE -> Res.string.nav_notes
    UnifiedVaultKind.WALLET -> Res.string.nav_card_wallet
    UnifiedVaultKind.PASSKEY -> Res.string.nav_passkey
    UnifiedVaultKind.STEAM -> Res.string.nav_steam
    UnifiedVaultKind.OTHER -> Res.string.payment_account_type_other
}

private fun UnifiedVaultKind.icon() = when (this) {
    UnifiedVaultKind.PASSWORD -> MonicaIcons.Navigation.passwords
    UnifiedVaultKind.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
    UnifiedVaultKind.NOTE -> MonicaIcons.Navigation.notes
    UnifiedVaultKind.WALLET -> MonicaIcons.Navigation.wallet
    UnifiedVaultKind.PASSKEY -> MonicaIcons.Navigation.passkey
    UnifiedVaultKind.STEAM -> MonicaIcons.Navigation.steam
    else -> MonicaIcons.Field.document
}

@Composable
fun VaultV2Screen(state: VaultAppState, modifier: Modifier = Modifier) {
    val observation = state.providers.loginObservation()
    var native by remember(observation) { mutableStateOf(emptyList<Pair<NativeItemCatalog, NativeItemSummary>>()) }
    var failed by remember(observation) { mutableStateOf(false) }
    var loading by remember(observation) { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var searchExpanded by remember { mutableStateOf(state.unifiedVaultQuery.isNotBlank()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(observation, refresh) {
        loading = true; failed = false; native = emptyList()
        val next = mutableListOf<Pair<NativeItemCatalog, NativeItemSummary>>()
        for (source in state.providers.itemCatalogs()) {
            try { next += source.rows(NativeItemPage.VAULT_V2).map { source to it } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failed = true }
        }
        native = next.filter { it.first.current() }; loading = false
    }
    val local = remember(state.entries, state.secureItems, state.passkeys) {
        localUnifiedVaultItems(state.entries, state.secureItems, state.passkeys)
    }
    val nativeRows = native.filter { it.first.current() }.associateBy { (source, row) -> nativeUnifiedVaultItem(source.key, source.name, row).key }
    val all = local + nativeRows.values.map { (source, row) -> nativeUnifiedVaultItem(source.key, source.name, row) }
    val preferences = state.vaultV2Preferences
    val filtered = filterUnifiedVaultItems(all, preferences, state.unifiedVaultQuery, state.unifiedVaultSource)
    val sections = filtered.groupBy { unifiedVaultSection(it.title) }
    val folders = state.categoryRecords.filter { category -> local.any { category.id in it.categoryIds } }.sortedBy { it.sortOrder }
    val folderMode = state.unifiedVaultQuery.isBlank() && preferences.categoryId == null && !preferences.uncategorizedOnly &&
        !preferences.favoritesOnly && state.unifiedVaultSource in listOf(null, "local")
    val title = state.categoryRecords.firstOrNull { it.id == preferences.categoryId }?.name ?: stringResource(Res.string.nav_v2_vault_short)

    Column(modifier.fillMaxSize().testTag("unified-vault")) {
        ExpressiveTopBar(title = title, searchQuery = state.unifiedVaultQuery,
            onSearchQueryChange = { state.unifiedVaultQuery = it.take(256) }, searchExpanded = searchExpanded,
            onSearchExpandedChange = { searchExpanded = it }, searchHint = stringResource(Res.string.kmp_ui_search_vault),
            actions = {
                SecondaryCategoryAction(state.categoryRecords, preferences.categoryId) {
                    state.updateVaultV2Preferences(preferences.copy(categoryId = it, uncategorizedOnly = false))
                }
                IconButton({ searchExpanded = true }) { Icon(MonicaIcons.Action.search, stringResource(Res.string.search)) }
            })
        LazyColumn(Modifier.fillMaxSize().testTag("unified-vault-list"), contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item("filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(UnifiedVaultKind.entries) { kind ->
                        FilterChip(preferences.filter == kind.name, {
                            state.updateVaultV2Preferences(preferences.copy(filter = kind.name))
                        }, label = { Text(stringResource(kind.label())) }, modifier = Modifier.testTag("vault-kind-" + kind.name))
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(!preferences.favoritesOnly && !preferences.uncategorizedOnly && preferences.categoryId == null, {
                        state.updateVaultV2Preferences(preferences.copy(favoritesOnly = false, uncategorizedOnly = false, categoryId = null))
                    }, label = { Text(stringResource(Res.string.kmp_ui_all_locations)) }) }
                    item { FilterChip(preferences.favoritesOnly, {
                        state.updateVaultV2Preferences(preferences.copy(favoritesOnly = !preferences.favoritesOnly))
                    }, label = { Text(stringResource(Res.string.desktop_note_favorite)) },
                        leadingIcon = { Icon(MonicaIcons.Action.favorite, null, Modifier.size(16.dp)) }) }
                    item { FilterChip(preferences.uncategorizedOnly, {
                        state.updateVaultV2Preferences(preferences.copy(uncategorizedOnly = !preferences.uncategorizedOnly, categoryId = null))
                    }, label = { Text(stringResource(Res.string.migration_notes_filter_uncategorized)) }) }
                }
            }
            if (state.providers.sourceTiles().isNotEmpty()) item("sources") {
                Text(stringResource(Res.string.unified_vault_scope), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                NativeSourceTiles(state.providers)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(state.unifiedVaultSource == null, { state.unifiedVaultSource = null },
                        label = { Text(stringResource(Res.string.workspace_all_sources)) }) }
                    items((listOf("local" to "Monica") + nativeRows.values.map { it.first.key to it.first.name }).distinctBy { it.first }) { (key, name) ->
                        FilterChip(state.unifiedVaultSource == key, { state.unifiedVaultSource = key },
                            label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp)) })
                    }
                }
            }
            if (loading) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (failed) item("retry") { TextButton({ refresh++ }) { Text(stringResource(Res.string.local_retry)) } }
            if (folderMode) itemsIndexed(folders, key = { _, folder -> "folder:" + folder.id }) { index, folder ->
                Surface(onClick = { state.updateVaultV2Preferences(preferences.copy(categoryId = folder.id)) },
                    shape = unifiedRowShape(index, folders.size), color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().testTag("vault-folder-" + folder.id)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(MonicaIcons.Action.folder, null, tint = MaterialTheme.colorScheme.primary)
                        Text(folder.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(local.count { folder.id in it.categoryIds }.toString(), style = MaterialTheme.typography.labelMedium)
                        Icon(MonicaIcons.Navigation.forward, null, Modifier.size(16.dp))
                    }
                }
            }
            if (filtered.isEmpty() && !loading) item("empty") { SecondaryEmptyState(stringResource(Res.string.kmp_ui_no_matching_vault_item)) }
            sections.forEach { (section, rows) ->
                item("header:$section") { Text(section, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                    UnifiedVaultRow(row, index, rows.size, state) {
                        if (row.target != UnifiedVaultTarget.NATIVE) state.openUnifiedVaultItem(row)
                        else nativeRows[row.key]?.let { (source, value) -> scope.launch {
                            try { source.open(value) }
                            catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { native = emptyList(); failed = true; refresh++ }
                        } }
                    }
                }
            }
        }
    }
}

private fun unifiedRowShape(index: Int, count: Int) = RoundedCornerShape(
    topStart = if (index == 0) 16.dp else 4.dp, topEnd = if (index == 0) 16.dp else 4.dp,
    bottomStart = if (index == count - 1) 16.dp else 4.dp, bottomEnd = if (index == count - 1) 16.dp else 4.dp)

@Composable
private fun UnifiedVaultRow(row: UnifiedVaultItem, index: Int, count: Int, state: VaultAppState, open: () -> Unit) {
    Surface(onClick = open, shape = unifiedRowShape(index, count), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("vault-item-" + row.key)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Icon(row.kind.icon(), stringResource(row.kind.label()), Modifier.padding(10.dp).size(22.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(row.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(row.subtitle.ifBlank { stringResource(row.kind.label()) }, row.sourceName).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (row.target == UnifiedVaultTarget.SECURE && row.kind in setOf(UnifiedVaultKind.AUTHENTICATOR, UnifiedVaultKind.STEAM)) {
                    state.secureItems.firstOrNull { it.id == row.id && !it.isDeleted && !it.isArchived }?.authenticator?.let { data ->
                        UnifiedVaultOtp(data, state.uiCustomizationPreferences.authenticatorCardHideCodeByDefault, state.totpTimeOffsetSeconds)
                    }
                }
            }
            if (row.members > 1) Text(row.members.toString(), style = MaterialTheme.typography.labelMedium)
            if (row.favorite) Icon(MonicaIcons.Action.favorite, stringResource(Res.string.kmp_ui_favorited),
                Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun UnifiedVaultOtp(data: VaultAuthenticatorData, hidden: Boolean, offset: Int) {
    val now by rememberAuthenticatorClock()
    val seconds = now / 1_000 + offset
    val window = if (data.otpType == VaultOtpType.HOTP) data.counter else seconds / vaultOtpPeriodSeconds(data)
    val code = remember(data, window) { generateVaultOtp(data, seconds) }
    val label = when { code.isEmpty() -> otpUnavailableText(data); hidden -> maskAuthenticatorCode(code); else -> formatAuthenticatorCode(code) }
    Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("vault-inline-otp"))
}
