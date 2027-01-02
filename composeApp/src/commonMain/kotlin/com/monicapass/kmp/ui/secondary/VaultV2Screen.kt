package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.interaction.collectIsFocusedAsState
import com.monicapass.kmp.ui.desktop.hasDatabaseSidebar
import com.monicapass.kmp.ui.components.rememberConnectedRowShape
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.password.maskCardNumbersInPasswordPreview
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import com.monicapass.kmp.ui.components.DesktopEmptyDetailPane
import com.monicapass.kmp.ui.components.vaultRowColor
import com.monicapass.kmp.ui.components.vaultSelectionMark
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.desktopHorizontalWheel
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.ui.components.DatabaseQuickFilterChip
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.components.FilterMenuButton
import com.monicapass.kmp.ui.components.requestOpenProviderSource
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.NativeSourceTiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

internal fun UnifiedVaultKind.icon() = when (this) {
    UnifiedVaultKind.PASSWORD -> MonicaIcons.Navigation.passwords
    UnifiedVaultKind.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
    UnifiedVaultKind.NOTE -> MonicaIcons.Navigation.notes
    UnifiedVaultKind.WALLET -> MonicaIcons.Navigation.wallet
    UnifiedVaultKind.PASSKEY -> MonicaIcons.Navigation.passkey
    UnifiedVaultKind.STEAM -> MonicaIcons.Navigation.steam
    else -> MonicaIcons.Field.document
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VaultV2Screen(state: VaultAppState, modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(), onOpen: ((UnifiedVaultItem) -> Unit)? = null) {
    val observation = state.providers.loginObservation()
    var native by remember(observation) { mutableStateOf(emptyList<Pair<NativeItemCatalog, NativeItemSummary>>()) }
    var failed by remember(observation) { mutableStateOf(false) }
    var loading by remember(observation) { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var searchExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(state.unifiedVaultQuery.isNotBlank()) }
    val scope = rememberCoroutineScope()
    var filterExpanded by remember { mutableStateOf(false) }
    var menuWidth by remember { mutableStateOf(366.dp) }
    val density = LocalDensity.current
    val quickScroll = rememberLazyListState()
    val folderScroll = rememberLazyListState()
    val searching = state.unifiedVaultQuery.isNotBlank()
    var loginFields by remember(observation, searching) { mutableStateOf(emptyMap<Pair<String, String>, List<String>>()) }
    LaunchedEffect(observation, refresh, searching) {
        loading = true; failed = false; native = emptyList(); loginFields = emptyMap()
        val next = mutableListOf<Pair<NativeItemCatalog, NativeItemSummary>>()
        for (source in state.providers.itemCatalogs()) {
            try { next += source.rows(NativeItemPage.VAULT_V2).map { source to it } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failed = true }
        }
        if (searching) {
            val fields = mutableMapOf<Pair<String, String>, List<String>>()
            for (source in state.providers.uiLoginSources()) {
                try {
                    val summaries = source.passwordSummaries(withFacts = source.kind == com.monicapass.kmp.providers.ProviderSearchKind.MDBX)
                    if (source.current()) for (row in summaries) fields[source.sourceKey to row.id] = listOf(row.username) + row.urls
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { failed = true }
            }
            loginFields = fields
        }
        native = next.filter { it.first.current() }; loading = false
    }
    val local = remember(state.entries, state.secureItems, state.passkeys) {
        localUnifiedVaultItems(state.entries, state.secureItems, state.passkeys)
    }
    val nativeRows = native.filter { it.first.current() }.associateBy { (source, row) -> nativeUnifiedVaultItem(source.key, source.name, row).key }
    val all = local + nativeRows.values.map { (source, row) ->
        nativeUnifiedVaultItem(source.key, source.name, row).copy(searchValues = loginFields[source.key to row.id].orEmpty())
    }
    val preferences = state.vaultV2Preferences
    val query = state.unifiedVaultQuery
    val selectedSource = state.unifiedVaultSource
    val sidebar = hasDatabaseSidebar
    val titlesToTransliterate = remember(all) {
        all.asSequence().map { it.title }.filter(::vaultTitleNeedsTransliteration).toSet()
    }
    var preparedKeys by remember(titlesToTransliterate) {
        mutableStateOf<Map<String, String>?>(if (titlesToTransliterate.isEmpty()) emptyMap() else null)
    }
    LaunchedEffect(titlesToTransliterate) {
        if (titlesToTransliterate.isNotEmpty()) {
            preparedKeys = withContext(Dispatchers.Default) {
                titlesToTransliterate.associateWith { title ->
                    ensureActive()
                    unifiedVaultTitleSortKey(title)
                }
            }
        }
    }
    val sortKeys = preparedKeys
    val grouping = sortKeys == null
    val grouped = remember(all, sortKeys) {
        sortKeys?.let { groupUnifiedVaultItemsByInitial(all, it) }.orEmpty()
    }
    val sections = remember(grouped, preferences, query, selectedSource, sortKeys) {
        filterUnifiedVaultSections(grouped, preferences, query, selectedSource, sortKeys.orEmpty())
    }
    val folders = state.categoryRecords.filter { category -> local.any { category.id in it.categoryIds } }.sortedBy { it.sortOrder }
    val title = state.categoryRecords.firstOrNull { it.id == preferences.categoryId }?.name ?: stringResource(Res.string.providers_all)
    val activeFilters = listOf(preferences.favoritesOnly, preferences.uncategorizedOnly,
        preferences.categoryId != null, preferences.filter != "ALL", !sidebar && selectedSource != null).count { it }
    val filterButton: @Composable () -> Unit = {
        Box {
            FilterMenuButton(activeFilters, "vault-filter-open") { filterExpanded = true }
            VaultFilterMenu(state, filterExpanded, menuWidth, local) { filterExpanded = false }
        }
    }

    Column(modifier.fillMaxSize().testTag("unified-vault").onSizeChanged {
        menuWidth = with(density) { (it.width.toDp() - 24.dp).coerceIn(200.dp, 420.dp) }
    }) {
        if (!isDesktopUi) ExpressiveTopBar(title = title, modifier = Modifier.testTag("vault-toolbar"), searchQuery = state.unifiedVaultQuery,
            onSearchQueryChange = { state.unifiedVaultQuery = it.take(256) }, searchExpanded = searchExpanded,
            onSearchExpandedChange = { searchExpanded = it }, searchHint = stringResource(Res.string.vault_search_syntax),
            actions = {
                filterButton()
                com.monicapass.kmp.ui.desktop.DesktopTooltip(stringResource(Res.string.search)) {
                    IconButton({ searchExpanded = true }, Modifier.testTag("vault-search-open")) { Icon(MonicaIcons.Action.search, stringResource(Res.string.search)) }
                }
                VaultMoreButton(state)
            })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f).testTag("vault-quick-shortcuts").desktopHorizontalWheel(quickScroll), state = quickScroll, contentPadding = PaddingValues(start = 12.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isDesktopUi && !sidebar && (state.providers.sourceTiles().isNotEmpty() || state.unifiedVaultSource != null)) {
                    item("database") {
                        DatabaseQuickFilterChip(
                            state = state,
                            selectedSourceKey = state.unifiedVaultSource,
                            chipTag = "vault-quick-database",
                            menuTagPrefix = "vault-quick-source",
                            onSelectAll = { state.unifiedVaultSource = null },
                            onSelectLocal = { state.unifiedVaultSource = "local" },
                            onSelectTile = { tile ->
                                if (tile.open) {
                                    state.unifiedVaultSource = tile.key
                                    if (preferences.categoryId != null) state.updateVaultV2Preferences(preferences.copy(categoryId = null))
                                } else {
                                    requestOpenProviderSource(state, tile) {
                                        state.unifiedVaultSource = tile.key
                                        if (preferences.categoryId != null) state.updateVaultV2Preferences(preferences.copy(categoryId = null))
                                    }
                                }
                            },
                        )
                    }
                }
                items(listOf("FAVORITE", "AUTHENTICATOR", "NOTE", "UNCATEGORIZED")) { VaultQuickFilter(state, it) }
                if (preferences.filter !in listOf("ALL", "AUTHENTICATOR", "NOTE")) item {
                    UnifiedVaultKind.entries.firstOrNull { it.name == preferences.filter }?.let { VaultQuickFilter(state, it.name) }
                }
            }
            if (isDesktopUi) filterButton()
        }
        if (folders.isNotEmpty() && state.unifiedVaultSource in listOf(null, "local")) {
            LazyRow(Modifier.fillMaxWidth().testTag("vault-folder-shortcuts").desktopHorizontalWheel(folderScroll), state = folderScroll, contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(folders, key = { it.id }) { folder ->
                    VaultFilterChip(state, preferences.categoryId == folder.id, folder.name, MonicaIcons.Action.folder, "vault-folder-${folder.id}") {
                        state.updateVaultV2Preferences(preferences.copy(categoryId = if (preferences.categoryId == folder.id) null else folder.id, uncategorizedOnly = false))
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize().testTag("unified-vault-list"), state = listState, contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (!isDesktopUi && state.providers.sourceTiles().isNotEmpty()) item("sources") {
                NativeSourceTiles(state.providers) { tile ->
                    requestOpenProviderSource(state, tile)
                }
            }
            if (loading || grouping) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (failed) item("retry") {
                Surface(
                    shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.pane,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(Res.string.kmp_filter_source_changed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                        FilledTonalButton(onClick = { refresh++ }, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.local_retry)) }
                    }
                }
            }
            if (sections.isEmpty() && !loading && !grouping && !failed) item("empty") {
                val locked = state.providers.sourceTiles().singleOrNull { it.key == state.unifiedVaultSource && !it.open }
                if (locked == null) {
                    val firstUse = all.isEmpty() && query.isBlank() && selectedSource == null && state.providers.sourceTiles().isEmpty()
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        SecondaryEmptyState(stringResource(if (firstUse) Res.string.v2_no_items else Res.string.kmp_ui_no_matching_vault_item))
                        if (activeFilters > 0 || query.isNotBlank()) TextButton({ state.unifiedVaultQuery = ""; clearVaultFilters(state, keepDatabase = sidebar) }) {
                            Text(stringResource(Res.string.local_clear_filters))
                        }
                    }
                }
                else Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.providers_search_locked), style = MaterialTheme.typography.bodyMedium)
                    FilledTonalButton({ requestOpenProviderSource(state, locked) }, enabled = !state.providers.busy) {
                        Text(stringResource(Res.string.providers_open))
                    }
                }
            }
            sections.forEach { (section, rows) ->
                item("header:$section") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Text(
                                section,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                            )
                        }
                        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f))
                    }
                }
                itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                    UnifiedVaultRow(row, index, rows.size, state) {
                        if (onOpen != null && row.target != UnifiedVaultTarget.NATIVE) onOpen(row)
                        else state.desktopWorkspace.requestLeave {
                            if (row.target != UnifiedVaultTarget.NATIVE) state.openUnifiedVaultItem(row)
                            else nativeRows[row.key]?.let { (source, value) ->
                                fun retry() { native = emptyList(); failed = true; refresh++ }
                                if (isDesktopUi) {
                                    state.isAddDialogOpen = false
                                    state.closeSecondaryEditor()
                                    state.desktopWorkspace.resetEditors()
                                    state.openNativeRecord(source, value, ::retry)
                                } else scope.launch {
                                    try { source.open(value) }
                                    catch (cancel: CancellationException) { throw cancel }
                                    catch (_: Exception) { retry() }
                                }
                            }
                        }
                    }
                }
            }
        }
        DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
internal fun VaultMoreButton(state: VaultAppState) {
    val sidebar = hasDatabaseSidebar
    var moreExpanded by remember(state.desktopSessionVersion) { mutableStateOf(false) }
    Box {
        com.monicapass.kmp.ui.desktop.DesktopTooltip(stringResource(Res.string.more_options)) {
            IconButton({ moreExpanded = true }, Modifier.then(if (isDesktopUi) Modifier.size(40.dp) else Modifier).testTag("vault-more-open")) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
        }
        MonicaDropdownMenu(moreExpanded, { moreExpanded = false }) {
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.workspace_open_data)) },
                onClick = { moreExpanded = false; state.desktopWorkspace.requestLeave { state.openSettingsPage("DATA") } }, leadingIcon = { Icon(MonicaIcons.Action.folder, null) })
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.local_clear_filters)) },
                onClick = { clearVaultFilters(state, keepDatabase = sidebar); moreExpanded = false }, leadingIcon = { Icon(MonicaIcons.Action.clear, null) })
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.local_lock_vault)) },
                onClick = { moreExpanded = false; state.lock() }, leadingIcon = { Icon(MonicaIcons.Navigation.passwords, null) })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnifiedVaultRow(row: UnifiedVaultItem, index: Int, count: Int, state: VaultAppState, open: () -> Unit) {
    val selected = if (row.target == UnifiedVaultTarget.NATIVE) {
        state.currentNativeRecord?.let { it.sourceKey == row.source && it.itemId == row.id } == true
    } else state.returnToUnifiedVault && when (row.target) {
        UnifiedVaultTarget.PASSWORD -> state.currentDestination == VaultDestination.PASSWORDS && state.selectedEntryId == row.id
        UnifiedVaultTarget.SECURE -> (state.secondaryEditorItemId ?: state.secondaryDetailItemId) == row.id
        UnifiedVaultTarget.PASSKEY -> state.passkeyDetailItemId == row.id
        UnifiedVaultTarget.NATIVE -> false
    }
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = open,
        interactionSource = interactions,
        shape = rememberConnectedRowShape(index, count, interactions, selected,
            outerRadius = if (isDesktopUi) 22.dp else 18.dp, innerRadius = 4.dp, reduceAnimations = state.reduceAnimations),
        color = vaultRowColor(selected, hovered || focused),
        modifier = Modifier.fillMaxWidth().testTag("vault-item-" + row.key).semantics { this.selected = selected },
    ) {
        Row(
            Modifier.vaultSelectionMark(selected).padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp).heightIn(min = 50.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val typeLabel = stringResource(row.kind.label())
            val active = selected || hovered || focused
            val accent = when (row.kind) {
                UnifiedVaultKind.WALLET, UnifiedVaultKind.NOTE -> colors.tertiaryContainer
                UnifiedVaultKind.PASSWORD -> colors.primaryContainer
                else -> colors.secondaryContainer
            }
            MonicaMorphingMedallion(
                icon = row.kind.icon(), active = active, size = 40.dp, iconSize = 20.dp,
                modifier = Modifier.semantics { contentDescription = typeLabel },
                containerColor = if (active) colors.primary else accent,
                contentColor = if (active) colors.onPrimary else contentColorFor(accent),
                activePolygon = when (row.kind) {
                    UnifiedVaultKind.WALLET -> MaterialShapes.Clover4Leaf
                    UnifiedVaultKind.AUTHENTICATOR, UnifiedVaultKind.STEAM -> MaterialShapes.SoftBurst
                    else -> MaterialShapes.Cookie9Sided
                },
                rotationDegrees = 0f, reduceAnimations = state.reduceAnimations,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(maskCardNumbersInPasswordPreview(row.title).ifBlank { stringResource(Res.string.kmp_ui_unnamed) },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(maskCardNumbersInPasswordPreview(row.subtitle).ifBlank { typeLabel }, Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(row.sourceName, Modifier.widthIn(max = 104.dp), style = MaterialTheme.typography.labelSmall,
                        color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (row.target == UnifiedVaultTarget.SECURE && row.kind in setOf(UnifiedVaultKind.AUTHENTICATOR, UnifiedVaultKind.STEAM)) {
                    state.secureItems.firstOrNull { it.id == row.id && !it.isDeleted && !it.isArchived }?.authenticator?.let { data ->
                        UnifiedVaultOtp(state, data)
                    }
                }
            }
            if (row.members > 1) Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
            ) {
                Text(row.members.toString(), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
            }
            if (row.favorite) Icon(MonicaIcons.Action.favorite, stringResource(Res.string.kmp_ui_favorited),
                Modifier.size(16.dp), tint = colors.primary)
        }
    }
}

@Composable
private fun UnifiedVaultOtp(state: VaultAppState, data: VaultAuthenticatorData) {
    val hidden = state.uiCustomizationPreferences.authenticatorCardHideCodeByDefault
    val offset = state.totpTimeOffsetSeconds
    val now by rememberAuthenticatorClock()
    val seconds = now / 1_000 + offset
    val window = if (data.otpType == VaultOtpType.HOTP) data.counter else seconds / vaultOtpPeriodSeconds(data)
    val code = remember(data, window) { generateVaultOtp(data, seconds) }
    val label = when { code.isEmpty() -> otpUnavailableText(data); hidden -> maskAuthenticatorCode(code); else -> formatAuthenticatorCode(code) }
    val clipboard = com.monicapass.kmp.ui.platform.LocalSensitiveClipboard.current
    val session = state.desktopSessionVersion
    val resumed by rememberUpdatedState(com.monicapass.kmp.ui.platform.LocalAppResumed.current)
    val scope = rememberCoroutineScope()
    var copied by remember(session, data, window, resumed) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(copied) { if (copied != null) { kotlinx.coroutines.delay(1800); copied = null } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).testTag("vault-inline-otp"))
        if (code.isNotEmpty() && data.otpType != VaultOtpType.HOTP) {
            val period = vaultOtpPeriodSeconds(data)
            CircularProgressIndicator(progress = { 1f - seconds.mod(period).toFloat() / period },
                modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            IconButton(onClick = {
                scope.launch {
                    fun current() = state.isUnlocked && resumed && state.desktopSessionVersion == session
                    val result = try { clipboard.copySensitiveIfCurrent(code, current = ::current) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { false }
                    if (current()) copied = result
                }
            }, modifier = Modifier.size(36.dp).testTag("vault-otp-copy")) {
                Icon(MonicaIcons.Action.copy, stringResource(Res.string.copy_verification_code), Modifier.size(18.dp))
            }
        }
    }
    copied?.let { ok ->
        Text(stringResource(if (ok) Res.string.verification_code_copied else Res.string.authenticator_clipboard_failed),
            style = MaterialTheme.typography.labelSmall, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun UnifiedVaultEmptyDetail(state: VaultAppState, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier.testTag("vault-empty-detail"), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        DesktopEmptyDetailPane(icon = MonicaIcons.Navigation.home, title = stringResource(Res.string.desktop_select_item))
        Box {
            FilledTonalButton({ expanded = true }, Modifier.testTag("vault-empty-new")) {
                Icon(MonicaIcons.Action.add, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.providers_new_entry))
            }
            VaultCreateMenu(state, expanded) { expanded = false }
        }
    }
}

@Composable
internal fun VaultCreateMenu(state: VaultAppState, expanded: Boolean, dismiss: () -> Unit) {
    if (!expanded) return
    val session = state.desktopSessionVersion
    val sources = state.providers.sourceTiles().sortedByDescending { it.key == (state.unifiedVaultSource ?: state.providers.connections.defaultLoginSource) }
    var choosingSource by remember { mutableStateOf(false) }
    fun create(kind: UnifiedVaultKind, target: String = "local") {
        dismiss()
        state.desktopWorkspace.requestLeave {
            if (!state.isUnlocked || state.desktopSessionVersion != session || state.editorSaveBusy) return@requestLeave
            val tile = if (target == "local") null else state.providers.sourceTiles().singleOrNull { it.key == target } ?: return@requestLeave
            state.desktopWorkspace.resetEditors()
            state.isAddDialogOpen = false
            when {
                tile != null -> {
                    state.selectDestination(VaultDestination.VAULT_V2)
                    state.startNativePassword(tile, null)
                }
                kind == UnifiedVaultKind.PASSWORD -> {
                    state.clearFilters()
                    state.searchQuery = ""
                    state.requestNewLocalLogin()
                }
                else -> {
                    val destination = when (kind) {
                        UnifiedVaultKind.NOTE -> VaultDestination.NOTES
                        UnifiedVaultKind.AUTHENTICATOR -> VaultDestination.AUTHENTICATOR
                        else -> VaultDestination.WALLET
                    }
                    state.selectDestination(destination)
                    state.selectSecondarySource(destination, "local")
                    state.openSecondaryEditor(null)
                }
            }
        }
    }
    MonicaDropdownMenu(expanded, dismiss) {
        if (choosingSource) {
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.ux_new_location)) },
                leadingIcon = { Icon(MonicaIcons.Navigation.back, null) }, onClick = { choosingSource = false })
            for (tile in sources) {
                MonicaDropdownMenuItem(text = { Text(if (tile.open) tile.name else stringResource(Res.string.ux_open_for_create, tile.name)) },
                    enabled = !state.providers.busy, onClick = { create(UnifiedVaultKind.PASSWORD, tile.key) })
            }
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.ux_local_vault)) },
                modifier = Modifier.testTag("vault-create-local"), onClick = { create(UnifiedVaultKind.PASSWORD) })
        } else {
            for (kind in listOf(UnifiedVaultKind.PASSWORD, UnifiedVaultKind.NOTE, UnifiedVaultKind.AUTHENTICATOR, UnifiedVaultKind.WALLET)) {
                val choose = kind == UnifiedVaultKind.PASSWORD && sources.isNotEmpty()
                MonicaDropdownMenuItem(text = { Text(stringResource(kind.label())) },
                    modifier = Modifier.testTag("vault-create-$kind"), leadingIcon = { Icon(kind.icon(), null) },
                    trailingIcon = { if (choose) Icon(MonicaIcons.Action.expandMore, null) else Text(stringResource(Res.string.ux_local_vault), style = MaterialTheme.typography.labelSmall) },
                    onClick = { if (choose) choosingSource = true else create(kind) })
            }
        }
    }
}
