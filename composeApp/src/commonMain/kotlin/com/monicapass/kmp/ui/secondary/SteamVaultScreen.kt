package com.monicapass.kmp.ui.secondary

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
                item("unavailable") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Steam ${selectedSection.label}暂不可用", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Android 版通过 Steam Web API 和已授权设备会话提供此功能。当前 KMP 只保存并生成 Steam Guard 验证码，未伪造确认、库存或市场操作。",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text("请先在加密保险库中保存 Steam Guard 项目；后续接入真实 Steam 会话后再启用此页。", color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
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
                    SteamDetailRow("账户名", data.accountName, clipboard, scope)
                    SteamDetailRow("撤销码", if (sensitiveVisible) data.steamRevocationCode else data.steamRevocationCode.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("共享密钥", if (sensitiveVisible) data.steamSharedSecretBase64 else data.steamSharedSecretBase64.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
                    SteamDetailRow("身份密钥", if (sensitiveVisible) data.steamIdentitySecret else data.steamIdentitySecret.takeIf(String::isNotBlank)?.let { "••••••••" }.orEmpty(), clipboard, scope, allowCopy = sensitiveVisible)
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
            Text("确认请求、库存和市场需要真实 Steam 会话；当前页面只启用本地 Steam Guard 生成。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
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
