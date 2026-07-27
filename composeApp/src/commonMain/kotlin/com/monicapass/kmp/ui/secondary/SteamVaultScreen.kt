package com.monicapass.kmp.ui.secondary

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.vaultOtpRemainingSeconds
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.steam.SteamConfirmation
import com.monicapass.kmp.steam.SteamInventoryGame
import com.monicapass.kmp.steam.SteamInventoryItem
import com.monicapass.kmp.steam.SteamMarketListing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

private enum class SteamSection(val label: String) {
    CODE("验证码"),
    CONFIRMATIONS("确认请求"),
    INVENTORY("库存"),
    MARKET("市场"),
}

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
                    SteamSection.CODE -> "搜索 Steam 令牌"
                    SteamSection.CONFIRMATIONS -> "搜索确认请求"
                    SteamSection.INVENTORY -> "搜索库存"
                    SteamSection.MARKET -> "搜索市场"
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
                                Icon(MonicaIcons.Action.refresh, contentDescription = "刷新 Steam 网络数据")
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { showStorageSourceMenu = true }) {
                            Icon(MonicaIcons.Action.folder, contentDescription = "存储来源")
                        }
                        DropdownMenu(
                            expanded = showStorageSourceMenu,
                            onDismissRequest = { showStorageSourceMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Monica 本地") },
                                leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
                                trailingIcon = { Icon(MonicaIcons.Action.check, contentDescription = "已选择") },
                                onClick = { showStorageSourceMenu = false },
                            )
                            if (selectedSection != SteamSection.CODE) {
                                sessionItems.forEach { account ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(account.title)
                                                Text(
                                                    account.authenticator?.accountName.orEmpty().ifBlank { "Steam Guard" },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        leadingIcon = { Icon(MonicaIcons.Navigation.steam, contentDescription = null) },
                                        trailingIcon = if (account.id == networkItemId) {
                                            { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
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
                            Icon(MonicaIcons.Action.more, contentDescription = "更多选项")
                        }
                        DropdownMenu(
                            expanded = showTopActionsMenu,
                            onDismissRequest = { showTopActionsMenu = false },
                        ) {
                            SteamSection.entries.forEach { section ->
                                DropdownMenuItem(
                                    text = { Text(section.label) },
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
                                        { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                                    } else null,
                                    onClick = {
                                        selectedSection = section
                                        selectedId = null
                                        showTopActionsMenu = false
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("添加账户") },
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
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                if (items.isEmpty()) item("empty") { SecondaryEmptyState("暂无 Steam Guard 项目") }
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
                                    contentDescription = "已收藏",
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
                                Text("Next", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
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
                            Text("${remaining}s", modifier = Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            title = { Text("删除 Steam Guard") },
            text = { Text("确定要把“${item.title}”移到回收站吗？请确认已经安全保存撤销码。") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItem(item.id)
                    itemToDelete = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { itemToDelete = null }) { Text("取消") } },
        )
    }

    if (showAddMethodDialog) {
        AlertDialog(
            onDismissRequest = { if (!state.exchangeBusy) showAddMethodDialog = false },
            icon = { Icon(MonicaIcons.Navigation.steam, contentDescription = null) },
            title = { Text("添加 Steam Guard") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("选择已有 maFile 导入完整设备资料，或手动填写共享密钥和设备字段。")
                    Button(
                        onClick = {
                            showAddMethodDialog = false
                            state.importSteamMaFile()
                        },
                        enabled = !state.exchangeBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(MonicaIcons.Action.importFile, contentDescription = null)
                        Text("导入 maFile")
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
                        Text("手动添加")
                    }
                    if (state.exchangeBusy) CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddMethodDialog = false }, enabled = !state.exchangeBusy) { Text("取消") }
            },
        )
    }

    val exchangeResult = state.exchangeError ?: state.exchangeMessage
    if (exchangeResult != null) {
        AlertDialog(
            onDismissRequest = state::clearExchangeResult,
            title = { Text(if (state.exchangeError == null) "导入完成" else "导入失败") },
            text = { Text(exchangeResult) },
            confirmButton = { TextButton(onClick = state::clearExchangeResult) { Text("确定") } },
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
    modifier: Modifier = Modifier,
) {
    var itemToSell by remember { mutableStateOf<SteamInventoryItem?>(null) }
    var listingToCancel by remember { mutableStateOf<SteamMarketListing?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (sessionItems.isEmpty()) {
            SteamNetworkInfoCard(
                title = "需要 Steam 社区会话",
                body = "确认请求、库存和市场读取不会使用只有共享密钥的本地令牌。请编辑 Steam Guard 项目，填入真实 Steam ID 与 steamLoginSecure/access token；这些字段会随保险库加密保存。",
                actionLabel = "打开 Steam Guard 项目",
                onAction = null,
            )
            return@Column
        }
        if (state.steamNetworkError != null) {
            SteamNetworkInfoCard(
                title = "Steam 网络操作失败",
                body = state.steamNetworkError.orEmpty(),
                actionLabel = "重试",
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
            title = { Text("出售 Steam 物品") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(item.name.ifBlank { item.marketHashName.ifBlank { "Steam 物品" } })
                    Text(
                        "价格使用 Steam 货币最小单位整数；提交后可能仍需在手机 Steam Guard 中确认。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it.filter(Char::isDigit).take(9) },
                        label = { Text("卖家收款价格") },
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
                ) { Text("提交出售") }
            },
            dismissButton = { TextButton(onClick = { itemToSell = null }, enabled = !state.steamNetworkBusy) { Text("取消") } },
        )
    }
    listingToCancel?.let { listing ->
        AlertDialog(
            onDismissRequest = { if (!state.steamNetworkBusy) listingToCancel = null },
            title = { Text("撤销 Steam 挂单") },
            text = { Text("确定撤销“${listing.name.ifBlank { listing.marketHashName }}”的挂单吗？Steam 可能要求手机确认。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (selectedItemId != null) state.cancelSteamMarketListing(selectedItemId, listing)
                        listingToCancel = null
                    },
                    enabled = !state.steamNetworkBusy && selectedItemId != null,
                ) { Text("撤销", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { listingToCancel = null }, enabled = !state.steamNetworkBusy) { Text("取消") } },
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
            title = if (state.steamNetworkBusy) "正在读取确认请求" else "暂无确认请求",
            body = if (state.steamNetworkBusy) "正在通过 Steam community 会话读取移动确认列表。" else "点击刷新读取待处理的交易、登录或市场确认。",
            actionLabel = "刷新确认请求",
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
                    Text(confirmation.headline.ifBlank { "Steam 确认请求" }, style = MaterialTheme.typography.titleMedium)
                    Text(
                        confirmation.type.ifBlank { "移动确认" },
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
                    Text("允许")
                }
                OutlinedButton(onClick = { onRespond(false) }, enabled = enabled) {
                    Icon(MonicaIcons.Action.clear, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("拒绝")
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
            title = if (state.steamNetworkBusy) "正在读取库存" else "尚未加载库存",
            body = "Steam 库存先读取游戏/上下文概览，再按上下文加载物品。",
            actionLabel = "刷新库存",
            onAction = onRefresh,
        )
        return
    }
    if (overview.games.isEmpty()) {
        SteamNetworkInfoCard(
            title = "库存为空",
            body = "Steam 会话有效，但没有返回可见的库存上下文。",
            actionLabel = "重新读取",
            onAction = onRefresh,
        )
    } else {
        Text("库存上下文", style = MaterialTheme.typography.titleMedium)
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
            "物品 ${page.items.size}${page.totalCount.takeIf { it > 0 }?.let { "/$it" }.orEmpty()}",
            style = MaterialTheme.typography.titleMedium,
        )
        if (page.items.isEmpty()) {
            Text("此上下文没有可显示的物品。", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            ) { Text("加载更多库存") }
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
                Text("${game.contextName.ifBlank { "库存" }} · ${game.itemCount} 件", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onOpen, enabled = enabled) { Text("打开") }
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
            Text(item.name.ifBlank { item.marketHashName.ifBlank { "Steam 物品" } }, style = MaterialTheme.typography.titleSmall)
            if (item.marketHashName.isNotBlank()) {
                Text(item.marketHashName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                buildString {
                    append("数量 ${item.amount}")
                    if (item.marketable) append(" · 可交易市场")
                    if (item.tradable) append(" · 可转移")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.marketable && item.marketHashName.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onQuote, enabled = enabled) { Text("查看报价") }
                    TextButton(onClick = onHistory, enabled = enabled) {
                        Icon(MonicaIcons.Action.history, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("历史")
                    }
                    if (item.tradable) {
                        TextButton(onClick = onSell, enabled = enabled) { Text("出售") }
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
            title = if (state.steamNetworkBusy) "正在读取市场挂单" else "尚未加载市场",
            body = "这里读取当前账号的市场挂单；价格历史和报价可从库存物品进入。出售、撤单等高风险写操作仍需要单独的二次确认流程。",
            actionLabel = "刷新我的挂单",
            onAction = onRefresh,
        )
    } else if (listings.items.isEmpty()) {
        SteamNetworkInfoCard(
            title = "没有活动挂单",
            body = "Steam 会话有效，但当前账号没有活动市场挂单。",
            actionLabel = "重新读取",
            onAction = onRefresh,
        )
    } else {
        Text("我的挂单（${listings.totalActive}）", style = MaterialTheme.typography.titleMedium)
        listings.items.forEach { listing -> SteamMarketListingCard(listing, onCancel = { onCancel(listing) }) }
        if (listings.hasMore && selectedItemId != null) {
            Text("还有更多挂单；下一页将在后续分页操作中加载。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                Text("市场报价", style = MaterialTheme.typography.titleMedium)
                Text("最低价：${price.lowestPrice ?: "—"}")
                Text("中位价：${price.medianPrice ?: "—"}")
                Text("成交量：${price.volume ?: 0}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (state.steamMarketHistory.isNotEmpty()) {
        Text("价格历史（最近 ${state.steamMarketHistory.size} 条）", style = MaterialTheme.typography.titleMedium)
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
            Text(listing.name.ifBlank { listing.marketHashName.ifBlank { "Steam 挂单" } }, style = MaterialTheme.typography.titleSmall)
            if (listing.marketHashName.isNotBlank()) Text(listing.marketHashName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("卖家收款 ${listing.sellerReceives} · 费用 ${listing.fee} · 买家支付 ${listing.buyerPrice}", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onCancel) {
                Icon(MonicaIcons.Action.delete, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("撤销挂单")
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
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val code = generateVaultOtp(data, nowSeconds)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text(item.title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = "返回") }
                },
                actions = {
                    IconButton(onClick = { state.toggleSecureItemFavorite(item.id) }) {
                        Icon(if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder, contentDescription = "收藏")
                    }
                    IconButton(onClick = {
                        state.openSecondaryEditor(item.id)
                    }) { Icon(MonicaIcons.Action.edit, contentDescription = "编辑") }
                    IconButton(onClick = onDelete) { Icon(MonicaIcons.Action.delete, contentDescription = "移至回收站") }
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
                        Text("剩余 ${vaultOtpRemainingSeconds(data, nowSeconds)} 秒", color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    IconButton(onClick = { scope.launch { clipboard.copySensitive(code) } }) {
                        Icon(MonicaIcons.Action.copy, contentDescription = "复制 Steam 验证码")
                    }
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SteamDetailRow("设备 ID", data.steamDeviceId, clipboard, scope)
                    SteamDetailRow("序列号", data.steamSerialNumber, clipboard, scope)
                    SteamDetailRow("指纹", data.steamFingerprint, clipboard, scope)
                    SteamDetailRow("Steam ID", data.steamId, clipboard, scope)
                    SteamDetailRow("账户名", data.accountName, clipboard, scope)
                    SteamDetailRow("撤销码", if (sensitiveVisible) data.steamRevocationCode else data.steamRevocationCode.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("共享密钥", if (sensitiveVisible) data.steamSharedSecretBase64 else data.steamSharedSecretBase64.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("身份密钥", if (sensitiveVisible) data.steamIdentitySecret else data.steamIdentitySecret.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("Access Token", if (sensitiveVisible) data.steamAccessToken else data.steamAccessToken.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("steamLoginSecure", if (sensitiveVisible) data.steamLoginSecure else data.steamLoginSecure.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("Session ID", if (sensitiveVisible) data.steamSessionId else data.steamSessionId.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { sensitiveVisible = !sensitiveVisible }) {
                    Icon(if (sensitiveVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = null)
                    Text(if (sensitiveVisible) "隐藏敏感字段" else "显示敏感字段")
                }
                OutlinedButton(onClick = { scope.launch { clipboard.copySensitive(code) } }) {
                    Icon(MonicaIcons.Action.copy, contentDescription = null)
                    Text("复制验证码")
                }
            }
            val session = state.steamSession(item.id)
            Text(
                if (session?.hasCommunitySession == true) {
                    "已配置 Steam community 会话：可在 Steam 页面的确认、库存和市场分区刷新真实数据。"
                } else {
                    "尚未配置完整 Steam community 会话；编辑此项目并填入真实 Steam ID 与会话 Cookie 后，才能读取确认、库存和市场。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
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
                Icon(MonicaIcons.Action.copy, contentDescription = "复制$label")
            }
        }
    }
}

@Composable
private fun SteamDeleteDialog(item: VaultSecureItem, state: VaultAppState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除 Steam Guard") },
        text = { Text("确定要把“${item.title}”移到回收站吗？请确认已经安全保存撤销码。") },
        confirmButton = {
            TextButton(onClick = { state.deleteSecureItem(item.id); onDismiss() }) { Text("删除", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
