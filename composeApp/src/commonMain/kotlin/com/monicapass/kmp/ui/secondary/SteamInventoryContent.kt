@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.ChoiceMenu
import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.desktop.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SteamInventoryContent(state: VaultAppState, selectedItemId: String?, onRefresh: () -> Unit, onSell: (List<SteamInventoryItem>) -> Unit) {
    val session = selectedItemId?.let(state::steamSession)
    var selected by remember(selectedItemId, session, state.steamForeground) { mutableStateOf(emptySet<SteamInventoryItem>()) }
    var selectionMode by remember(selectedItemId, session, state.steamForeground) { mutableStateOf(false) }
    var anchor by remember(selectedItemId, session, state.steamForeground) { mutableStateOf<String?>(null) }
    var details by remember(selectedItemId, session, state.steamForeground) { mutableStateOf<SteamInventoryItem?>(null) }
    val overview = state.steamInventoryOverview
    val enabled = !state.steamNetworkBusy && state.steamForeground && session != null && selectedItemId == state.steamNetworkItemId
    val canWrite = enabled && state.pendingSteamAction(selectedItemId) == null
    if (overview == null) {
        SteamNetworkInfoCard(stringResource(Res.string.kmp_steam_inventory_not_loaded), stringResource(Res.string.kmp_steam_inventory_overview_hint),
            stringResource(Res.string.refresh), onRefresh)
        return
    }
    val page = state.steamInventoryPage
    val games = overview.games
    val active = page?.items?.firstOrNull()
    val gameIndex = games.indexOfFirst { active != null && it.appId == active.appId && it.contextId == active.contextId }
    val labels = games.map { "${it.name} · ${it.contextName} (${it.itemCount})" }
    fun gameTag(index: Int) = Modifier.testTag("steam_inventory_game_${games[index].appId}_${games[index].contextId}")
    fun loadGame(index: Int) {
        val game = games[index]
        selected = emptySet()
        anchor = null
        selectedItemId?.let { state.loadSteamInventory(it, game.appId, game.contextId) }
    }
    if (games.size > 2) {
        ChoiceMenu(labels, gameIndex, Modifier.testTag("steam_inventory_games"), enabled = enabled, placeholder = stringResource(Res.string.kmp_steam_inventory_contexts),
            itemModifier = ::gameTag, onSelect = ::loadGame)
    } else if (games.isNotEmpty()) {
        ConnectedChoiceGroup(labels, gameIndex, enabled = { enabled }, itemModifier = ::gameTag, onSelect = ::loadGame)
    }
    val rows = page?.items.orEmpty().filter { state.searchQuery.isBlank() || it.name.contains(state.searchQuery, true) || it.type.contains(state.searchQuery, true) }
    val selectedRows = rows.filter { it in selected }
    val selectableRows = rows.filter { it.marketable && it.tradable }
    LaunchedEffect(rows) {
        selected = selected.intersect(selectableRows.toSet())
        anchor = anchor?.takeIf { id -> selectableRows.any { it.assetId == id } }
    }
    fun current(item: SteamInventoryItem, selecting: Boolean = false) = enabled && state.steamForeground && !state.steamNetworkBusy &&
        selectedItemId == state.steamNetworkItemId && selectedItemId?.let(state::steamSession) == session &&
        item in state.steamInventoryPage?.items.orEmpty() && (!selecting || state.pendingSteamAction(selectedItemId) == null && item.marketable && item.tradable)
    fun modify(item: SteamInventoryItem, control: Boolean, shift: Boolean) {
        if (!current(item, selecting = true)) return
        val next = desktopRangeSelection(selectableRows.map { it.assetId }, selectedRows.map { it.assetId }.toSet(), anchor, item.assetId, control, shift)
        val retained = if (control) selectedRows.filter { it.assetId in next.ids }.toSet() else emptySet()
        selected = retained + selectableRows.filter { it.assetId in next.ids && it !in retained }.take(100 - retained.size)
        anchor = next.anchor; selectionMode = true
    }
    if (page != null) {
        SteamSelectionBar(selectedRows.size, canWrite, selectionMode,
            onSelectAll = { selected = selectableRows.take(100).toSet(); anchor = selectableRows.firstOrNull()?.assetId; selectionMode = true },
            onClear = { selected = emptySet(); selectionMode = false; anchor = null }, onStart = { selectionMode = true })
        if (selectedRows.isNotEmpty()) Button(enabled = canWrite, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("steam_inventory_batch_sell"),
            onClick = { onSell(selectedRows.toList()); selected = emptySet(); selectionMode = false }) { Text(stringResource(Res.string.steam_market_batch_title)) }
    }
    if (page != null && rows.isEmpty()) Text(stringResource(Res.string.steam_inventory_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 700.dp) 3 else if (maxWidth >= 420.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.chunked(columns).forEach { chunk -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                chunk.forEach { item ->
                    val selectedItem = item in selectedRows
                    fun toggle() {
                        if (!current(item, selecting = true)) return
                        selected = if (item in selectedRows) selectedRows.toSet() - item
                            else if (selectedRows.size < 100) selectedRows.toSet() + item else selectedRows.toSet()
                        anchor = item.assetId
                    }
                    val interactions = remember(item.assetId) { MutableInteractionSource() }
                    Box(Modifier.weight(1f)) {
                    DesktopItemContextMenu(listOf(
                        DesktopMenuAction(stringResource(Res.string.details), MonicaIcons.Action.folder,
                            enabled = enabled, action = { if (current(item)) details = item }),
                        DesktopMenuAction(stringResource(Res.string.select), MonicaIcons.Action.check,
                            group = DesktopMenuGroup.SELECTION, enabled = canWrite && item.marketable && item.tradable && !selectedItem && selectedRows.size < 100,
                            action = { if (current(item, selecting = true)) { selected = selectedRows.toSet() + item; anchor = item.assetId; selectionMode = true } }),
                    )) {
                    val colors = MaterialTheme.colorScheme
                    Card(
                        Modifier.fillMaxWidth().testTag("steam_inventory_asset_${item.assetId}").semantics { this.selected = selectedItem },
                        shape = RoundedCornerShape(20.dp),
                        border = if (selectedItem) androidx.compose.foundation.BorderStroke(1.5.dp, colors.primary) else null,
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        colors = CardDefaults.cardColors(containerColor = if (selectedItem) colors.secondaryContainer else colors.surfaceContainerLow),
                    ) {
                        Column(Modifier.fillMaxWidth().then(if (isDesktopUi) Modifier.rowMarker(interactions, enabled) else Modifier)
                            .desktopItemClickable(desktopInteractionSource = interactions, enabled = enabled, onClick = {
                            if (current(item)) { if (selectionMode) toggle() else details = item }
                        }, onLongClick = { if (current(item, selecting = true)) { selectionMode = true; toggle() } },
                            onModifiedClick = { control, shift -> modify(item, control, shift) }).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
                                SteamItemImage(state, item.iconUrl, Modifier.fillMaxSize())
                                if (selectionMode) Checkbox(selectedItem, { toggle() }, enabled = canWrite && item.marketable && item.tradable,
                                    modifier = Modifier.align(Alignment.TopStart))
                                if (item.amount > 1) Badge(Modifier.align(Alignment.TopEnd)) { Text("×${item.amount}") }
                            }
                            Text(item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (item.marketable) item.type else stringResource(Res.string.steam_inventory_not_marketable),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    }
                    }
                }
                repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
            } }
        }
    }
    if (page?.hasMore == true && page.lastAssetId != null && page.items.isNotEmpty()) TextButton(enabled = enabled,
        onClick = { val first = page.items.first(); selectedItemId?.let { state.loadSteamInventory(it, first.appId, first.contextId, page.lastAssetId) } }) {
        Text(stringResource(Res.string.kmp_steam_load_more_inventory))
    }
    details?.takeIf { it in rows }?.let { item -> AlertDialog(
        onDismissRequest = { details = null },
        shape = DesktopExpressive.dialog,
        title = { Text(item.name) }, text = { SteamDialogBody(Modifier, maxHeight = 480.dp, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item.type); Text(item.marketHashName)
            Text(stringResource(Res.string.kmp_steam_inventory_item_status, item.amount,
                stringResource(if (item.marketable) Res.string.kmp_steam_marketable else Res.string.steam_inventory_not_marketable),
                if (item.tradable) stringResource(Res.string.kmp_steam_tradable) else ""))
            if (item.marketable && item.marketHashName.isNotBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = enabled, shapes = ButtonDefaults.shapes(), onClick = { state.loadSteamMarketPrice(item.appId, item.marketHashName) }) { Text(stringResource(Res.string.kmp_steam_view_quote)) }
                TextButton(enabled = enabled, onClick = { selectedItemId?.let { state.loadSteamMarketHistory(it, item.appId, item.marketHashName) } }) { Text(stringResource(Res.string.history)) }
            }
            SteamMarketQuoteContent(state, item.appId to item.marketHashName)
        } }, confirmButton = { Button(enabled = canWrite && item.marketable && item.tradable, shapes = ButtonDefaults.shapes(), onClick = { details = null; onSell(listOf(item)) }) {
            Text(stringResource(Res.string.steam_market_list_for_sale))
        } }, dismissButton = { TextButton(onClick = { details = null }) { Text(stringResource(Res.string.cancel)) } }) }
}

@Composable
internal fun SteamBatchSellDialog(state: VaultAppState, itemId: String, items: List<SteamInventoryItem>, onDismiss: () -> Unit,
    onReview: (List<SteamSaleEntry>, SteamWalletInfo, String) -> Unit) {
    DisposableEffect(items) { onDispose { state.cancelSteamBatchQuotes() } }
    val wallet = remember(items) { state.steamInventoryOverview?.wallet }
    val session = remember(items) { state.steamSession(itemId) }
    var mode by remember(items) { mutableStateOf(SteamBatchPriceMode.LOWEST_LISTING) }
    var manual by remember(items) { mutableStateOf("") }
    var overrides by remember(items) { mutableStateOf(emptyMap<SteamInventoryItem, String>()) }
    val current = wallet != null && wallet.currencyCode != null && state.steamForeground && state.steamSession(itemId) == session &&
        state.steamInventoryOverview?.wallet == wallet && items.all { it in state.steamInventoryPage?.items.orEmpty() }
    LaunchedEffect(current) { if (!current) onDismiss() }
    LaunchedEffect(items) { if (current) state.loadSteamBatchQuotes(itemId, items, wallet!!) }
    if (wallet == null) return
    val entries = items.mapNotNull { item ->
        val override = overrides[item]
        val price = if (override != null) SteamBatchPricing.parseLocalizedPrice(override)?.takeIf { SteamBatchPricing.buyerPays(it, wallet, item.publisherFeePercent) != null }
            else SteamBatchPricing.resolve(mode, item, state.steamBatchQuotes.firstOrNull { it.item == item }, wallet, SteamBatchPricing.parseLocalizedPrice(manual))
        price?.let { SteamSaleEntry(item, it) }
    }
    val receiveLabel = stringResource(Res.string.steam_market_you_receive)
    val buyerLabel = stringResource(Res.string.steam_market_buyer_pays)
    val summary = entries.joinToString("\n\n") { (item, price) ->
        "${item.name} ×1\n${item.appId}/${item.contextId}/${item.assetId}\n$receiveLabel: ${SteamBatchPricing.formatMinor(price, wallet)}\n$buyerLabel: ${SteamBatchPricing.formatMinor(SteamBatchPricing.buyerPays(price, wallet, item.publisherFeePercent)!!, wallet)}"
    }
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.testTag("steam_sale_prices"),
        shape = RoundedCornerShape(28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.steam_market_batch_title)) },
        text = { SteamDialogBody(Modifier, maxHeight = 480.dp, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val modes = SteamBatchPriceMode.entries
            ChoiceMenu(
                labels = modes.map { candidate ->
                    stringResource(when (candidate) {
                        SteamBatchPriceMode.LOWEST_LISTING -> Res.string.steam_market_price_mode_lowest
                        SteamBatchPriceMode.MEDIAN -> Res.string.steam_market_price_mode_median
                        SteamBatchPriceMode.RECENT_HIGH -> Res.string.steam_market_price_mode_recent_high
                        SteamBatchPriceMode.RECENT_LOW -> Res.string.steam_market_price_mode_recent_low
                        SteamBatchPriceMode.MANUAL -> Res.string.steam_market_price_mode_manual
                    })
                },
                selectedIndex = mode.ordinal,
                modifier = Modifier.testTag("steam_sale_modes"),
                itemModifier = { Modifier.testTag("steam_sale_mode_${modes[it].name}") },
            ) { mode = modes[it] }
            Text(stringResource(Res.string.steam_market_batch_each_one), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(Res.string.steam_market_batch_fee_note), style = MaterialTheme.typography.bodySmall)
            if (mode == SteamBatchPriceMode.MANUAL) OutlinedTextField(manual, { manual = it }, singleLine = true,
                label = { Text("${stringResource(Res.string.steam_market_batch_manual_receive)} · ${wallet.currencyCode}") },
                modifier = Modifier.fillMaxWidth().testTag("steam_sale_manual"), shape = RoundedCornerShape(18.dp))
            if (state.steamNetworkBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (entries.size != items.size) Text(stringResource(Res.string.steam_market_batch_quote_missing, items.size - entries.size), color = MaterialTheme.colorScheme.error)
            items.forEach { item -> Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${item.name} ×1", style = MaterialTheme.typography.titleSmall)
                    entries.firstOrNull { it.item == item }?.let { entry ->
                        Text("$receiveLabel: ${SteamBatchPricing.formatMinor(entry.priceReceive, wallet)}", style = MaterialTheme.typography.bodySmall)
                        Text("$buyerLabel: ${SteamBatchPricing.formatMinor(SteamBatchPricing.buyerPays(entry.priceReceive, wallet, item.publisherFeePercent)!!, wallet)}", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(overrides[item].orEmpty(), { overrides = overrides + (item to it) }, singleLine = true,
                        label = { Text(stringResource(Res.string.steam_market_batch_item_price_edit)) }, shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth().testTag("steam_sale_override_${item.assetId}"))
                    if (item in overrides) TextButton(onClick = { overrides = overrides - item }) { Text(stringResource(Res.string.steam_market_batch_item_price_reset)) }
                }
            } }
        } }, confirmButton = { TextButton(enabled = current && !state.steamNetworkBusy && entries.size == items.size && entries.isNotEmpty() && entries.size <= 100,
            modifier = Modifier.testTag("steam_sale_review"), onClick = { onReview(entries.toList(), wallet, summary) }) { Text(stringResource(Res.string.steam_market_list_for_sale)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } })
}
