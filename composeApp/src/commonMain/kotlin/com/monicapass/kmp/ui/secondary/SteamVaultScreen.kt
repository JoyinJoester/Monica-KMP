package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
}

private enum class SteamAuthenticationMode { CREDENTIALS, QR }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SteamVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    var nowSeconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    var selectedId by remember { mutableStateOf<String?>(null) }
    var selectedSection by remember { mutableStateOf(SteamSection.CODE) }
    var itemToDelete by remember { mutableStateOf<VaultSecureItem?>(null) }
    var showAddMethodDialog by remember { mutableStateOf(false) }
    var showTopActionsMenu by remember { mutableStateOf(false) }
    var showStorageSourceMenu by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            nowSeconds = System.currentTimeMillis() / 1_000
            delay(1_000)
        }
    }
    val items = state.visibleSecureItems(VaultSecureItemType.AUTHENTICATOR)
        .filter { it.authenticator?.otpType == VaultOtpType.STEAM }
    val sessionItems = items.filter { item -> state.steamSession(item.id)?.hasCommunitySession == true }
    val networkItemId = state.steamNetworkItemId?.takeIf { id -> sessionItems.any { it.id == id } }
        ?: sessionItems.firstOrNull()?.id
    LaunchedEffect(networkItemId) {
        if (networkItemId != state.steamNetworkItemId) state.selectSteamNetworkItem(networkItemId)
    }
    val refreshNetwork = {
        if (networkItemId != null) {
            val itemId = networkItemId
            when (selectedSection) {
                SteamSection.CONFIRMATIONS -> state.refreshSteamConfirmations(itemId!!)
                SteamSection.INVENTORY -> state.refreshSteamInventory(itemId!!)
                SteamSection.MARKET -> state.refreshSteamMarket(itemId!!)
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
    Scaffold(
        modifier = modifier,
        topBar = {
            SecondaryExpressiveTopBar(
                state = state,
                title = "Steam",
                searchHint = when (selectedSection) {
                    SteamSection.CODE -> stringResource(Res.string.steam_search_tokens_hint)
                    SteamSection.CONFIRMATIONS -> stringResource(Res.string.steam_search_confirmations_hint)
                    SteamSection.INVENTORY -> stringResource(Res.string.steam_search_inventory_hint)
                    SteamSection.MARKET -> stringResource(Res.string.steam_search_market_hint)
                },
                actions = {
                    if (selectedSection != SteamSection.CODE) {
                        IconButton(
                            onClick = refreshNetwork,
                            enabled = networkItemId != null && !state.steamNetworkBusy,
                        ) {
                            if (state.steamNetworkBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(MonicaIcons.Action.refresh, contentDescription = stringResource(Res.string.refresh))
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { showStorageSourceMenu = true }) {
                            Icon(MonicaIcons.Action.folder, contentDescription = stringResource(Res.string.kmp_steam_storage_source))
                        }
                        DropdownMenu(
                            expanded = showStorageSourceMenu,
                            onDismissRequest = { showStorageSourceMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.kmp_steam_local_storage)) },
                                leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
                                trailingIcon = {
                                    Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.steam_selected_account_marker))
                                },
                                onClick = { showStorageSourceMenu = false },
                            )
                            if (selectedSection != SteamSection.CODE) {
                                sessionItems.forEach { account ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(account.title)
                                                Text(
                                                    account.authenticator?.accountName.orEmpty().ifBlank { stringResource(Res.string.steam_code_label) },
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
                                    )
                                }
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { showTopActionsMenu = true }) {
                            Icon(MonicaIcons.Action.more, contentDescription = stringResource(Res.string.field_action_more))
                        }
                        DropdownMenu(
                            expanded = showTopActionsMenu,
                            onDismissRequest = { showTopActionsMenu = false },
                        ) {
                            SteamSection.entries.forEach { section ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(section.label)) },
                                    leadingIcon = {
                                        Icon(
                                            when (section) {
                                                SteamSection.CODE -> MonicaIcons.Action.generate
                                                SteamSection.CONFIRMATIONS -> MonicaIcons.Field.security
                                                SteamSection.INVENTORY -> MonicaIcons.Navigation.wallet
                                                SteamSection.MARKET -> MonicaIcons.Navigation.dashboard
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
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.steam_add_account_button)) },
                                leadingIcon = { Icon(MonicaIcons.Action.add, contentDescription = null) },
                                onClick = {
                                    showTopActionsMenu = false
                                    showAddMethodDialog = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selectedSection != SteamSection.CODE) {
                item("network") {
                    SteamNetworkSection(
                        section = selectedSection,
                        state = state,
                        sessionItems = sessionItems,
                        selectedItemId = networkItemId,
                        onRefresh = refreshNetwork,
                        onOpenSessionSetup = {
                            val firstItem = items.firstOrNull()
                            if (firstItem == null) showAddMethodDialog = true else selectedId = firstItem.id
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                if (items.isEmpty()) item("empty") { SecondaryEmptyState(stringResource(Res.string.steam_empty_title)) }
                items(items, key = VaultSecureItem::id) { item ->
                val data = item.authenticator ?: return@items
                val code = generateVaultOtp(data, nowSeconds)
                Card(
                    modifier = Modifier.fillMaxWidth().combinedClickable(
                        onClick = { selectedId = item.id },
                        onLongClick = { scope.launch { clipboard.copySensitive(code) } },
                    ),
                    shape = MaterialTheme.shapes.medium,
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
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
    }

    itemToDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text(stringResource(Res.string.steam_delete_account_title)) },
            text = { Text(stringResource(Res.string.kmp_steam_delete_warning, item.title)) },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItem(item.id)
                    itemToDelete = null
                }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { itemToDelete = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    if (showAddMethodDialog) {
        AlertDialog(
            onDismissRequest = { if (!state.exchangeBusy) showAddMethodDialog = false },
            icon = { Icon(MonicaIcons.Navigation.steam, contentDescription = null) },
            title = { Text(stringResource(Res.string.steam_add_account_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.kmp_steam_add_account_description))
                    Button(
                        onClick = {
                            showAddMethodDialog = false
                            state.importSteamMaFile()
                        },
                        enabled = !state.exchangeBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(MonicaIcons.Action.importFile, contentDescription = null)
                        Text(stringResource(Res.string.steam_add_method_mafile))
                    }
                    OutlinedButton(
                        onClick = {
                            showAddMethodDialog = false
                            state.openSecondaryEditor(null)
                        },
                        enabled = !state.exchangeBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(MonicaIcons.Action.edit, contentDescription = null)
                        Text(stringResource(Res.string.kmp_steam_manual_add))
                    }
                    if (state.exchangeBusy) CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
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
    if (exchangeResult != null) {
        AlertDialog(
            onDismissRequest = state::clearExchangeResult,
            title = {
                Text(stringResource(if (state.exchangeError == null) Res.string.import_data_success else Res.string.steam_import_failed))
            },
            text = { Text(exchangeResult) },
            confirmButton = { TextButton(onClick = state::clearExchangeResult) { Text(stringResource(Res.string.ok)) } },
        )
    }
}

@Composable
private fun SteamNetworkSection(
    section: SteamSection,
    state: VaultAppState,
    sessionItems: List<VaultSecureItem>,
    selectedItemId: String?,
    onRefresh: () -> Unit,
    onOpenSessionSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var itemToSell by remember { mutableStateOf<SteamInventoryItem?>(null) }
    var listingToCancel by remember { mutableStateOf<SteamMarketListing?>(null) }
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
        if (state.steamNetworkError != null) {
            SteamNetworkInfoCard(
                title = stringResource(Res.string.kmp_steam_network_failed),
                body = state.steamNetworkError.orEmpty(),
                actionLabel = stringResource(Res.string.attachment_retry),
                onAction = onRefresh,
                error = true,
            )
        }
        state.steamNetworkMessage?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        }
        when (section) {
            SteamSection.CONFIRMATIONS -> SteamConfirmationsContent(state, selectedItemId, onRefresh)
            SteamSection.INVENTORY -> SteamInventoryContent(
                state = state,
                selectedItemId = selectedItemId,
                onRefresh = onRefresh,
                onSell = { itemToSell = it },
            )
            SteamSection.MARKET -> SteamMarketContent(
                state = state,
                selectedItemId = selectedItemId,
                onRefresh = onRefresh,
                onCancel = { listingToCancel = it },
            )
            SteamSection.CODE -> Unit
        }
    }
    itemToSell?.let { item ->
        var priceText by remember(item.assetId) { mutableStateOf("") }
        val price = priceText.toIntOrNull()
        AlertDialog(
            onDismissRequest = { if (!state.steamNetworkBusy) itemToSell = null },
            title = { Text(stringResource(Res.string.steam_market_list_for_sale)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(item.name.ifBlank { item.marketHashName.ifBlank { stringResource(Res.string.kmp_steam_item) } })
                    Text(
                        stringResource(Res.string.kmp_steam_sell_price_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it.filter(Char::isDigit).take(9) },
                        label = { Text(stringResource(Res.string.steam_market_you_receive)) },
                        singleLine = true,
                        isError = priceText.isNotBlank() && (price == null || price <= 0),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (price != null && price > 0 && selectedItemId != null) {
                            state.sellSteamInventoryItem(selectedItemId, item, price)
                            itemToSell = null
                        }
                    },
                    enabled = !state.steamNetworkBusy && price != null && price > 0 && selectedItemId != null,
                ) { Text(stringResource(Res.string.steam_market_list_for_sale)) }
            },
            dismissButton = {
                TextButton(onClick = { itemToSell = null }, enabled = !state.steamNetworkBusy) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
    listingToCancel?.let { listing ->
        AlertDialog(
            onDismissRequest = { if (!state.steamNetworkBusy) listingToCancel = null },
            title = { Text(stringResource(Res.string.steam_market_cancel_title)) },
            text = {
                Text(stringResource(Res.string.steam_market_cancel_message, listing.name.ifBlank { listing.marketHashName }))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (selectedItemId != null) state.cancelSteamMarketListing(selectedItemId, listing)
                        listingToCancel = null
                    },
                    enabled = !state.steamNetworkBusy && selectedItemId != null,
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
private fun SteamConfirmationsContent(
    state: VaultAppState,
    selectedItemId: String?,
    onRefresh: () -> Unit,
) {
    val query = state.searchQuery.trim()
    val confirmations = state.steamConfirmations.filter { confirmation ->
        query.isBlank() || listOf(confirmation.headline, confirmation.summary, confirmation.type)
            .any { it.contains(query, ignoreCase = true) }
    }
    if (confirmations.isEmpty()) {
        SteamNetworkInfoCard(
            title = if (state.steamNetworkBusy) {
                stringResource(Res.string.kmp_steam_loading_confirmations)
            } else {
                stringResource(Res.string.steam_no_confirmations)
            },
            body = if (state.steamNetworkBusy) {
                stringResource(Res.string.kmp_steam_loading_confirmations_detail)
            } else {
                stringResource(Res.string.kmp_steam_refresh_confirmations_hint)
            },
            actionLabel = stringResource(Res.string.refresh),
            onAction = onRefresh,
        )
        return
    }
    confirmations.forEach { confirmation ->
        SteamConfirmationCard(
            confirmation = confirmation,
            enabled = !state.steamNetworkBusy && selectedItemId != null,
            onRespond = { accept ->
                selectedItemId?.let { state.respondSteamConfirmation(it, confirmation, accept) }
            },
        )
    }
}

@Composable
private fun SteamConfirmationCard(
    confirmation: SteamConfirmation,
    enabled: Boolean,
    onRespond: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(MonicaIcons.Field.security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        confirmation.headline.ifBlank { stringResource(Res.string.steam_confirmation_action_title) },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        confirmation.type.ifBlank { stringResource(Res.string.steam_confirmations_label) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (confirmation.creationTime > 0L) {
                    Text(
                        formatEpochDate(confirmation.creationTime * 1_000L),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (confirmation.summary.isNotBlank()) {
                Text(confirmation.summary, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onRespond(true) }, enabled = enabled) {
                    Icon(MonicaIcons.Action.check, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.steam_approve))
                }
                OutlinedButton(onClick = { onRespond(false) }, enabled = enabled) {
                    Icon(MonicaIcons.Action.clear, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.steam_reject))
                }
            }
        }
    }
}

@Composable
private fun SteamInventoryContent(
    state: VaultAppState,
    selectedItemId: String?,
    onRefresh: () -> Unit,
    onSell: (SteamInventoryItem) -> Unit,
) {
    val overview = state.steamInventoryOverview
    if (overview == null) {
        SteamNetworkInfoCard(
            title = if (state.steamNetworkBusy) {
                stringResource(Res.string.kmp_steam_loading_inventory)
            } else {
                stringResource(Res.string.kmp_steam_inventory_not_loaded)
            },
            body = stringResource(Res.string.kmp_steam_inventory_overview_hint),
            actionLabel = stringResource(Res.string.refresh),
            onAction = onRefresh,
        )
        return
    }
    if (overview.games.isEmpty()) {
        SteamNetworkInfoCard(
            title = stringResource(Res.string.steam_inventory_empty),
            body = stringResource(Res.string.kmp_steam_inventory_empty_detail),
            actionLabel = stringResource(Res.string.refresh),
            onAction = onRefresh,
        )
    } else {
        Text(stringResource(Res.string.kmp_steam_inventory_contexts), style = MaterialTheme.typography.titleMedium)
        overview.games.forEach { game ->
            SteamInventoryGameCard(
                game = game,
                enabled = !state.steamNetworkBusy && selectedItemId != null,
                onOpen = {
                    selectedItemId?.let { state.loadSteamInventory(it, game.appId, game.contextId) }
                },
            )
        }
    }
    state.steamInventoryPage?.let { page ->
        Text(
            stringResource(
                Res.string.kmp_steam_inventory_items_count,
                page.items.size,
                page.totalCount.takeIf { it > 0 }?.let { "/$it" }.orEmpty(),
            ),
            style = MaterialTheme.typography.titleMedium,
        )
        if (page.items.isEmpty()) {
            Text(stringResource(Res.string.steam_inventory_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            page.items.forEach { item ->
                SteamInventoryItemCard(
                    item = item,
                    enabled = !state.steamNetworkBusy,
                    onQuote = { state.loadSteamMarketPrice(item.appId, item.marketHashName) },
                    onHistory = {
                        selectedItemId?.let { state.loadSteamMarketHistory(it, item.appId, item.marketHashName) }
                    },
                    onSell = { onSell(item) },
                )
            }
        }
        if (page.hasMore && page.lastAssetId != null && page.items.firstOrNull() != null) {
            val first = page.items.first()
            OutlinedButton(
                onClick = { selectedItemId?.let { state.loadSteamInventory(it, first.appId, first.contextId, page.lastAssetId) } },
                enabled = !state.steamNetworkBusy && selectedItemId != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(Res.string.kmp_steam_load_more_inventory)) }
        }
    }
    SteamMarketQuoteContent(state)
}

@Composable
private fun SteamInventoryGameCard(
    game: SteamInventoryGame,
    enabled: Boolean,
    onOpen: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(MonicaIcons.Navigation.steam, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(game.name.ifBlank { "App ${game.appId}" }, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(
                        Res.string.kmp_steam_inventory_context_count,
                        game.contextName.ifBlank { stringResource(Res.string.steam_section_inventory) },
                        game.itemCount,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onOpen, enabled = enabled) { Text(stringResource(Res.string.attachment_open)) }
        }
    }
}

@Composable
private fun SteamInventoryItemCard(
    item: SteamInventoryItem,
    enabled: Boolean,
    onQuote: () -> Unit,
    onHistory: () -> Unit,
    onSell: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.name.ifBlank { item.marketHashName.ifBlank { stringResource(Res.string.kmp_steam_item) } }, style = MaterialTheme.typography.titleSmall)
            if (item.marketHashName.isNotBlank()) {
                Text(item.marketHashName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                stringResource(
                    Res.string.kmp_steam_inventory_item_status,
                    item.amount,
                    if (item.marketable) stringResource(Res.string.kmp_steam_marketable) else stringResource(Res.string.steam_inventory_not_marketable),
                    if (item.tradable) stringResource(Res.string.kmp_steam_tradable) else "",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.marketable && item.marketHashName.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onQuote, enabled = enabled) { Text(stringResource(Res.string.kmp_steam_view_quote)) }
                    TextButton(onClick = onHistory, enabled = enabled) {
                        Icon(MonicaIcons.Action.history, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(Res.string.history))
                    }
                    if (item.tradable) {
                        TextButton(onClick = onSell, enabled = enabled) { Text(stringResource(Res.string.steam_market_list_for_sale)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SteamMarketContent(
    state: VaultAppState,
    selectedItemId: String?,
    onRefresh: () -> Unit,
    onCancel: (SteamMarketListing) -> Unit,
) {
    val listings = state.steamMarketListings
    if (listings == null) {
        SteamNetworkInfoCard(
            title = if (state.steamNetworkBusy) {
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
        listings.items.forEach { listing -> SteamMarketListingCard(listing, onCancel = { onCancel(listing) }) }
        if (listings.hasMore && selectedItemId != null) {
            Text(stringResource(Res.string.kmp_steam_more_listings), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    SteamMarketQuoteContent(state)
}

@Composable
private fun SteamMarketQuoteContent(state: VaultAppState) {
    state.steamMarketPrice?.let { price ->
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.kmp_steam_market_quote), style = MaterialTheme.typography.titleMedium)
                Text("${stringResource(Res.string.steam_market_lowest)}: ${price.lowestPrice ?: "—"}")
                Text("${stringResource(Res.string.steam_market_median)}: ${price.medianPrice ?: "—"}")
                Text(stringResource(Res.string.kmp_steam_market_volume, price.volume ?: 0), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (state.steamMarketHistory.isNotEmpty()) {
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
private fun SteamMarketListingCard(listing: SteamMarketListing, onCancel: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(listing.name.ifBlank { listing.marketHashName.ifBlank { stringResource(Res.string.kmp_steam_listing) } }, style = MaterialTheme.typography.titleSmall)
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
            TextButton(onClick = onCancel) {
                Icon(MonicaIcons.Action.delete, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(Res.string.steam_market_cancel_listing))
            }
        }
    }
}

@Composable
private fun SteamNetworkInfoCard(
    title: String,
    body: String,
    actionLabel: String,
    onAction: (() -> Unit)?,
    error: Boolean = false,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SteamGuardDetailPage(
    item: VaultSecureItem,
    nowSeconds: Long,
    state: VaultAppState,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text(item.title, maxLines = 1) },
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
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Steam Guard", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(Modifier.fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(formatSteamCode(code), style = MaterialTheme.typography.displaySmall, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold)
                        Text(
                            stringResource(Res.string.steam_seconds_remaining, vaultOtpRemainingSeconds(data, nowSeconds)),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    IconButton(onClick = { scope.launch { clipboard.copySensitive(code) } }) {
                        Icon(MonicaIcons.Action.copy, contentDescription = stringResource(Res.string.copy_verification_code))
                    }
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { sensitiveVisible = !sensitiveVisible }) {
                    Icon(if (sensitiveVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = null)
                    Text(
                        stringResource(
                            if (sensitiveVisible) Res.string.timeline_hide_sensitive_values else Res.string.timeline_show_sensitive_values,
                        ),
                    )
                }
                OutlinedButton(onClick = { scope.launch { clipboard.copySensitive(code) } }) {
                    Icon(MonicaIcons.Action.copy, contentDescription = null)
                    Text(stringResource(Res.string.copy_verification_code))
                }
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

@Composable
private fun SteamSessionBindingCard(
    sessionReady: Boolean,
    authenticationAvailable: Boolean,
    onCredentialLogin: () -> Unit,
    onQrLogin: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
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
                Button(onClick = onCredentialLogin, modifier = Modifier.fillMaxWidth()) {
                    Icon(MonicaIcons.Navigation.steam, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.steam_add_method_login))
                }
                OutlinedButton(onClick = onQrLogin, modifier = Modifier.fillMaxWidth()) {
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
private fun SteamAuthenticationDialog(
    item: VaultSecureItem,
    mode: SteamAuthenticationMode,
    nowSeconds: Long,
    state: VaultAppState,
    onDismiss: () -> Unit,
) {
    val data = item.authenticator ?: return
    var accountName by remember(item.id) { mutableStateOf(data.accountName) }
    var password by remember(item.id) { mutableStateOf("") }
    var challengeCode by remember(item.id) { mutableStateOf("") }
    val targetMatches = state.steamAuthTargetItemId == item.id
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
                state.steamAuthTargetItemId != item.id ||
                state.steamCredentialChallenge?.pendingSessionId != pendingSessionId ||
                state.steamAuthMessage != null ||
                state.steamAuthError != null ||
                state.steamAuthIssue != null
            ) return@LaunchedEffect
            state.pollSteamCredentialLogin()
            while (state.steamAuthBusy && state.steamAuthTargetItemId == item.id) delay(100L)
        }
        if (
            state.steamAuthTargetItemId == item.id &&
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
                state.steamAuthTargetItemId != item.id ||
                state.steamQrChallenge?.pendingSessionId != pendingSessionId ||
                state.steamAuthMessage != null ||
                state.steamAuthError != null ||
                state.steamAuthIssue != null
            ) return@LaunchedEffect
            state.pollSteamQrLogin()
            while (state.steamAuthBusy && state.steamAuthTargetItemId == item.id) delay(100L)
        }
        if (
            state.steamAuthTargetItemId == item.id &&
            state.steamQrChallenge?.pendingSessionId == pendingSessionId
        ) state.timeoutSteamAuthentication()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    when {
                        credentialChallenge != null -> Res.string.steam_verification_required
                        mode == SteamAuthenticationMode.QR -> Res.string.steam_qr_login_import_title
                        else -> Res.string.steam_account_rebind_login_title
                    },
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (authenticationSucceeded) {
                    Icon(
                        MonicaIcons.Action.check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = stringResource(Res.string.steam_account_rebind_done),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val issueText = when (authenticationIssue) {
                        SteamAuthenticationIssue.ACCOUNT_MISMATCH -> stringResource(Res.string.kmp_steam_account_mismatch)
                        SteamAuthenticationIssue.TIMEOUT -> stringResource(Res.string.steam_login_approval_timeout)
                        null -> authenticationError
                    }
                    if (!issueText.isNullOrBlank()) {
                        Text(issueText, color = MaterialTheme.colorScheme.error)
                    }
                    when (mode) {
                        SteamAuthenticationMode.CREDENTIALS -> {
                            if (credentialChallenge == null) {
                                Text(
                                    text = stringResource(Res.string.kmp_steam_session_binding_description),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedTextField(
                                    value = accountName,
                                    onValueChange = { accountName = it },
                                    label = { Text(stringResource(Res.string.steam_login_account_label)) },
                                    enabled = !state.steamAuthBusy,
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text(stringResource(Res.string.steam_login_password_label)) },
                                    visualTransformation = PasswordVisualTransformation(),
                                    enabled = !state.steamAuthBusy,
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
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
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    if (codeChallenge.confirmationType == SteamLoginChallenge.DEVICE_CODE) {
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
                                text = stringResource(Res.string.kmp_steam_qr_binding_description),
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
                authenticationSucceeded -> TextButton(onClick = onDismiss) { Text(stringResource(Res.string.ok)) }
                mode == SteamAuthenticationMode.CREDENTIALS && credentialChallenge == null -> {
                    TextButton(
                        onClick = {
                            val submittedPassword = password
                            state.beginSteamCredentialLogin(item.id, accountName, submittedPassword)
                            password = ""
                        },
                        enabled = accountName.isNotBlank() && password.isNotBlank() && !state.steamAuthBusy,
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
                        onClick = { state.beginSteamQrLogin(item.id) },
                        enabled = !state.steamAuthBusy,
                    ) { Text(stringResource(Res.string.steam_qr_login_import_refresh)) }
                }
                else -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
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

private fun formatSteamCode(code: String): String = if (code.length == 5) {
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

@Composable
private fun SteamDeleteDialog(item: VaultSecureItem, state: VaultAppState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.steam_delete_account_title)) },
        text = { Text(stringResource(Res.string.kmp_steam_delete_warning, item.title)) },
        confirmButton = {
            TextButton(onClick = { state.deleteSecureItem(item.id); onDismiss() }) {
                Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
