package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.DesktopConnectedAction
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.vaultOtpRemainingSeconds
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.SteamAuthenticationIssue
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.steam.SteamLoginChallenge
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.steam.SteamConfirmation
import com.monicapass.kmp.steam.SteamInventoryGame
import com.monicapass.kmp.steam.SteamInventoryItem
import com.monicapass.kmp.steam.SteamMarketListing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class SteamSection(val label: StringResource) {
    CODE(Res.string.steam_section_code),
    CONFIRMATIONS(Res.string.steam_section_confirmations),
    INVENTORY(Res.string.steam_section_inventory),
    MARKET(Res.string.steam_section_market),
    SECURITY(Res.string.pc_steam_security),
}

internal enum class SteamAuthenticationMode { CREDENTIALS, QR }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SteamVaultScreen(state: VaultAppState, modifier: Modifier = Modifier, onLocal: () -> Unit = {}) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        SteamVaultContent(state, Modifier.fillMaxSize(), onLocal, maxWidth >= 960.dp * LocalDensity.current.fontScale)
    }
    NativeSteamSessionDialogs(state)
    ProtectedSteamOnlineDialogs(state)
    SteamReplacementHistoryDialogs(state.providers, state::refreshSteamNativeAccounts)
    SteamReplacementRecoveryDialogs(state.providers, state::refreshSteamNativeAccounts)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SteamVaultContent(state: VaultAppState, modifier: Modifier, onLocal: () -> Unit, wide: Boolean) {
    DisposableEffect(state) { onDispose { state.leaveSteamSources() } }
    var nowSeconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var requestedWidth by rememberSaveable { mutableStateOf<Float?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var selectedSection by remember { mutableStateOf(SteamSection.CONFIRMATIONS) }
    var itemToDelete by remember { mutableStateOf<VaultSecureItem?>(null) }
    var showAddMethodDialog by remember { mutableStateOf(false) }
    var showTopActionsMenu by remember { mutableStateOf(false) }
    var showStorageSourceMenu by remember { mutableStateOf(false) }
    val guardSeconds = nowSeconds + state.totpTimeOffsetSeconds
    // Capture render inputs in the parent. Lazy item compositions must update when
    // asynchronous native reads finish, even though the VaultAppState instance is unchanged.
    val nativeSource = state.steamNativeSource
    val nativeSourceCurrent = state.steamNativeSourceCurrent
    val nativeAccounts = state.steamOnlineAccounts
    val nativeSelectedId = state.steamNetworkItemId
    val nativeBusy = state.steamNetworkBusy || state.steamAuthBusy
    val nativeReloading = state.steamNativeReloading
    val nativeFailed = state.steamNetworkError != null || state.steamAuthError != null
    val protectedSourceEpochMillis = state.currentEpochMillis()
    LaunchedEffect(state.steamNativeSource, state.steamNativeSourceCurrent, state.steamOnlineAccounts.map { it.id },
        guardSeconds / 30, selectedSection) {
        if (selectedSection == SteamSection.CODE && state.steamNativeSourceCurrent) state.nativeSteamGuard.refresh()
        else state.nativeSteamGuard.clear()
    }
    LaunchedEffect(state.steamNativeSource?.key) {
        selectedSection = SteamSection.CONFIRMATIONS
        selectedId = null
    }
    LaunchedEffect(Unit) {
        while (true) {
            nowSeconds = System.currentTimeMillis() / 1_000
            state.expireProtectedSteamOnline()
            delay(1_000)
        }
    }
    val items = state.visibleSecureItems(VaultSecureItemType.AUTHENTICATOR)
        .filter { it.authenticator?.otpType == VaultOtpType.STEAM }
    val sessionItems = state.steamOnlineAccounts.filter { item -> state.steamSession(item.id)?.hasCommunitySession == true }
    val selectableAccounts = if (state.steamNativeSource != null) state.steamOnlineAccounts else sessionItems
    val networkItemId = state.steamNetworkItemId?.takeIf { id -> selectableAccounts.any { it.id == id } }
        ?: selectableAccounts.firstOrNull()?.id
    LaunchedEffect(networkItemId, state.steamAuthBusy) {
        // A successful native write invalidates the old revision until the source is reread.
        // An effect queued by that render can run after the new lease has already been published.
        // Recheck live accounts rather than applying the render's temporary empty selection.
        if (!state.steamAuthBusy) {
            val currentAccounts = state.steamOnlineAccounts.filter {
                state.steamNativeSource != null || state.steamSession(it.id)?.hasCommunitySession == true
            }
            val currentId = state.steamNetworkItemId?.takeIf { id -> currentAccounts.any { it.id == id } }
                ?: currentAccounts.firstOrNull()?.id
            if (currentId != state.steamNetworkItemId) state.selectSteamNetworkItem(currentId)
        }
    }
    val refreshNetwork = {
        if (networkItemId != null) {
            val itemId = networkItemId
            when (selectedSection) {
                SteamSection.CONFIRMATIONS -> state.refreshSteamConfirmations(itemId!!)
                SteamSection.INVENTORY -> state.refreshSteamInventory(itemId!!)
                SteamSection.MARKET -> state.refreshSteamMarket(itemId!!)
                SteamSection.SECURITY -> state.refreshSteamPendingLogins(itemId!!)
                SteamSection.CODE -> Unit
            }
        }
    }
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.authenticator?.otpType == VaultOtpType.STEAM }
    }
    if (state.isSecondaryEditorOpen) {
        AuthenticatorEditor(
            state = state,
            item = editorItem,
            onBack = state::closeSecondaryEditor,
            onSave = state::saveSecureItem,
            createId = state::createItemId,
            modifier = modifier,
            initialOtpType = VaultOtpType.STEAM,
        )
        return
    }
    val selectedItem = items.firstOrNull { it.id == selectedId }
    val splitGuard = wide && state.steamNativeSource != null && selectedSection == SteamSection.CODE
    if (!splitGuard && selectedId?.startsWith("native-steam:") == true && state.steamNativeSource != null) {
        NativeSteamGuardDetail(state, selectedId!!, guardSeconds, onBack = { selectedId = null }, modifier = modifier)
        return
    }
    if (selectedItem != null) {
        SteamGuardDetailPage(
            item = selectedItem,
            nowSeconds = nowSeconds,
            state = state,
            onBack = { selectedId = null },
            onDelete = {
                itemToDelete = selectedItem
                selectedId = null
            },
            modifier = modifier,
        )
        itemToDelete?.let { item ->
            SteamDeleteDialog(item, state) { itemToDelete = null }
        }
        return
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewportWidth = maxWidth
        val splitWidth = desktopSplitWidth(requestedWidth?.dp ?: viewportWidth * .42f, viewportWidth)
        val compactGuardToolbar = isDesktopUi && viewportWidth < 560.dp * LocalDensity.current.fontScale
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                SecondaryExpressiveTopBar(
                    state = state,
                    title = if (compactGuardToolbar) "" else stringResource(if (selectedSection == SteamSection.CODE) Res.string.nav_steam else Res.string.pc_steam_online),
                    searchHint = when (selectedSection) {
                        SteamSection.CODE -> stringResource(Res.string.steam_search_tokens_hint)
                        SteamSection.CONFIRMATIONS -> stringResource(Res.string.steam_search_confirmations_hint)
                        SteamSection.INVENTORY -> stringResource(Res.string.steam_search_inventory_hint)
                        SteamSection.MARKET -> stringResource(Res.string.steam_search_market_hint)
                        SteamSection.SECURITY -> stringResource(Res.string.pc_steam_security)
                    },
                    leadingActions = {
                        if (!compactGuardToolbar) TextButton(onClick = onLocal, modifier = Modifier.testTag("steam_online_back")) { Text(stringResource(Res.string.pc_steam_local)) }
                        if (selectedSection != SteamSection.CODE) {
                            IconButton(
                                onClick = refreshNetwork,
                                modifier = Modifier.testTag("steam_online_refresh"),
                                enabled = networkItemId?.let { state.steamSession(it)?.hasCommunitySession } == true && !state.steamNetworkBusy,
                            ) {
                                if (state.steamNetworkBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(MonicaIcons.Action.refresh, contentDescription = stringResource(Res.string.refresh))
                                }
                            }
                        }
                        Box {
                            IconButton(onClick = { showStorageSourceMenu = true }, modifier = Modifier.testTag("steam_source_menu")) {
                                Icon(MonicaIcons.Action.folder, contentDescription = stringResource(Res.string.kmp_steam_storage_source))
                            }
                            MonicaDropdownMenu(
                                expanded = showStorageSourceMenu,
                                onDismissRequest = { showStorageSourceMenu = false },
                                style = MonicaMenuStyle.CHOICE) {
                                MonicaDropdownMenuItem(
                                    text = { Text(stringResource(Res.string.kmp_steam_local_storage)) },
                                    leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
                                    trailingIcon = if (state.steamNativeSource == null) {
                                        {
                                        Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.steam_selected_account_marker))
                                        }
                                    } else null,
                                    onClick = { state.selectSteamNativeSource(null); showStorageSourceMenu = false },
                                    selected = state.steamNativeSource == null)
                                listOfNotNull(state.providers.nativeSteamSource(), state.providers.mdbx.nativeSteamSource()).forEach { source ->
                                    MonicaDropdownMenuItem(text = { Text(source.name) },
                                        leadingIcon = { Icon(MonicaIcons.Action.folder, null) },
                                        selected = state.steamNativeSource?.key == source.key,
                                        onClick = { state.selectSteamNativeSource(source); selectedSection = SteamSection.CONFIRMATIONS; showStorageSourceMenu = false },
                                        modifier = Modifier.testTag("steam_native_source_${if (source.key.startsWith("bitwarden:")) "bitwarden" else if (source.key.startsWith("mdbx:")) "mdbx" else "keepass"}"))
                                }
                                if (selectedSection != SteamSection.CODE) {
                                    sessionItems.forEach { account ->
                                        MonicaDropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(account.title)
                                                    Text(
                                                        account.accountName.ifBlank { stringResource(Res.string.steam_code_label) },
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            },
                                            leadingIcon = { Icon(MonicaIcons.Navigation.steam, contentDescription = null) },
                                            trailingIcon = if (account.id == networkItemId) {
                                                {
                                                    Icon(
                                                        MonicaIcons.Action.check,
                                                        contentDescription = stringResource(Res.string.steam_selected_account_marker),
                                                    )
                                                }
                                            } else null,
                                            onClick = {
                                                state.selectSteamNetworkItem(account.id)
                                                showStorageSourceMenu = false
                                            },
                                            selected = account.id == networkItemId)
                                    }
                                }
                            }
                        }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { showTopActionsMenu = true }, modifier = Modifier.testTag("steam_online_menu")) {
                                Icon(MonicaIcons.Action.more, contentDescription = stringResource(Res.string.field_action_more))
                            }
                            MonicaDropdownMenu(
                                expanded = showTopActionsMenu,
                                onDismissRequest = { showTopActionsMenu = false },
                                style = MonicaMenuStyle.CHOICE) {
                                if (compactGuardToolbar) MonicaDropdownMenuItem(
                                    text = { Text(stringResource(Res.string.pc_steam_local)) },
                                    leadingIcon = { Icon(MonicaIcons.Navigation.back, null) },
                                    modifier = Modifier.testTag("steam_local_menu"),
                                    onClick = { showTopActionsMenu = false; onLocal() })
                                SteamSection.entries.forEach { section ->
                                    MonicaDropdownMenuItem(
                                        text = { Text(stringResource(section.label)) },
                                        leadingIcon = {
                                            Icon(
                                                when (section) {
                                                    SteamSection.CODE -> MonicaIcons.Action.generate
                                                    SteamSection.CONFIRMATIONS -> MonicaIcons.Field.security
                                                    SteamSection.INVENTORY -> MonicaIcons.Navigation.wallet
                                                    SteamSection.MARKET -> MonicaIcons.Navigation.dashboard
                                                    SteamSection.SECURITY -> MonicaIcons.Field.security
                                                },
                                                contentDescription = null,
                                            )
                                        },
                                        trailingIcon = if (selectedSection == section) {
                                            {
                                                Icon(
                                                    MonicaIcons.Action.check,
                                                    contentDescription = stringResource(Res.string.steam_selected_account_marker),
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            selectedSection = section
                                            selectedId = null
                                            showTopActionsMenu = false
                                        },
                                        selected = selectedSection == section,
                                        modifier = Modifier.testTag("steam_section_${section.name.lowercase()}"))
                                }
                                MonicaDropdownMenuItem(
                                    text = { Text(stringResource(Res.string.steam_add_account_button)) },
                                    leadingIcon = { Icon(MonicaIcons.Action.add, contentDescription = null) },
                                    onClick = {
                                        showTopActionsMenu = false
                                        showAddMethodDialog = true
                                    })
                                MonicaDropdownMenuItem(
                                    text = { Text(stringResource(Res.string.nav_settings)) },
                                    leadingIcon = { Icon(MonicaIcons.Navigation.settings, null) },
                                    onClick = {
                                        showTopActionsMenu = false
                                        state.selectDestination(com.monicapass.kmp.presentation.VaultDestination.SETTINGS)
                                    })
                            }
                        }
                    },
                )
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                val listModifier = if (splitGuard) (if (isDesktopUi) Modifier.width(splitWidth) else Modifier.weight(.42f))
                    .testTag("steam_native_guard_list_pane") else Modifier.fillMaxSize()
                Box(listModifier.fillMaxHeight()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(end = if (isDesktopUi) 12.dp else 0.dp).testTag("steam_native_guard_list"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (state.providers.steamReplacementHistoryKeys.isNotEmpty()) item("steam-session-history") {
                            SteamReplacementHistoryEntries(state.providers, Modifier.widthIn(max = 840.dp))
                        }
                        if (state.providers.steamReplacementRecoveryKeys.isNotEmpty()) item("steam-session-recovery") {
                            SteamReplacementRecoveryEntries(state.providers, Modifier.widthIn(max = 840.dp))
                        }
                        if (nativeSource != null) item("native-source") {
                            SteamNativeSourceCard(state, nativeSource, nativeSourceCurrent, nativeAccounts, nativeSelectedId, nativeBusy, nativeFailed, nativeReloading,
                                Modifier.widthIn(max = 840.dp).fillMaxWidth(), compact = selectedSection == SteamSection.CODE)
                        }
                        if (nativeSource?.expiresAtEpochMillis != null) item("protected-steam-access") {
                            ProtectedSteamOnlineAccess(state, protectedSourceEpochMillis, Modifier.widthIn(max = 840.dp))
                        }
                        if (selectedSection != SteamSection.CODE) {
                            item("network") {
                                SteamNetworkSection(
                                    section = selectedSection,
                                    state = state,
                                    sessionItems = sessionItems,
                                    selectedItemId = networkItemId,
                                    onRefresh = refreshNetwork,
                                    onOpenSessionSetup = {
                                        if (state.steamNativeSource != null) state.selectSteamNetworkItem(state.steamOnlineAccounts.firstOrNull()?.id)
                                        else {
                                            val firstItem = items.firstOrNull()
                                            if (firstItem == null) showAddMethodDialog = true else selectedId = firstItem.id
                                        }
                                    },
                                    modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth(),
                                )
                            }
                        } else if (state.steamNativeSource != null) {
                            val guards = state.nativeSteamGuard.visible(guardSeconds).filter {
                                state.searchQuery.isBlank() || it.title.contains(state.searchQuery, true) || it.accountName.contains(state.searchQuery, true)
                            }
                            if (guards.isEmpty() && nativeSourceCurrent) item("guard-status") {
                                Text(stringResource(if (nativeAccounts.isEmpty()) Res.string.steam_empty_title else Res.string.kmp_steam_guard_checking),
                                    Modifier.testTag("steam_native_guard_status"))
                            }
                            val unifiedProgress = state.uiCustomizationPreferences.validatorUnifiedProgressBar ==
                                com.monicapass.kmp.domain.UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED
                            if (guards.isNotEmpty() && unifiedProgress) item("guard-progress") {
                                NativeSteamGuardProgress(state, Modifier.widthIn(max = 840.dp))
                            }
                            items(guards, key = { it.id }) { view ->
                                NativeSteamGuardCard(state, view, onOpen = {
                                    scope.launch { if (state.nativeSteamGuard.validate(view.id)) selectedId = view.id }
                                }, modifier = Modifier.widthIn(max = 840.dp), showProgress = !unifiedProgress)
                            }
                        } else {
                            if (items.isEmpty()) item("empty") { SecondaryEmptyState(stringResource(Res.string.steam_empty_title)) }
                            items(items, key = VaultSecureItem::id) { item ->
                            val data = item.authenticator ?: return@items
                            val interactions = remember { MutableInteractionSource() }
                            val code = generateVaultOtp(data, nowSeconds)
                            val desktop = isDesktopUi
                            Card(
                                modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth().rowMarker(interactions).combinedClickable(interactionSource = interactions, indication = null,
                                    onClick = { selectedId = item.id },
                                    onLongClick = { scope.launch { clipboard.copySensitive(code) } },
                                ),
                                shape = if (desktop) DesktopExpressive.pane else MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = if (desktop) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer),
                                elevation = CardDefaults.cardElevation(defaultElevation = if (desktop) 0.dp else 2.dp),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier.size(40.dp).clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                MonicaIcons.Navigation.steam,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            if (data.accountName.isNotBlank()) {
                                                Text(data.accountName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        if (item.isFavorite) {
                                            Icon(
                                                MonicaIcons.Action.favorite,
                                                contentDescription = stringResource(Res.string.favorite),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.size(16.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            formatSteamCode(code),
                                            style = MaterialTheme.typography.headlineLarge,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(stringResource(Res.string.next), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                            Text(
                                                formatSteamCode(generateVaultOtp(data, nowSeconds + data.period)),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.size(8.dp))
                                    val remaining = vaultOtpRemainingSeconds(data, nowSeconds)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        LinearProgressIndicator(
                                            progress = { 1f - remaining.toFloat() / data.period.coerceAtLeast(1).toFloat() },
                                            modifier = Modifier.weight(1f),
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                        Text(stringResource(Res.string.steam_seconds_remaining, remaining), modifier = Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        }
                    }
                    DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                if (splitGuard) {
                    if (isDesktopUi) DesktopSplitHandle(splitWidth, viewportWidth, { requestedWidth = it.value })
                    Box(Modifier.weight(if (isDesktopUi) 1f else .58f).fillMaxSize().testTag("steam_native_guard_detail_pane")) {
                        selectedId?.let { id -> NativeSteamGuardDetail(state, id, guardSeconds,
                            onBack = { selectedId = null }, modifier = Modifier.fillMaxSize(), showProgress = false) }
                    }
                }
            }
        }
    }

    itemToDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.steam_delete_account_title), fontWeight = FontWeight.SemiBold) },
            text = { Text(stringResource(Res.string.kmp_steam_delete_warning, item.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        state.deleteSecureItem(item.id)
                        itemToDelete = null
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text(stringResource(Res.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { itemToDelete = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    if (showAddMethodDialog) {
        AlertDialog(
            onDismissRequest = { if (!state.exchangeBusy) showAddMethodDialog = false },
            shape = DesktopExpressive.dialog,
            icon = { Icon(MonicaIcons.Navigation.steam, contentDescription = null) },
            title = { Text(stringResource(Res.string.steam_add_account_title), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.kmp_steam_add_account_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        onClick = {
                            showAddMethodDialog = false
                            state.importSteamMaFile()
                        },
                        enabled = !state.exchangeBusy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(MonicaIcons.Action.importFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.steam_add_method_mafile))
                    }
                    OutlinedButton(
                        onClick = {
                            showAddMethodDialog = false
                            state.openSecondaryEditor(null)
                        },
                        enabled = !state.exchangeBusy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(MonicaIcons.Action.edit, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.kmp_steam_manual_add))
                    }
                    if (state.exchangeBusy) com.monicapass.kmp.ui.components.MonicaLoadingIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddMethodDialog = false }, enabled = !state.exchangeBusy) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    val exchangeResult = state.exchangeError ?: state.exchangeMessage
    if (exchangeResult != null && !state.importFeedback) {
        AlertDialog(
            onDismissRequest = state::clearExchangeResult,
            shape = DesktopExpressive.dialog,
            title = {
                Text(stringResource(if (state.exchangeError == null) Res.string.import_data_success else Res.string.steam_import_failed), fontWeight = FontWeight.SemiBold)
            },
            text = { Text(exchangeResult) },
            confirmButton = { Button(onClick = state::clearExchangeResult, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.ok)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SteamNativeSourceCard(state: VaultAppState, source: com.monicapass.kmp.steam.NativeSteamSource,
    current: Boolean, accounts: List<com.monicapass.kmp.steam.SteamOnlineAccount>, selectedId: String?, busy: Boolean,
    failed: Boolean, reloading: Boolean, modifier: Modifier = Modifier, compact: Boolean = false) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    var authenticationMode by remember { mutableStateOf<SteamAuthenticationMode?>(null) }
    var authenticationId by remember { mutableStateOf<String?>(null) }
    var completeIdentity by remember { mutableStateOf(false) }
    val bitwarden = source is com.monicapass.kmp.steam.BitwardenNativeSteamSource
    LaunchedEffect(source, current, state.steamForeground) { authenticationMode = null; authenticationId = null }
    if (current && authenticationMode != null && authenticationId != null) SteamAuthenticationDialog(
        item = null, mode = authenticationMode!!, nowSeconds = System.currentTimeMillis() / 1000, state = state,
        nativeItemId = authenticationId, completeNativeIdentity = completeIdentity, onDismiss = { state.cancelSteamAuthentication(); authenticationMode = null; authenticationId = null })
    if (compact) {
        Surface(
            modifier.testTag("steam_native_source_card"),
            shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(16.dp),
            color = colors.surfaceContainerLow,
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(source.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(if (reloading) Res.string.pc_steam_native_checking else if (!current) Res.string.pc_steam_native_stale else if (bitwarden && source.requiresSessionReview) Res.string.pc_steam_session_source_ready
                        else if (bitwarden) Res.string.pc_steam_bitwarden_readonly else Res.string.kmp_steam_guard_read_only),
                        modifier = if (reloading) Modifier.testTag("steam_native_checking") else Modifier,
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (failed) Text(stringResource(Res.string.pc_steam_failed),
                        style = MaterialTheme.typography.bodySmall, color = colors.error)
                }
                DesktopTooltip(stringResource(Res.string.pc_steam_native_reload)) { IconButton(onClick = state::refreshSteamNativeAccounts, enabled = !busy,
                    modifier = Modifier.testTag("steam_native_reload")) {
                    if (reloading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(MonicaIcons.Action.refresh, stringResource(Res.string.pc_steam_native_reload))
                } }
            }
        }
        return
    }
    Card(
        modifier.testTag("steam_native_source_card"),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(source.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                FilledTonalButton(
                    onClick = state::refreshSteamNativeAccounts,
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("steam_native_reload"),
                ) {
                    if (reloading) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(if (reloading) Res.string.pc_steam_native_checking else Res.string.pc_steam_native_reload),
                        modifier = if (reloading) Modifier.testTag("steam_native_checking") else Modifier)
                }
            }
            Text(stringResource(if (!current) Res.string.pc_steam_native_stale else if (bitwarden) Res.string.pc_steam_bitwarden_scope else Res.string.pc_steam_native_scope),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (bitwarden && current) Text(stringResource(if (source.requiresSessionReview) Res.string.pc_steam_session_source_ready else Res.string.pc_steam_bitwarden_readonly),
                modifier = Modifier.testTag("steam_bitwarden_source_scope"), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            if (failed) Text(stringResource(Res.string.pc_steam_failed), color = colors.error)
            if (accounts.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                accounts.forEachIndexed { index, account ->
                    val isSelected = account.id == selectedId
                    Surface(
                        onClick = { state.selectSteamNetworkItem(account.id) },
                        shape = connectedRowShape(index == 0, index == accounts.lastIndex),
                        color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth().testTag("steam_native_account_${account.id.substringAfterLast(':')}"),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(account.title, style = MaterialTheme.typography.bodyMedium, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                            if (isSelected) Icon(MonicaIcons.Action.check, stringResource(Res.string.steam_selected_account_marker), tint = colors.primary)
                        }
                    }
                }
            }
            if (selectedId != null && current && !compact && (!bitwarden || source.requiresSessionReview)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    if (state.canCompleteNativeSteamIdentity(selectedId)) Button(
                        onClick = { authenticationId = selectedId; completeIdentity = true; authenticationMode = SteamAuthenticationMode.CREDENTIALS },
                        enabled = !state.steamNetworkBusy && !state.steamAuthBusy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.testTag("steam_native_complete_identity"),
                    ) { Text(stringResource(Res.string.steam_steamid_completion_login_button)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DesktopConnectedAction(ActionStripItem(MonicaIcons.Action.refresh, stringResource(Res.string.pc_steam_native_refresh_session),
                            { state.refreshSteamSession(selectedId) }, enabled = !busy && state.canRefreshNativeSteamSession(selectedId),
                            modifier = Modifier.testTag("steam_native_refresh_session")), first = true, last = false)
                        val canSignIn = !busy && state.canUpdateNativeSteamSession(selectedId)
                        DesktopConnectedAction(ActionStripItem(MonicaIcons.Action.login, stringResource(Res.string.steam_add_method_login), {
                            authenticationId = selectedId
                            completeIdentity = false
                            authenticationMode = SteamAuthenticationMode.CREDENTIALS
                        }, enabled = canSignIn, modifier = Modifier.testTag("steam_native_login")), first = false, last = false)
                        DesktopConnectedAction(ActionStripItem(MonicaIcons.Action.scan, stringResource(Res.string.steam_add_method_qr_login), {
                            authenticationId = selectedId
                            completeIdentity = false
                            authenticationMode = SteamAuthenticationMode.QR
                            state.beginSteamQrLogin(selectedId)
                        }, enabled = canSignIn), first = false, last = true)
                    }
                    }
                if (!state.canUpdateNativeSteamSession(selectedId) && !state.canCompleteNativeSteamIdentity(selectedId)) Text(stringResource(Res.string.pc_steam_native_readonly),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SteamNetworkSection(
    section: SteamSection,
    state: VaultAppState,
    sessionItems: List<com.monicapass.kmp.steam.SteamOnlineAccount>,
    selectedItemId: String?,
    onRefresh: () -> Unit,
    onOpenSessionSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var itemsToSell by remember { mutableStateOf<List<SteamInventoryItem>>(emptyList()) }
    var listingToCancel by remember { mutableStateOf<SteamMarketListing?>(null) }
    var actionReview by remember { mutableStateOf<SteamActionReview?>(null) }
    var reviewPending by remember { mutableStateOf(false) }
    val pending = state.pendingSteamAction(selectedItemId)
    LaunchedEffect(selectedItemId, state.steamForeground) { itemsToSell = emptyList(); listingToCancel = null; actionReview = null; reviewPending = false }
    actionReview?.let { review -> SteamProtectedActionDialog(state, review) { actionReview = null } }
    if (reviewPending && pending != null) AlertDialog(onDismissRequest = { reviewPending = false },
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.pc_steam_review_confirm)) },
        text = { Text(stringResource(Res.string.pc_steam_review_warning)) },
        confirmButton = { TextButton(onClick = { selectedItemId?.let(state::acknowledgeSteamReview); reviewPending = false }) { Text(stringResource(Res.string.confirm)) } },
        dismissButton = { TextButton(onClick = { reviewPending = false }) { Text(stringResource(Res.string.cancel)) } })
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (sessionItems.isEmpty()) {
            SteamNetworkInfoCard(
                title = stringResource(Res.string.steam_market_session_required),
                body = stringResource(Res.string.kmp_steam_session_required_detail),
                actionLabel = stringResource(Res.string.steam_account_rebind_action),
                onAction = onOpenSessionSetup,
            )
            return@Column
        }
        val selected = sessionItems.firstOrNull { it.id == selectedItemId }
        selected?.let { account ->
            val desktop = isDesktopUi
            val colors = MaterialTheme.colorScheme
            Card(
                Modifier.fillMaxWidth(),
                shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(Modifier.size(38.dp), shape = RoundedCornerShape(12.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                        Box(contentAlignment = Alignment.Center) { Icon(MonicaIcons.Field.security, null, modifier = Modifier.size(20.dp)) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.steam_current_confirmation_account), style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant)
                        Text(account.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Surface(shape = CircleShape, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                        Text(stringResource(Res.string.steam_status_ready), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
            }
        }
        if (pending != null) {
            Surface(shape = DesktopExpressive.pane, color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(Res.string.pc_steam_pending, pending.title), color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.SemiBold)
                    if (pending.id !in state.steamReviewReady) Text(stringResource(Res.string.pc_steam_refresh_review), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(onClick = { reviewPending = true }, enabled = !state.steamNetworkBusy && pending.id in state.steamReviewReady,
                        modifier = Modifier.testTag("steam_pending_review")) { Text(stringResource(Res.string.pc_steam_review)) }
                }
            }
        }
        if (state.steamNetworkError != null) {
            SteamNetworkInfoCard(
                title = stringResource(Res.string.kmp_steam_network_failed),
                body = stringResource(Res.string.pc_steam_failed),
                actionLabel = stringResource(Res.string.refresh),
                onAction = onRefresh,
                error = true,
            )
        }
        state.steamNetworkMessage?.let { message ->
            Text(stringResource(if (state.steamMarketSellResult?.requiresConfirmation == true) Res.string.pc_steam_sale_confirmation else Res.string.pc_steam_completed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        }
        when (section) {
            SteamSection.CONFIRMATIONS -> SteamConfirmationsContent(state, selectedItemId, onRefresh) { confirmations, accept ->
                selectedItemId?.let { id -> actionReview = SteamActionReview(id, selected?.title.orEmpty(),
                    confirmations.joinToString("\n\n") { "${it.headline}\n${it.summary}\n#${it.id}" },
                    if (accept) Res.string.steam_approve else Res.string.steam_reject, destructive = !accept) {
                        state.respondSteamConfirmations(id, confirmations, accept, it)
                    } }
            }
            SteamSection.INVENTORY -> SteamInventoryContent(
                state = state,
                selectedItemId = selectedItemId,
                onRefresh = onRefresh,
                onSell = { itemsToSell = it },
            )
            SteamSection.MARKET -> SteamMarketContent(
                state = state,
                selectedItemId = selectedItemId,
                onRefresh = onRefresh,
                onCancel = { listingToCancel = it },
                onCancelBatch = { rows -> selectedItemId?.let { id ->
                    actionReview = SteamActionReview(id, selected?.title.orEmpty(),
                        rows.joinToString("\n\n") { "${it.name}\n#${it.listingId}" }, Res.string.steam_market_cancel_listing, destructive = true) {
                        state.cancelSteamMarketListings(id, rows, it)
                    }
                } },
            )
            SteamSection.SECURITY -> SteamAccountSecurityContent(state, selectedItemId) { actionReview = it }
            SteamSection.CODE -> Unit
        }
    }
    if (itemsToSell.isNotEmpty() && selectedItemId != null) {
        val id = selectedItemId
        SteamBatchSellDialog(state, id, itemsToSell, onDismiss = { itemsToSell = emptyList() }) { entries, wallet, summary ->
            actionReview = SteamActionReview(id, sessionItems.firstOrNull { it.id == id }?.title.orEmpty(), summary,
                Res.string.steam_market_list_for_sale) { state.sellSteamInventoryItems(id, entries, wallet, it) }
            itemsToSell = emptyList()
        }
    }
    listingToCancel?.let { listing ->
        AlertDialog(
            onDismissRequest = { if (!state.steamNetworkBusy) listingToCancel = null },
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.steam_market_cancel_title)) },
            text = {
                Text(stringResource(Res.string.steam_market_cancel_message, listing.name.ifBlank { listing.marketHashName }))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (selectedItemId != null) {
                            val id = selectedItemId
                            actionReview = SteamActionReview(id, listing.name, listing.listingId, Res.string.steam_market_cancel_listing, destructive = true) {
                                state.cancelSteamMarketListing(id, listing, it)
                            }
                        }
                        listingToCancel = null
                    },
                    enabled = !state.steamNetworkBusy && pending == null && selectedItemId != null,
                ) { Text(stringResource(Res.string.steam_market_cancel_listing), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { listingToCancel = null }, enabled = !state.steamNetworkBusy) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SteamMarketContent(
    state: VaultAppState,
    selectedItemId: String?,
    onRefresh: () -> Unit,
    onCancel: (SteamMarketListing) -> Unit,
    onCancelBatch: (List<SteamMarketListing>) -> Unit,
) {
    var selected by remember(selectedItemId, state.steamForeground) { mutableStateOf(emptySet<SteamMarketListing>()) }
    val enabled = !state.steamNetworkBusy && selectedItemId != null && state.pendingSteamAction(selectedItemId) == null
    val selectedRows = state.steamMarketListings?.items.orEmpty().filter { it in selected }
    val listings = state.steamMarketListings
    if (listings == null) {
        SteamNetworkInfoCard(
            title = if (state.steamNetworkBusy && !state.steamNativeReloading) {
                stringResource(Res.string.kmp_steam_loading_market)
            } else {
                stringResource(Res.string.kmp_steam_market_not_loaded)
            },
            body = stringResource(Res.string.kmp_steam_market_hint),
            actionLabel = stringResource(Res.string.refresh),
            onAction = onRefresh,
        )
    } else if (listings.items.isEmpty()) {
        SteamNetworkInfoCard(
            title = stringResource(Res.string.steam_market_no_listings),
            body = stringResource(Res.string.kmp_steam_market_empty_detail),
            actionLabel = stringResource(Res.string.refresh),
            onAction = onRefresh,
        )
    } else {
        Text(stringResource(Res.string.kmp_steam_my_listings, listings.totalActive), style = MaterialTheme.typography.titleMedium)
        SteamSelectionBar(selectedRows.size, enabled, selected.isNotEmpty(),
            onSelectAll = { selected = listings.items.filter { it.active }.take(100).toSet() },
            onClear = { selected = emptySet() })
        if (selectedRows.isNotEmpty()) TextButton(onClick = { onCancelBatch(selectedRows.toList()); selected = emptySet() },
            enabled = enabled, modifier = Modifier.testTag("steam_market_batch_cancel")) {
            Text(stringResource(Res.string.steam_market_cancel_listing), color = MaterialTheme.colorScheme.error)
        }
        listings.items.forEach { listing -> SteamMarketListingCard(listing, enabled, listing in selectedRows,
            onSelect = { selected = if (listing in selected) selected - listing else if (selected.size < 100) selected + listing else selected },
            onCancel = { onCancel(listing) }) }
        if (listings.hasMore && selectedItemId != null) {
            OutlinedButton(onClick = { state.refreshSteamMarket(selectedItemId, listings.nextStart) }, enabled = !state.steamNetworkBusy) {
                Text(stringResource(Res.string.kmp_steam_more_listings))
            }
        }
    }
    SteamMarketQuoteContent(state)
}

@Composable
internal fun SteamMarketQuoteContent(state: VaultAppState, target: Pair<Int, String>? = null) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    state.steamMarketPrice?.takeIf { target == null || target == state.steamMarketPriceTarget }?.let { price ->
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.primaryContainer),
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.kmp_steam_market_quote), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.primary)
                Text("${stringResource(Res.string.steam_market_lowest)}: ${price.lowestPrice ?: "—"}")
                Text("${stringResource(Res.string.steam_market_median)}: ${price.medianPrice ?: "—"}")
                Text(stringResource(Res.string.kmp_steam_market_volume, price.volume ?: 0), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
    if (state.steamMarketHistory.isNotEmpty() && (target == null || target == state.steamMarketHistoryTarget)) {
        Text(stringResource(Res.string.kmp_steam_price_history, state.steamMarketHistory.size), style = MaterialTheme.typography.titleMedium)
        state.steamMarketHistory.takeLast(20).reversed().forEach { point ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(point.label, style = MaterialTheme.typography.bodySmall)
                Text("${point.price}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun SteamMarketListingCard(listing: SteamMarketListing, enabled: Boolean, selected: Boolean, onSelect: () -> Unit, onCancel: () -> Unit) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(selected, { onSelect() }, enabled = enabled && listing.active,
                    modifier = Modifier.testTag("steam_market_select_${listing.listingId}"))
                Text(listing.name.ifBlank { listing.marketHashName.ifBlank { stringResource(Res.string.kmp_steam_listing) } }, style = MaterialTheme.typography.titleSmall)
            }
            if (listing.marketHashName.isNotBlank()) Text(listing.marketHashName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(
                    Res.string.kmp_steam_listing_summary,
                    listing.sellerReceives,
                    listing.fee,
                    listing.buyerPrice,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onCancel, enabled = enabled && listing.active) {
                Icon(MonicaIcons.Action.delete, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(Res.string.steam_market_cancel_listing))
            }
        }
    }
}

@Composable
internal fun SteamNetworkInfoCard(
    title: String,
    body: String,
    actionLabel: String,
    onAction: (() -> Unit)?,
    error: Boolean = false,
) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            if (onAction != null) {
                OutlinedButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SteamGuardDetailPage(
    item: VaultSecureItem,
    nowSeconds: Long,
    state: VaultAppState,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val detailScroll = rememberScrollState()
    val data = item.authenticator ?: return
    var sensitiveVisible by remember(item.id) { mutableStateOf(false) }
    var authenticationMode by remember(item.id) { mutableStateOf<SteamAuthenticationMode?>(null) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val code = generateVaultOtp(data, nowSeconds)
    DisposableEffect(item.id) {
        onDispose { state.cancelSteamAuthentication() }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        topBar = {
            Column(Modifier.fillMaxWidth()) {
                androidx.compose.material3.TopAppBar(
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
                    ),
                    title = {
                        Text(
                            item.title,
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.back)) }
                    },
                    actions = {
                        IconButton(onClick = { state.toggleSecureItemFavorite(item.id) }) {
                            Icon(
                                if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                contentDescription = stringResource(Res.string.favorite),
                            )
                        }
                        IconButton(onClick = {
                            state.openSecondaryEditor(item.id)
                        }) { Icon(MonicaIcons.Action.edit, contentDescription = stringResource(Res.string.edit)) }
                        IconButton(onClick = onDelete) {
                            Icon(MonicaIcons.Action.delete, contentDescription = stringResource(Res.string.kmp_move_to_trash))
                        }
                    },
                )
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(detailScroll)
                .padding(horizontal = if (desktop) 24.dp else 20.dp, vertical = if (desktop) 20.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Column(
            Modifier.then(if (desktop) Modifier.widthIn(max = 840.dp) else Modifier).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = if (desktop) DesktopExpressive.identity else RoundedCornerShape(20.dp),
                color = if (desktop) colors.surfaceContainerLow else colors.primaryContainer,
            ) {
                Column(
                    Modifier.fillMaxWidth().then(if (desktop) Modifier.desktopHeroContainer(DesktopExpressive.identity) else Modifier)
                        .padding(if (desktop) 24.dp else 22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Steam Guard", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colors.primary)
                        Surface(shape = CircleShape, color = colors.secondaryContainer) {
                            Text(
                                stringResource(Res.string.steam_seconds_remaining, vaultOtpRemainingSeconds(data, nowSeconds)),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (desktop) colors.surfaceContainerLowest else colors.primaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                formatSteamCode(code),
                                style = MaterialTheme.typography.displaySmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (desktop) colors.primary else colors.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { scope.launch { clipboard.copySensitive(code) } }) {
                                Icon(MonicaIcons.Action.copy, contentDescription = stringResource(Res.string.copy_verification_code))
                            }
                        }
                    }
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SteamDetailRow(stringResource(Res.string.import_type_steam_device_id_label), data.steamDeviceId, clipboard, scope)
                    SteamDetailRow(stringResource(Res.string.kmp_steam_serial_number), data.steamSerialNumber, clipboard, scope)
                    SteamDetailRow(stringResource(Res.string.ssh_key_fingerprint), data.steamFingerprint, clipboard, scope)
                    SteamDetailRow(stringResource(Res.string.steam_id_label), data.steamId, clipboard, scope)
                    SteamDetailRow(stringResource(Res.string.account_name), data.accountName, clipboard, scope)
                    SteamDetailRow(stringResource(Res.string.steam_revocation_code_label), if (sensitiveVisible) data.steamRevocationCode else data.steamRevocationCode.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow(stringResource(Res.string.steam_key_only_secret_label), if (sensitiveVisible) data.steamSharedSecretBase64 else data.steamSharedSecretBase64.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow(stringResource(Res.string.kmp_steam_identity_secret), if (sensitiveVisible) data.steamIdentitySecret else data.steamIdentitySecret.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("Access Token", if (sensitiveVisible) data.steamAccessToken else data.steamAccessToken.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("steamLoginSecure", if (sensitiveVisible) data.steamLoginSecure else data.steamLoginSecure.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow(stringResource(Res.string.kmp_steam_session_id), if (sensitiveVisible) data.steamSessionId else data.steamSessionId.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { sensitiveVisible = !sensitiveVisible }, shapes = ButtonDefaults.shapes()) {
                    Icon(if (sensitiveVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (sensitiveVisible) Res.string.timeline_hide_sensitive_values else Res.string.timeline_show_sensitive_values,
                        ),
                    )
                }
                TextButton(onClick = { scope.launch { clipboard.copySensitive(code) } }) {
                    Icon(MonicaIcons.Action.copy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.copy_verification_code))
                }
                if (data.steamRefreshToken.isNotBlank() && state.steamAuthenticationAvailable) {
                    DesktopConnectedAction(ActionStripItem(MonicaIcons.Action.refresh, stringResource(Res.string.pc_steam_refresh_session),
                        { state.refreshSteamSession(item.id) }, enabled = !state.steamAuthBusy && !state.steamNetworkBusy,
                        modifier = Modifier.testTag("steam_session_refresh")), first = true, last = true)
                }
            }
            if (data.steamRefreshToken.isNotBlank() && state.steamAuthenticationAvailable && state.steamAuthTargetItemId == item.id && state.steamAuthError != null) {
                Text(stringResource(Res.string.pc_steam_refresh_session_failed), color = colors.error)
            }
            SteamSessionBindingCard(
                sessionReady = state.steamSession(item.id)?.hasCommunitySession == true,
                authenticationAvailable = state.steamAuthenticationAvailable,
                onCredentialLogin = {
                    state.cancelSteamAuthentication()
                    authenticationMode = SteamAuthenticationMode.CREDENTIALS
                },
                onQrLogin = {
                    state.cancelSteamAuthentication()
                    authenticationMode = SteamAuthenticationMode.QR
                    state.beginSteamQrLogin(item.id)
                },
            )
        }
        }
        if (desktop) DesktopContentScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    authenticationMode?.let { mode ->
        SteamAuthenticationDialog(
            item = item,
            mode = mode,
            nowSeconds = nowSeconds,
            state = state,
            onDismiss = {
                state.cancelSteamAuthentication()
                authenticationMode = null
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SteamSessionBindingCard(
    sessionReady: Boolean,
    authenticationAvailable: Boolean,
    onCredentialLogin: () -> Unit,
    onQrLogin: () -> Unit,
) {
    val desktop = isDesktopUi
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(Res.string.steam_login_approval_label),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(
                    if (sessionReady) Res.string.kmp_steam_session_ready else Res.string.kmp_steam_session_missing,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.kmp_steam_session_binding_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (authenticationAvailable) {
                Button(onClick = onCredentialLogin, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                    Icon(MonicaIcons.Navigation.steam, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.steam_add_method_login))
                }
                FilledTonalButton(onClick = onQrLogin, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                    Icon(MonicaIcons.Action.scan, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.steam_add_method_qr_login))
                }
            } else {
                Text(
                    text = stringResource(Res.string.kmp_steam_authentication_unavailable),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
internal fun SteamAuthenticationDialog(
    item: VaultSecureItem?,
    mode: SteamAuthenticationMode,
    nowSeconds: Long,
    state: VaultAppState,
    onDismiss: () -> Unit,
    nativeItemId: String? = null,
    completeNativeIdentity: Boolean = false,
) {
    val data = item?.authenticator
    val isNew = item == null && nativeItemId == null
    val itemKey = nativeItemId ?: item?.id ?: "new-steam-account"
    var accountName by remember(itemKey) { mutableStateOf(data?.accountName ?: state.steamOnlineAccounts.firstOrNull { it.id == nativeItemId }?.accountName.orEmpty()) }
    var password by remember(itemKey) { mutableStateOf("") }
    var challengeCode by remember(itemKey) { mutableStateOf("") }
    var remark by remember(itemKey) { mutableStateOf("") }
    var showPasswordPicker by remember(itemKey) { mutableStateOf(false) }
    var remoteReviewShown by remember(itemKey) { mutableStateOf(false) }
    val active = state.isUnlocked && state.steamForeground
    LaunchedEffect(active) { if (!active) onDismiss() }
    if (!active) return
    val targetMatches = state.steamAuthTargetItemId == itemKey
    if (state.steamNativeSessionReview != null || state.steamNativeSessionWritePending) {
        LaunchedEffect(Unit) { remoteReviewShown = true; password = ""; challengeCode = ""; showPasswordPicker = false }
        return
    }
    if (remoteReviewShown && !targetMatches) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val credentialChallenge = state.steamCredentialChallenge.takeIf { targetMatches }
    val qrChallenge = state.steamQrChallenge.takeIf { targetMatches }
    val codeChallenge = credentialChallenge?.challenges?.firstOrNull(SteamLoginChallenge::requiresCode)
    val supportsPolling = credentialChallenge?.challenges?.any(SteamLoginChallenge::supportsPolling) == true
    val defaultChallengeMessage = stringResource(Res.string.steam_login_code_or_approve_message)
    val challengeMessage = credentialChallenge?.challenges
        ?.map(SteamLoginChallenge::associatedMessage)
        ?.filter(String::isNotBlank)
        ?.distinct()
        ?.joinToString("\n")
        .orEmpty()
        .ifBlank { defaultChallengeMessage }
    val identityReview = state.steamNativeIdentityReview.takeIf { targetMatches && completeNativeIdentity }
    if (identityReview != null) {
        LaunchedEffect(identityReview) { password = ""; challengeCode = ""; showPasswordPicker = false }
        NativeSteamIdentityReviewDialog(state, identityReview, onDismiss)
        return
    }
    val authenticationSucceeded = targetMatches && state.steamAuthMessage != null
    val authenticationIssue = state.steamAuthIssue.takeIf { targetMatches }
    val authenticationError = state.steamAuthError.takeIf { targetMatches }

    LaunchedEffect(credentialChallenge?.pendingSessionId) {
        if (credentialChallenge != null) {
            password = ""
            challengeCode = ""
        }
    }
    LaunchedEffect(authenticationSucceeded) {
        if (authenticationSucceeded) {
            password = ""
            challengeCode = ""
        }
    }
    LaunchedEffect(
        mode,
        state.steamAuthTargetItemId,
        credentialChallenge?.pendingSessionId,
        authenticationError,
        authenticationIssue,
    ) {
        val pendingSessionId = credentialChallenge?.pendingSessionId
        if (
            mode != SteamAuthenticationMode.CREDENTIALS ||
            pendingSessionId == null ||
            !supportsPolling ||
            authenticationError != null ||
            authenticationIssue != null
        ) return@LaunchedEffect
        repeat(40) {
            delay(3_000L)
            if (
                state.steamAuthTargetItemId != itemKey ||
                state.steamCredentialChallenge?.pendingSessionId != pendingSessionId ||
                state.steamAuthMessage != null ||
                state.steamAuthError != null ||
                state.steamAuthIssue != null
            ) return@LaunchedEffect
            state.pollSteamCredentialLogin()
            while (state.steamAuthBusy && state.steamAuthTargetItemId == itemKey) delay(100L)
        }
        if (
            state.steamAuthTargetItemId == itemKey &&
            state.steamCredentialChallenge?.pendingSessionId == pendingSessionId
        ) state.timeoutSteamAuthentication()
    }
    LaunchedEffect(
        mode,
        state.steamAuthTargetItemId,
        qrChallenge?.pendingSessionId,
        authenticationError,
        authenticationIssue,
    ) {
        val pendingSessionId = qrChallenge?.pendingSessionId
        if (
            mode != SteamAuthenticationMode.QR ||
            pendingSessionId == null ||
            authenticationError != null ||
            authenticationIssue != null
        ) return@LaunchedEffect
        repeat(60) {
            delay(2_000L)
            if (
                state.steamAuthTargetItemId != itemKey ||
                state.steamQrChallenge?.pendingSessionId != pendingSessionId ||
                state.steamAuthMessage != null ||
                state.steamAuthError != null ||
                state.steamAuthIssue != null
            ) return@LaunchedEffect
            state.pollSteamQrLogin()
            while (state.steamAuthBusy && state.steamAuthTargetItemId == itemKey) delay(100L)
        }
        if (
            state.steamAuthTargetItemId == itemKey &&
            state.steamQrChallenge?.pendingSessionId == pendingSessionId
        ) state.timeoutSteamAuthentication()
    }

    AlertDialog(
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    when {
                        credentialChallenge != null -> Res.string.steam_verification_required
                        completeNativeIdentity -> Res.string.steam_steamid_completion_login_title
                        mode == SteamAuthenticationMode.QR -> Res.string.steam_qr_login_import_title
                        isNew -> Res.string.steam_login_title
                        else -> Res.string.steam_account_rebind_login_title
                    },
                ),
            )
        },
        text = {
            SteamDialogBody(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (authenticationSucceeded) {
                    Icon(
                        MonicaIcons.Action.check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = stringResource(if (completeNativeIdentity && state.steamSession(itemKey)?.identitySecret.isNullOrBlank()) Res.string.steam_steamid_completion_code_only_done else if (completeNativeIdentity) Res.string.steam_steamid_completion_done else Res.string.steam_account_rebind_done),
                        modifier = Modifier.testTag("steam_authentication_success"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val issueText = when (authenticationIssue) {
                        SteamAuthenticationIssue.ACCOUNT_MISMATCH -> stringResource(Res.string.kmp_steam_account_mismatch)
                        SteamAuthenticationIssue.TIMEOUT -> stringResource(Res.string.steam_login_approval_timeout)
                        null -> authenticationError?.let { stringResource(Res.string.pc_steam_failed) }
                    }
                    if (!issueText.isNullOrBlank()) {
                        Text(issueText, color = MaterialTheme.colorScheme.error)
                    }
                    when (mode) {
                        SteamAuthenticationMode.CREDENTIALS -> {
                            if (credentialChallenge == null) {
                                if (completeNativeIdentity) Text(stringResource(Res.string.steam_steamid_completion_login_message),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                else if (item != null) Text(stringResource(Res.string.kmp_steam_session_binding_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = { showPasswordPicker = true }, enabled = !state.steamAuthBusy,
                                    modifier = Modifier.fillMaxWidth().testTag("steam_login_choose_password")) {
                                    Icon(MonicaIcons.Navigation.passkey, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(Res.string.autofill_select_password))
                                }
                                OutlinedTextField(
                                    value = accountName,
                                    onValueChange = { accountName = it },
                                    label = { Text(stringResource(Res.string.steam_login_account_label)) },
                                    enabled = !state.steamAuthBusy,
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("steam_login_account"),
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text(stringResource(Res.string.steam_login_password_label)) },
                                    visualTransformation = PasswordVisualTransformation(),
                                    enabled = !state.steamAuthBusy,
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("steam_login_password"),
                                )
                                if (isNew) OutlinedTextField(
                                    value = remark, onValueChange = { remark = it.take(1024) },
                                    label = { Text(stringResource(Res.string.steam_remark_optional_label)) },
                                    enabled = !state.steamAuthBusy, singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("steam_login_remark"),
                                )
                            } else {
                                if (supportsPolling) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        Text(
                                            text = stringResource(Res.string.steam_login_waiting_approval),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Text(
                                    text = challengeMessage,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (codeChallenge != null) {
                                    OutlinedTextField(
                                        value = challengeCode,
                                        onValueChange = { challengeCode = it },
                                        label = { Text(stringResource(Res.string.steam_code_label)) },
                                        enabled = !state.steamAuthBusy,
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth().testTag("steam_login_code"),
                                    )
                                    if (codeChallenge.confirmationType == SteamLoginChallenge.DEVICE_CODE && data != null) {
                                        OutlinedButton(
                                            onClick = { challengeCode = generateVaultOtp(data, nowSeconds) },
                                            enabled = !state.steamAuthBusy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(MonicaIcons.Action.generate, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(Res.string.steam_use_monica_code))
                                        }
                                    }
                                }
                            }
                        }
                        SteamAuthenticationMode.QR -> {
                            Text(
                                text = stringResource(if (isNew) Res.string.steam_qr_login_import_waiting else Res.string.kmp_steam_qr_binding_description),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (qrChallenge != null) {
                                SteamQrLoginCodeImage(qrChallenge.challengeUrl)
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = stringResource(Res.string.steam_qr_login_import_waiting),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else if (state.steamAuthBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                Text(
                                    text = stringResource(Res.string.steam_qr_login_import_starting),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (state.steamAuthBusy && credentialChallenge == null && mode == SteamAuthenticationMode.CREDENTIALS) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
            }
        },
        confirmButton = {
            when {
                authenticationSucceeded -> TextButton(onClick = onDismiss,
                    modifier = Modifier.testTag("steam_authentication_done")) { Text(stringResource(Res.string.ok)) }
                mode == SteamAuthenticationMode.CREDENTIALS && credentialChallenge == null -> {
                    TextButton(
                        onClick = {
                            val submittedPassword = password
                            if (completeNativeIdentity) state.beginNativeSteamIdentityLogin(itemKey, accountName, submittedPassword)
                            else if (isNew) state.beginSteamNewAccountLogin(accountName, submittedPassword, remark = remark)
                            else state.beginSteamCredentialLogin(itemKey, accountName, submittedPassword)
                            password = ""
                        },
                        enabled = accountName.isNotBlank() && password.isNotBlank() && !state.steamAuthBusy,
                        modifier = Modifier.testTag("steam_login_submit"),
                    ) { Text(stringResource(Res.string.steam_login_button)) }
                }
                mode == SteamAuthenticationMode.CREDENTIALS && codeChallenge != null -> {
                    TextButton(
                        onClick = {
                            state.submitSteamCredentialCode(challengeCode, codeChallenge.confirmationType)
                            challengeCode = ""
                        },
                        enabled = challengeCode.isNotBlank() && !state.steamAuthBusy,
                    ) { Text(stringResource(Res.string.steam_submit_code_button)) }
                }
                mode == SteamAuthenticationMode.CREDENTIALS && supportsPolling -> {
                    TextButton(
                        onClick = state::pollSteamCredentialLogin,
                        enabled = !state.steamAuthBusy,
                    ) { Text(stringResource(Res.string.attachment_retry)) }
                }
                mode == SteamAuthenticationMode.QR -> {
                    TextButton(
                        onClick = { if (isNew) state.beginSteamNewAccountLogin("", "", qr = true) else state.beginSteamQrLogin(itemKey) },
                        enabled = !state.steamAuthBusy,
                    ) { Text(stringResource(Res.string.steam_qr_login_import_refresh)) }
                }
                else -> Unit
            }
        },
        dismissButton = {
            if (!authenticationSucceeded) {
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("steam_authentication_cancel")) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        },
    )
    if (showPasswordPicker && credentialChallenge == null && !state.steamAuthBusy) {
        SteamLoginPasswordPicker(state, onSelect = { entry ->
            accountName = entry.username.trim()
            password = entry.password
            showPasswordPicker = false
        }, onDismiss = { showPasswordPicker = false })
    }
}

@Composable
private fun SteamQrLoginCodeImage(challengeUrl: String) {
    val bitmap = remember(challengeUrl) {
        if (challengeUrl.isBlank()) {
            null
        } else {
            runCatching {
                val bytes = renderQrCodePng(challengeUrl, 768)
                try {
                    decodeImageBitmap(bytes)
                } finally {
                    bytes.fill(0)
                }
            }.getOrNull()
        }
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        contentColor = Color.Black,
        tonalElevation = 0.dp,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = stringResource(Res.string.steam_qr_login_import_image_description),
                modifier = Modifier.size(220.dp).padding(14.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Box(
                modifier = Modifier.size(220.dp).padding(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(Res.string.steam_qr_login_import_failed), color = Color.Black)
            }
        }
    }
}

internal fun formatSteamCode(code: String): String = if (code.length == 5) {
    "${code.take(2)} ${code.drop(2)}"
} else code

@Composable
private fun SteamDetailRow(
    label: String,
    value: String,
    clipboard: com.monicapass.kmp.platform.SensitiveClipboard,
    scope: kotlinx.coroutines.CoroutineScope,
    allowCopy: Boolean = true,
) {
    if (value.isBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, maxLines = 2)
        }
        if (allowCopy) {
            IconButton(onClick = { scope.launch { clipboard.copySensitive(value) } }) {
                Icon(MonicaIcons.Action.copy, contentDescription = stringResource(Res.string.copy))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SteamDeleteDialog(item: VaultSecureItem, state: VaultAppState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.steam_delete_account_title), fontWeight = FontWeight.SemiBold) },
        text = { Text(stringResource(Res.string.kmp_steam_delete_warning, item.title)) },
        confirmButton = {
            Button(
                onClick = { state.deleteSecureItem(item.id); onDismiss() },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) {
                Text(stringResource(Res.string.delete))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
