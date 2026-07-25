package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.buildOtpAuthUri
import com.monicapass.kmp.domain.vaultOtpRemainingSeconds
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthenticatorVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    var showManualImport by remember { mutableStateOf(false) }
    var manualPayload by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var itemToDelete by remember { mutableStateOf<VaultSecureItem?>(null) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var showTopActionsMenu by remember { mutableStateOf(false) }
    var nowSeconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    val clipboard = LocalSensitiveClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id }
    }

    LaunchedEffect(Unit) {
        while (true) {
            nowSeconds = System.currentTimeMillis() / 1_000
            delay(1_000)
        }
    }

    if (state.isSecondaryEditorOpen) {
        AuthenticatorEditor(
            item = editorItem,
            onBack = {
                state.closeSecondaryEditor()
            },
            onSave = { item ->
                state.saveSecureItem(item)
            },
            createId = state::createItemId,
            modifier = modifier,
        )
        return
    }

    val detailItem = state.secondaryDetailItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.AUTHENTICATOR }
    }
    if (detailItem != null) {
        AuthenticatorDetailPage(
            item = detailItem,
            nowSeconds = nowSeconds,
            state = state,
            onBack = state::closeSecondaryDetail,
            modifier = modifier,
        )
        return
    }

    val topBarTitle = state.categoryRecords.firstOrNull { it.id == selectedCategoryId }?.name ?: "验证器"
    Scaffold(
        modifier = modifier,
        topBar = {
            if (selectedIds.isNotEmpty()) {
                TopAppBar(
                    title = { Text("已选择 ${selectedIds.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = "取消选择")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            state.toggleSecureItemsFavorite(selectedIds)
                            selectedIds = emptySet()
                        }) { Icon(MonicaIcons.Action.favorite, contentDescription = "收藏所选") }
                        IconButton(onClick = { showCategoryPicker = true }) {
                            Icon(MonicaIcons.Action.folder, contentDescription = "移动到分类")
                        }
                        IconButton(onClick = { showBatchDelete = true }) {
                            Icon(MonicaIcons.Action.delete, contentDescription = "删除所选")
                        }
                    },
                )
            } else {
                SecondaryExpressiveTopBar(
                    state = state,
                    title = topBarTitle,
                    searchHint = "搜索验证器",
                    actions = {
                        SecondaryCategoryAction(
                            categories = state.categoryRecords,
                            selectedCategoryId = selectedCategoryId,
                            onSelect = { selectedCategoryId = it },
                        )
                        Box {
                            IconButton(onClick = { showTopActionsMenu = true }) {
                                Icon(MonicaIcons.Action.more, contentDescription = "更多选项")
                            }
                            DropdownMenu(
                                expanded = showTopActionsMenu,
                                onDismissRequest = { showTopActionsMenu = false },
                            ) {
                                if (state.qrScanAvailable) {
                                    DropdownMenuItem(
                                        text = { Text("扫描二维码") },
                                        leadingIcon = { Icon(MonicaIcons.Action.scan, contentDescription = null) },
                                        onClick = { showTopActionsMenu = false; state.scanQrCode() },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("手动导入 otpauth URI") },
                                    leadingIcon = { Icon(MonicaIcons.Action.add, contentDescription = null) },
                                    onClick = { showTopActionsMenu = false; manualPayload = ""; showManualImport = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("验证器设置") },
                                    leadingIcon = { Icon(MonicaIcons.Navigation.settings, contentDescription = null) },
                                    onClick = {
                                        showTopActionsMenu = false
                                        state.selectDestination(com.monicapass.kmp.presentation.VaultDestination.SETTINGS)
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { state.openSecondaryEditor(null) }) {
                Icon(MonicaIcons.Action.add, contentDescription = "新增验证器")
            }
        },
    ) { padding ->
        val items = state.visibleSecureItems(VaultSecureItemType.AUTHENTICATOR)
            .filter { selectedCategoryId == null || it.categoryId == selectedCategoryId }
            .sortedWith(compareBy({ authenticatorGroupKey(it) }, { it.title.lowercase() }))
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
                if (items.isEmpty()) {
                    item("empty") { SecondaryEmptyState("暂无验证器") }
                }
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    val group = authenticatorGroupKey(item)
                    if (index == 0 || authenticatorGroupKey(items[index - 1]) != group) {
                        Text(
                            group,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                        )
                    }
                    val data = checkNotNull(item.authenticator)
                    val code = generateVaultOtp(data, nowSeconds)
                    var itemMenuExpanded by remember(item.id) { mutableStateOf(false) }
                    Card(
                        modifier = Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                if (selectedIds.isNotEmpty()) {
                                    selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                } else {
                                    clipboardScope.launch { clipboard.copySensitive(code) }
                                }
                            },
                            onLongClick = { selectedIds = selectedIds + item.id },
                        ),
                        shape = MaterialTheme.shapes.medium,
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        colors = if (item.id in selectedIds) {
                            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        } else {
                            CardDefaults.cardColors()
                        },
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (selectedIds.isNotEmpty()) {
                                    Checkbox(
                                        checked = item.id in selectedIds,
                                        onCheckedChange = { checked ->
                                            selectedIds = if (checked) selectedIds + item.id else selectedIds - item.id
                                        },
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        listOf(data.issuer, data.accountName)
                                            .filter(String::isNotBlank)
                                            .joinToString("\n"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (selectedIds.isEmpty()) {
                                    if (item.isFavorite) {
                                        Icon(
                                            MonicaIcons.Action.favorite,
                                            contentDescription = "已收藏",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Box {
                                        IconButton(onClick = { itemMenuExpanded = true }) {
                                            Icon(MonicaIcons.Action.more, contentDescription = "更多选项")
                                        }
                                        DropdownMenu(
                                            expanded = itemMenuExpanded,
                                            onDismissRequest = { itemMenuExpanded = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(if (item.isFavorite) "取消收藏" else "添加到收藏") },
                                                leadingIcon = {
                                                    Icon(
                                                        if (item.isFavorite) MonicaIcons.Action.favoriteBorder else MonicaIcons.Action.favorite,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                    )
                                                },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    state.toggleSecureItemFavorite(item.id)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("编辑") },
                                                leadingIcon = { Icon(MonicaIcons.Action.edit, contentDescription = null) },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    state.openSecondaryEditor(item.id)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("显示二维码") },
                                                leadingIcon = { Icon(MonicaIcons.Action.scan, contentDescription = null) },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    state.exportAuthenticatorQr(item.id)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("删除") },
                                                leadingIcon = {
                                                    Icon(
                                                        MonicaIcons.Action.delete,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error,
                                                    )
                                                },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    itemToDelete = item
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    formatAuthenticatorCode(code),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                )
                                if (data.otpType != VaultOtpType.HOTP) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("Next", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text(
                                            formatAuthenticatorCode(generateVaultOtp(data, nowSeconds + data.period)),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (data.otpType == VaultOtpType.HOTP) {
                                    IconButton(onClick = { clipboardScope.launch { clipboard.copySensitive(code) } }) {
                                        Icon(MonicaIcons.Action.copy, contentDescription = "复制验证码")
                                    }
                                }
                            }
                            val remaining = vaultOtpRemainingSeconds(data, nowSeconds)
                            if (data.otpType == VaultOtpType.HOTP) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("计数器 ${data.counter}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    OutlinedButton(
                                        onClick = {
                                            state.saveSecureItem(
                                                item.copy(authenticator = data.copy(counter = data.counter + 1)),
                                            )
                                        },
                                    ) {
                                        Icon(MonicaIcons.Action.sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("生成下一个")
                                    }
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    LinearProgressIndicator(
                                        progress = { 1f - remaining.toFloat() / data.period.coerceAtLeast(1).toFloat() },
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        "${remaining}s",
                                        modifier = Modifier.padding(start = 8.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (remaining <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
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
            title = { Text("删除验证器") },
            text = { Text("确定要把“${item.title}”移到回收站吗？") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItem(item.id)
                    itemToDelete = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { itemToDelete = null }) { Text("取消") } },
        )
    }

    if (showBatchDelete) {
        AlertDialog(
            onDismissRequest = { showBatchDelete = false },
            title = { Text("删除所选验证器") },
            text = { Text("确定要把 ${selectedIds.size} 个验证器移到回收站吗？") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItems(selectedIds)
                    selectedIds = emptySet()
                    showBatchDelete = false
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showBatchDelete = false }) { Text("取消") } },
        )
    }

    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            title = { Text("移动到分类") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        state.moveSecureItemsToCategory(selectedIds, null)
                        selectedIds = emptySet()
                        showCategoryPicker = false
                    }) { Text("未分类") }
                    state.categoryRecords.forEach { category ->
                        TextButton(onClick = {
                            state.moveSecureItemsToCategory(selectedIds, category.id)
                            selectedIds = emptySet()
                            showCategoryPicker = false
                        }) { Text(category.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text("取消") } },
        )
    }

    if (showManualImport) {
        AlertDialog(
            onDismissRequest = { showManualImport = false },
            title = { Text("手动导入验证器") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("粘贴 Android 版常用的 otpauth:// URI，也支持 WIFI: 或普通条码内容。", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = manualPayload,
                        onValueChange = { manualPayload = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("二维码内容") },
                        minLines = 3,
                        maxLines = 8,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.previewQrPayload(manualPayload)
                        showManualImport = false
                    },
                    enabled = manualPayload.isNotBlank(),
                ) { Text("解析") }
            },
            dismissButton = { TextButton(onClick = { showManualImport = false }) { Text("取消") } },
        )
    }
}

private fun authenticatorGroupKey(item: VaultSecureItem): String =
    item.authenticator?.issuer?.trim()?.takeIf(String::isNotBlank)
        ?: item.authenticator?.accountName?.trim()?.takeIf(String::isNotBlank)
        ?: "其他验证器"

private fun formatAuthenticatorCode(code: String): String = when (code.length) {
    5 -> "${code.take(2)} ${code.drop(2)}"
    6 -> "${code.take(3)} ${code.drop(3)}"
    8 -> "${code.take(4)} ${code.drop(4)}"
    else -> code
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatorDetailPage(
    item: VaultSecureItem,
    nowSeconds: Long,
    state: VaultAppState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val data = item.authenticator ?: return
    var secretVisible by remember(item.id) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val code = generateVaultOtp(data, nowSeconds)
    val otpAuthUri = buildOtpAuthUri(data)
    val remaining = vaultOtpRemainingSeconds(data, nowSeconds)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(item.title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = "返回") }
                },
                actions = {
                    IconButton(onClick = { state.toggleSecureItemFavorite(item.id) }) {
                        Icon(
                            if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                            contentDescription = if (item.isFavorite) "取消收藏" else "收藏",
                        )
                    }
                    IconButton(onClick = { state.openSecondaryEditor(item.id) }) {
                        Icon(MonicaIcons.Action.edit, contentDescription = "编辑")
                    }
                    IconButton(onClick = {
                        state.deleteSecureItem(item.id)
                        onBack()
                    }) { Icon(MonicaIcons.Action.delete, contentDescription = "移至回收站") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(item.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(code, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (remaining > 0) "${remaining}s 后刷新" else "计数器 ${data.counter}", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onPrimaryContainer)
                        IconButton(onClick = { scope.launch { clipboard.copySensitive(code) } }) {
                            Icon(MonicaIcons.Action.copy, contentDescription = "复制验证码", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DetailField("签发方", data.issuer)
                    DetailField("账户", data.accountName)
                    DetailField("类型", data.otpType.name)
                    DetailField("算法", data.algorithm)
                    DetailField("位数", data.digits.toString())
                    DetailField("周期", if (data.otpType == VaultOtpType.TOTP) "${data.period} 秒" else "HOTP 计数器 ${data.counter}")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("密钥", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text(if (secretVisible) data.secret else "••••••••••••", maxLines = 1)
                        IconButton(onClick = { secretVisible = !secretVisible }) {
                            Icon(if (secretVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = "显示密钥")
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { scope.launch { clipboard.copySensitive(otpAuthUri) } },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(MonicaIcons.Action.copy, contentDescription = null)
                Text("复制 otpauth 导出链接")
            }
            OutlinedButton(
                onClick = { state.exportAuthenticatorQr(item.id) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(MonicaIcons.Action.exportFile, contentDescription = null)
                Text("导出二维码 PNG")
            }
            if (item.notes.isNotBlank()) {
                HorizontalDivider()
                Text("备注", style = MaterialTheme.typography.titleMedium)
                Text(item.notes, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DetailField(label: String, value: String) {
    if (value.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasskeyVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    val topBarTitle = state.categoryRecords.firstOrNull { it.id == selectedCategoryId }?.name ?: "Passkey"
    val detailItem = state.passkeyDetailItemId?.let { id -> state.passkeys.firstOrNull { it.id == id } }
    if (detailItem != null) {
        PasskeyDetailPage(
            passkey = detailItem,
            state = state,
            onBack = state::closeSecondaryDetail,
            modifier = modifier,
        )
        return
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            SecondaryExpressiveTopBar(
                state = state,
                title = topBarTitle,
                searchHint = "搜索 Passkey",
                actions = {
                    SecondaryCategoryAction(
                        categories = state.categoryRecords,
                        selectedCategoryId = selectedCategoryId,
                        onSelect = { selectedCategoryId = it },
                    )
                },
            )
        },
    ) { padding ->
        PasskeyListContent(
            state = state,
            modifier = Modifier.fillMaxSize().padding(padding),
            selectedCategoryId = selectedCategoryId,
        )
    }
}

@Composable
private fun PasskeyListContent(
    state: VaultAppState,
    modifier: Modifier = Modifier,
    selectedCategoryId: String? = null,
) {
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    val passkeys = state.visiblePasskeys.filter { selectedCategoryId == null || it.categoryId == selectedCategoryId }
    val passkeyGroups = passkeys
        .groupBy { it.rpId.ifBlank { it.rpName.ifBlank { "其他" } } }
        .toSortedMap(String.CASE_INSENSITIVE_ORDER)
    Box(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = if (selectedIds.isEmpty()) 16.dp else 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (passkeys.isEmpty()) {
                item("empty") { SecondaryEmptyState("暂无 Passkey") }
            }
            passkeyGroups.forEach { (rpId, groupItems) ->
                item("group:$rpId") {
                    PasskeyGroupHeader(
                        rpId = rpId,
                        rpName = groupItems.firstOrNull()?.rpName?.ifBlank { rpId } ?: rpId,
                        count = groupItems.size,
                    )
                }
                items(groupItems, key = { it.id }) { passkey ->
                val selected = passkey.id in selectedIds
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                if (selectedIds.isNotEmpty()) {
                                    selectedIds = if (selected) selectedIds - passkey.id else selectedIds + passkey.id
                                } else {
                                    state.openPasskeyDetail(passkey.id)
                                }
                            },
                            onLongClick = { selectedIds = selectedIds + passkey.id },
                        ).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            MonicaIcons.Navigation.passkey,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                passkey.displayTitle(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                passkey.rpName.ifBlank { passkey.rpId },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        if (selectedIds.isNotEmpty()) {
                            Checkbox(
                                checked = selected,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) selectedIds + passkey.id else selectedIds - passkey.id
                                },
                            )
                        } else {
                            Icon(MonicaIcons.Navigation.forward, contentDescription = "查看详情", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                }
            }
        }
        if (selectedIds.isNotEmpty()) {
            Surface(
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 20.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Text(
                            selectedIds.size.toString(),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == passkeys.size) emptySet() else passkeys.map { it.id }.toSet()
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(MonicaIcons.Action.check, contentDescription = "全选")
                    }
                    IconButton(onClick = { showCategoryPicker = true }, modifier = Modifier.size(40.dp)) {
                        Icon(MonicaIcons.Action.folder, contentDescription = "移动到分类")
                    }
                    IconButton(onClick = { showBatchDelete = true }, modifier = Modifier.size(40.dp)) {
                        Icon(MonicaIcons.Action.delete, contentDescription = "删除所选")
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { selectedIds = emptySet() }, modifier = Modifier.size(40.dp)) {
                        Icon(MonicaIcons.Action.clear, contentDescription = "取消选择")
                    }
                }
            }
        }
    }

    if (showBatchDelete) {
        AlertDialog(
            onDismissRequest = { showBatchDelete = false },
            title = { Text("删除所选 Passkey") },
            text = { Text("确定要永久删除 ${selectedIds.size} 条 Passkey 元数据吗？平台私钥不会被导出或恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    selectedIds.forEach(state::deletePasskey)
                    selectedIds = emptySet()
                    showBatchDelete = false
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showBatchDelete = false }) { Text("取消") } },
        )
    }
    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            title = { Text("移动到分类") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        state.movePasskeysToCategory(selectedIds, null)
                        selectedIds = emptySet()
                        showCategoryPicker = false
                    }) { Text("未分类") }
                    state.categoryRecords.forEach { category ->
                        TextButton(onClick = {
                            state.movePasskeysToCategory(selectedIds, category.id)
                            selectedIds = emptySet()
                            showCategoryPicker = false
                        }) { Text(category.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun PasskeyGroupHeader(rpId: String, rpName: String, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                rpName.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(rpName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(rpId, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
        }
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
            Text(
                count.toString(),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasskeyDetailPage(
    passkey: VaultPasskey,
    state: VaultAppState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPasswordPicker by remember(passkey.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(passkey.id) { mutableStateOf(false) }
    var showRemarkDialog by remember(passkey.id) { mutableStateOf(false) }
    var remarkInput by remember(passkey.id) { mutableStateOf(passkey.notes) }
    val boundPassword = state.entries.firstOrNull { it.id == passkey.boundPasswordId }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(passkey.displayTitle(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = "返回") }
                },
                actions = {
                    IconButton(onClick = {
                        remarkInput = passkey.notes
                        showRemarkDialog = true
                    }) {
                        Icon(MonicaIcons.Action.edit, contentDescription = "编辑备注")
                    }
                },
            )
        },
        floatingActionButton = {
            ActionStrip(
                actions = buildList {
                    if (boundPassword == null) {
                        add(ActionStripItem(MonicaIcons.Action.link, "绑定密码", onClick = { showPasswordPicker = true }))
                    } else {
                        add(
                            ActionStripItem(
                                MonicaIcons.Navigation.forward,
                                "查看绑定密码",
                                onClick = {
                                    state.select(boundPassword.id)
                                    state.selectDestination(VaultDestination.PASSWORDS)
                                },
                            ),
                        )
                        add(ActionStripItem(MonicaIcons.Action.link, "更改绑定", onClick = { showPasswordPicker = true }))
                        add(
                            ActionStripItem(
                                MonicaIcons.Action.linkOff,
                                "解除绑定",
                                onClick = { state.savePasskey(passkey.copy(boundPasswordId = null)) },
                            ),
                        )
                    }
                    add(
                        ActionStripItem(
                            icon = MonicaIcons.Action.delete,
                            contentDescription = "删除",
                            onClick = { showDeleteConfirm = true },
                            tint = MaterialTheme.colorScheme.error,
                        ),
                    )
                },
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PasskeyHeroCard(passkey = passkey, onEditRemark = {
                remarkInput = passkey.notes
                showRemarkDialog = true
            })
            PasskeySectionCard("活动", MonicaIcons.Action.history) {
                PasskeyDetailRow("创建时间", formatEpochDate(passkey.createdAtEpochMillis))
                PasskeyDetailRow("上次使用", formatEpochDate(passkey.lastUsedAtEpochMillis))
                PasskeyDetailRow("使用次数", passkey.useCount.toString())
            }
            PasskeyBindingCard(
                boundPasswordTitle = boundPassword?.title ?: "未绑定密码",
                hasBoundPassword = boundPassword != null,
                onBind = { showPasswordPicker = true },
                onOpen = {
                    boundPassword?.let {
                        state.select(it.id)
                        state.selectDestination(VaultDestination.PASSWORDS)
                    }
                },
                onUnbind = { state.savePasskey(passkey.copy(boundPasswordId = null)) },
            )
            PasskeySectionCard("安全", MonicaIcons.Field.security) {
                PasskeyDetailRow("可发现凭据", if (passkey.isDiscoverable) "是" else "否")
                PasskeyDetailRow("需要用户验证", if (passkey.isUserVerificationRequired) "是" else "否")
                PasskeyDetailRow("凭据存储", readablePasskeyMode(passkey.passkeyMode))
                PasskeyDetailRow("备份状态", if (passkey.isBackedUp) "已备份" else "仅本机")
            }
            PasskeySectionCard("技术信息", MonicaIcons.Field.source) {
                PasskeyDetailRow("RP ID", passkey.rpId)
                PasskeyDetailRow("算法", passkeyAlgorithmName(passkey.publicKeyAlgorithm))
                PasskeyDetailRow("传输方式", passkey.transports.joinToString(", ").ifBlank { "-" })
                PasskeyDetailRow("User ID", passkey.userId.ifBlank { "-" })
                PasskeyDetailRow("Credential ID", passkey.credentialId)
                PasskeyDetailRow("AAGUID", passkey.aaguid)
                PasskeyDetailRow("同步状态", readablePasskeySync(passkey.syncStatus))
                PasskeyDetailRow("私钥", "受平台凭据存储保护")
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)),
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(MonicaIcons.Action.delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text("删除", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        "删除 ${passkey.displayTitle()} 的 Passkey 元数据。平台凭据私钥仍由系统凭据存储管理。",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Button(
                        onClick = { showDeleteConfirm = true },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text("删除 Passkey")
                    }
                }
            }
        }
    }

    if (showPasswordPicker) {
        AlertDialog(
            onDismissRequest = { showPasswordPicker = false },
            title = { Text("选择要绑定的密码") },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item("unbind") {
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                state.savePasskey(passkey.copy(boundPasswordId = null))
                                showPasswordPicker = false
                            },
                            colors = CardDefaults.cardColors(
                                containerColor = if (boundPassword == null) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ) { Text("不绑定密码", modifier = Modifier.padding(14.dp)) }
                    }
                    items(state.entries, key = { "binding:${it.id}" }) { entry ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                state.savePasskey(passkey.copy(boundPasswordId = entry.id))
                                showPasswordPicker = false
                            },
                            colors = CardDefaults.cardColors(
                                containerColor = if (entry.id == passkey.boundPasswordId) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(entry.title, fontWeight = FontWeight.SemiBold)
                                Text(entry.username.ifBlank { entry.website }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPasswordPicker = false }) { Text("取消") } },
        )
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除 Passkey") },
            text = { Text("将删除 Monica 中保存的 Passkey 元数据。平台凭据私钥仍由系统凭据存储管理。") },
            confirmButton = {
                TextButton(onClick = {
                    state.deletePasskey(passkey.id)
                    showDeleteConfirm = false
                    onBack()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } },
        )
    }
    if (showRemarkDialog) {
        AlertDialog(
            onDismissRequest = { showRemarkDialog = false },
            icon = { Icon(MonicaIcons.Action.edit, contentDescription = null) },
            title = { Text("编辑备注") },
            text = {
                OutlinedTextField(
                    value = remarkInput,
                    onValueChange = { remarkInput = it.take(80) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("备注") },
                    supportingText = { Text("备注会优先作为 Passkey 的显示标题") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    state.savePasskey(passkey.copy(notes = remarkInput.trim()))
                    showRemarkDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showRemarkDialog = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun PasskeyHeroCard(passkey: VaultPasskey, onEditRemark: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Navigation.passkey, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(passkey.displayTitle(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(passkey.userDisplayName.ifBlank { passkey.userName }, style = MaterialTheme.typography.bodyMedium)
                    Text(passkey.rpName.ifBlank { passkey.rpId }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(passkey.rpId, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onEditRemark) { Text("编辑备注") }
            }
        }
    }
}

@Composable
private fun PasskeyBindingCard(
    boundPasswordTitle: String,
    hasBoundPassword: Boolean,
    onBind: () -> Unit,
    onOpen: () -> Unit,
    onUnbind: () -> Unit,
) {
    PasskeySectionCard("绑定密码", MonicaIcons.Action.link) {
        Text("将 Passkey 与密码条目关联，方便从同一账户进入。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(boundPasswordTitle, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!hasBoundPassword) {
                item { androidx.compose.material3.FilledTonalButton(onClick = onBind) { Text("绑定密码") } }
            } else {
                item { androidx.compose.material3.FilledTonalButton(onClick = onOpen) { Text("查看详情") } }
                item { OutlinedButton(onClick = onBind) { Text("更改绑定") } }
                item { OutlinedButton(onClick = onUnbind) { Text("解除绑定") } }
            }
        }
    }
}

@Composable
private fun PasskeySectionCard(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }
}

@Composable
private fun PasskeyDetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

private fun passkeyAlgorithmName(value: Int): String = when (value) {
    -7 -> "ES256"
    -8 -> "EdDSA"
    -257 -> "RS256"
    else -> value.toString()
}

private fun readablePasskeySync(value: String): String = when (value) {
    "SYNCED" -> "已同步"
    "SYNCING" -> "同步中"
    "PENDING" -> "等待同步"
    "FAILED" -> "同步失败"
    "CONFLICT" -> "存在冲突"
    "REFERENCE" -> "引用"
    else -> "仅本地"
}

private fun readablePasskeyMode(value: String): String = when (value) {
    VaultPasskey.MODE_BITWARDEN -> "Bitwarden"
    VaultPasskey.MODE_KEEPASS -> "KeePass"
    VaultPasskey.MODE_ANDROID_KEYSTORE -> "平台凭据存储"
    else -> "Monica"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuthenticatorEditor(
    item: VaultSecureItem?,
    onBack: () -> Unit,
    onSave: (VaultSecureItem) -> Unit,
    createId: () -> String,
    modifier: Modifier = Modifier,
    initialOtpType: VaultOtpType? = null,
) {
    val initial = item?.authenticator ?: VaultAuthenticatorData("")
    var title by remember(item?.id) { mutableStateOf(item?.title.orEmpty()) }
    var secret by remember(item?.id) { mutableStateOf(initial.secret) }
    var issuer by remember(item?.id) { mutableStateOf(initial.issuer) }
    var accountName by remember(item?.id) { mutableStateOf(initial.accountName) }
    var otpType by remember(item?.id, initialOtpType) { mutableStateOf(initialOtpType ?: initial.otpType) }
    var period by remember(item?.id) { mutableStateOf(initial.period.toString()) }
    var digits by remember(item?.id) { mutableStateOf(initial.digits.toString()) }
    var algorithm by remember(item?.id) { mutableStateOf(initial.algorithm) }
    var counter by remember(item?.id) { mutableStateOf(initial.counter.toString()) }
    var pin by remember(item?.id) { mutableStateOf(initial.pin) }
    var steamDeviceId by remember(item?.id) { mutableStateOf(initial.steamDeviceId) }
    var steamSerialNumber by remember(item?.id) { mutableStateOf(initial.steamSerialNumber) }
    var steamRevocationCode by remember(item?.id) { mutableStateOf(initial.steamRevocationCode) }
    var steamSharedSecretBase64 by remember(item?.id) { mutableStateOf(initial.steamSharedSecretBase64) }
    var steamIdentitySecret by remember(item?.id) { mutableStateOf(initial.steamIdentitySecret) }
    var steamFingerprint by remember(item?.id) { mutableStateOf(initial.steamFingerprint) }
    var steamTokenGid by remember(item?.id) { mutableStateOf(initial.steamTokenGid) }
    var secretVisible by remember { mutableStateOf(false) }
    val canSave = title.isNotBlank() && (secret.isNotBlank() || (otpType == VaultOtpType.STEAM && steamSharedSecretBase64.isNotBlank()))

    fun save() {
        if (!canSave) return
        val resolvedSecret = if (otpType == VaultOtpType.STEAM && steamSharedSecretBase64.isNotBlank()) {
            "steam://${steamSharedSecretBase64.trim()}"
        } else secret
        val data = initial.copy(
            secret = resolvedSecret,
            issuer = issuer,
            accountName = accountName,
            otpType = otpType,
            period = period.toIntOrNull() ?: 30,
            digits = digits.toIntOrNull() ?: 6,
            algorithm = algorithm,
            counter = counter.toLongOrNull() ?: 0,
            pin = pin,
            steamDeviceId = steamDeviceId,
            steamSerialNumber = steamSerialNumber,
            steamRevocationCode = steamRevocationCode,
            steamSharedSecretBase64 = steamSharedSecretBase64,
            steamIdentitySecret = steamIdentitySecret,
            steamFingerprint = steamFingerprint,
            steamTokenGid = steamTokenGid,
        )
        onSave(
            item?.copy(title = title, authenticator = data)
                ?: VaultSecureItem(
                    id = createId(),
                    itemType = VaultSecureItemType.AUTHENTICATOR,
                    title = title,
                    authenticator = data,
                ),
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(if (item == null) "新增验证器" else "编辑验证器") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MonicaIcons.Navigation.back, contentDescription = "返回")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = ::save,
                containerColor = if (canSave) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (canSave) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Icon(MonicaIcons.Action.check, contentDescription = "保存")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SecondaryTextField(title, { title = it }, "名称") }
            item { SecondaryTextField(issuer, { issuer = it }, "发行者") }
            item { SecondaryTextField(accountName, { accountName = it }, "账户") }
            item {
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("密钥") },
                    singleLine = true,
                    visualTransformation = if (secretVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { secretVisible = !secretVisible }) {
                            Icon(
                                if (secretVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                contentDescription = if (secretVisible) "隐藏密钥" else "显示密钥",
                            )
                        }
                    },
                )
            }
            item {
                Text("类型", style = MaterialTheme.typography.labelLarge)
                Column {
                    VaultOtpType.entries.forEach { type ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = otpType == type, onCheckedChange = { if (it) otpType = type })
                            Text(type.name)
                        }
                    }
                }
            }
            if (otpType != VaultOtpType.HOTP && otpType != VaultOtpType.STEAM) {
                item { SecondaryTextField(period, { period = it.filter(Char::isDigit) }, "周期（秒）") }
            }
            if (otpType != VaultOtpType.STEAM && otpType != VaultOtpType.MOTP) {
                item { SecondaryTextField(digits, { digits = it.filter(Char::isDigit) }, "位数") }
                item { SecondaryTextField(algorithm, { algorithm = it }, "算法") }
            }
            if (otpType == VaultOtpType.HOTP) {
                item { SecondaryTextField(counter, { counter = it.filter(Char::isDigit) }, "计数器") }
            }
            if (otpType == VaultOtpType.MOTP || otpType == VaultOtpType.YANDEX) {
                item { SecondaryTextField(pin, { pin = it }, "PIN") }
            }
            if (otpType == VaultOtpType.STEAM) {
                item {
                    SecondaryEditorSection(
                        title = "Steam Guard",
                        subtitle = "可从 maFile 或已备份的 Steam Guard 信息中填写；敏感字段会加密保存。",
                    ) {
                        SecondaryTextField(steamDeviceId, { steamDeviceId = it }, "设备 ID")
                        SecondaryTextField(steamSerialNumber, { steamSerialNumber = it }, "序列号")
                        SecondaryTextField(steamRevocationCode, { steamRevocationCode = it }, "撤销码")
                        SecondaryTextField(steamSharedSecretBase64, { steamSharedSecretBase64 = it }, "共享密钥（Base64）")
                        SecondaryTextField(steamIdentitySecret, { steamIdentitySecret = it }, "身份密钥")
                        SecondaryTextField(steamFingerprint, { steamFingerprint = it }, "指纹")
                        SecondaryTextField(steamTokenGid, { steamTokenGid = it }, "Token GID")
                    }
                }
            }
        }
    }
}
