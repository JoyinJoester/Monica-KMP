package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalUriHandler
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.domain.PasswordSecurityIssue
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.analyzePasskeys
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.generateCustomMaterialColorScheme
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.sync.OneDriveConnection
import com.monicapass.kmp.sync.WebDavConnection
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class PasswordAction {
    RESTORE_BACKUP, IMPORT_KEEPASS, EXPORT_KEEPASS, IMPORT_MONICA_MIGRATION,
    DOWNLOAD_WEBDAV, DOWNLOAD_ONEDRIVE, ENABLE_BIOMETRIC,
}

private enum class SettingsPage(val label: StringResource) {
    SECURITY(Res.string.master_password_and_locking),
    PERMISSIONS(Res.string.settings_page_permissions),
    PASSKEY(Res.string.settings_page_passkey),
    SYNC(Res.string.settings_page_sync),
    AUTOFILL(Res.string.autofill),
    DATA(Res.string.settings_page_data),
    TRASH(Res.string.settings_page_trash),
    CATEGORIES(Res.string.settings_page_categories),
    APPEARANCE(Res.string.settings_page_appearance),
    THEME(Res.string.theme),
    COLOR_SCHEME(Res.string.settings_page_color_scheme),
    CUSTOM_COLOR(Res.string.settings_page_custom_color),
    LANGUAGE(Res.string.language),
    NAVIGATION(Res.string.settings_page_navigation),
    EXTENSIONS(Res.string.settings_page_extensions),
    PAGE_CUSTOMIZATION(Res.string.settings_page_page_customization),
    PASSWORD_LIST_CUSTOMIZATION(Res.string.settings_page_password_list_customization),
    PASSWORD_CARD_CUSTOMIZATION(Res.string.settings_page_password_card_customization),
    AUTHENTICATOR_CARD_CUSTOMIZATION(Res.string.settings_page_authenticator_card_customization),
    PASSWORD_FIELD_CUSTOMIZATION(Res.string.settings_page_password_field_customization),
    ICON_SETTINGS(Res.string.settings_page_icon_settings),
    ABOUT(Res.string.about),
    PREVIEW(Res.string.settings_page_preview),
    DEVELOPER(Res.string.settings_page_developer),
}

private data class TrashTarget(val id: String, val title: String, val secureItem: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: VaultAppState,
    modifier: Modifier = Modifier,
) {
    var importMode by remember { mutableStateOf(PortableImportMode.MERGE) }
    var selectedPage by remember { mutableStateOf<SettingsPage?>(null) }
    var settingsPageHistory by remember { mutableStateOf<List<SettingsPage>>(emptyList()) }
    val settingsScrollStates = remember { mutableMapOf<SettingsPage?, ScrollState>() }
    var settingsQuery by remember { mutableStateOf("") }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showSecurityDetails by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showClipboardDialog by remember { mutableStateOf(false) }
    var trashTarget by remember { mutableStateOf<TrashTarget?>(null) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var newCategoryName by remember { mutableStateOf("") }
    var passwordAction by remember { mutableStateOf<PasswordAction?>(null) }
    val uriHandler = LocalUriHandler.current
    var webDavEndpoint by remember { mutableStateOf("") }
    var webDavUsername by remember { mutableStateOf("") }
    var webDavPassword by remember { mutableStateOf("") }
    var oneDriveToken by remember { mutableStateOf("") }
    var backupIntervalHours by remember(state.scheduledBackupSettings.intervalHours) {
        mutableStateOf(state.scheduledBackupSettings.intervalHours.coerceIn(1, 168))
    }
    var backupWifiOnly by remember(state.scheduledBackupSettings.wifiOnly) {
        mutableStateOf(state.scheduledBackupSettings.wifiOnly)
    }
    val passkeyDiagnostics = remember(state.passkeys, state.entries) {
        analyzePasskeys(state.passkeys, state.entries)
    }
    val currentSettingsScrollState = remember(selectedPage) {
        settingsScrollStates.getOrPut(selectedPage) { ScrollState(initial = 0) }
    }

    fun navigateToSettingsPage(page: SettingsPage) {
        if (page == selectedPage) return
        selectedPage?.let { current -> settingsPageHistory = settingsPageHistory + current }
        selectedPage = page
    }

    fun navigateBackInSettings() {
        selectedPage = settingsPageHistory.lastOrNull()
        settingsPageHistory = settingsPageHistory.dropLast(1)
    }

    if (selectedPage == SettingsPage.CUSTOM_COLOR) {
        CustomColorSettingsScreen(
            state = state,
            onNavigateBack = { navigateBackInSettings() },
            modifier = modifier,
        )
        return
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selectedPage != null) {
                        IconButton(onClick = { navigateBackInSettings() }) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = "返回")
                        }
                    }
                    Text(
                        if (selectedPage == null) {
                            stringResource(Res.string.settings)
                        } else if (selectedPage == SettingsPage.LANGUAGE) {
                            stringResource(Res.string.language)
                        } else {
                            selectedPage?.let { stringResource(it.label) }.orEmpty()
                        },
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (selectedPage == null) {
                        IconButton(onClick = { showSecurityDetails = true }) {
                            Icon(MonicaIcons.Field.security, contentDescription = "密码安全分析", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (state.exchangeBusy) CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier.fillMaxSize().padding(paddingValues).verticalScroll(currentSettingsScrollState),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (selectedPage == null) 0.dp else 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (selectedPage == null) {
                OutlinedTextField(
                    value = settingsQuery,
                    onValueChange = { settingsQuery = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true,
                    shape = MaterialTheme.shapes.extraLarge,
                    leadingIcon = { Icon(MonicaIcons.Action.search, contentDescription = null) },
                    trailingIcon = if (settingsQuery.isNotEmpty()) {
                        { IconButton(onClick = { settingsQuery = "" }) { Icon(MonicaIcons.Action.clear, contentDescription = stringResource(Res.string.settings_search_clear)) } }
                    } else null,
                    placeholder = { Text(stringResource(Res.string.settings_search_hint)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.12f),
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    ),
                )

                SettingsOverview(
                    state = state,
                    query = settingsQuery,
                    onSelect = { page ->
                        if (page == SettingsPage.LANGUAGE) {
                            showLanguageDialog = true
                        } else {
                            navigateToSettingsPage(page)
                        }
                    },
                    onSecurityAnalysis = { showSecurityDetails = true },
                )
            }

            if (selectedPage == SettingsPage.THEME) {
                Text("主题", style = MaterialTheme.typography.titleMedium)
                Text(
                    "选择应用在 Windows 上使用的颜色模式。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VaultThemeMode.entries.forEach { mode ->
                    SettingsDetailItem(
                        icon = MonicaIcons.Navigation.settings,
                        title = when (mode) {
                            VaultThemeMode.SYSTEM -> "跟随系统"
                            VaultThemeMode.LIGHT -> "浅色"
                            VaultThemeMode.DARK -> "深色"
                        },
                        subtitle = if (state.themeMode == mode) "当前使用" else "",
                        onClick = { state.updateThemeMode(mode) },
                        trailing = {
                            if (state.themeMode == mode) Icon(MonicaIcons.Action.check, contentDescription = "已选择", tint = MaterialTheme.colorScheme.primary)
                        },
                    )
                }
            }

            if (selectedPage == SettingsPage.NAVIGATION) {
                Text("底部导航可见项目", style = MaterialTheme.typography.titleMedium)
                Text(
                    "与 Android 版相同，可调整页面是否显示和排列顺序；设置页始终保留。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.navigationDestinationOptions
                    .filterNot { it == VaultDestination.SETTINGS }
                    .forEach { destination ->
                        val visibleOrder = state.visibleDestinations.filterNot { it == VaultDestination.SETTINGS }
                        val position = visibleOrder.indexOf(destination)
                        NavigationPreferenceRow(
                            destination = destination,
                            label = destinationLabel(destination),
                            enabled = destination in state.visibleDestinations,
                            canMoveUp = position > 0,
                            canMoveDown = position >= 0 && position < visibleOrder.lastIndex,
                            onCheckedChange = { state.setDestinationVisible(destination, it) },
                            onMoveUp = { state.moveDestination(destination, -1) },
                            onMoveDown = { state.moveDestination(destination, 1) },
                        )
                    }
            }

            if (selectedPage == SettingsPage.CATEGORIES) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("分类管理", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "删除分类不会删除项目，只会将关联项目移回未分类。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = { newCategoryName = ""; showCategoryDialog = true }) {
                        Icon(MonicaIcons.Action.add, contentDescription = null)
                        Text("新建分类")
                    }
                }
                if (state.categoryRecords.isEmpty()) {
                    SecondarySettingsEmpty("暂无自定义分类")
                } else {
                    state.categoryRecords.forEach { category ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(MonicaIcons.Action.folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(category.name, modifier = Modifier.weight(1f).padding(start = 12.dp))
                            TextButton(onClick = { state.deleteCategory(category.id) }) {
                                Icon(MonicaIcons.Action.delete, contentDescription = null)
                                Text("删除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }

            if (selectedPage in setOf(SettingsPage.PERMISSIONS, SettingsPage.AUTOFILL)) {
                Text("平台能力", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (selectedPage == SettingsPage.AUTOFILL) {
                        "Android 使用系统 Autofill Service；Windows 使用本地浏览器扩展桥接。这里仅显示实际连接状态。"
                    } else {
                        "Android 的系统权限页不能直接复用到 Windows；这里显示当前平台真实可用的能力。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CapabilitySettingsRow(
                    title = "系统身份验证",
                    detail = if (state.biometricAvailable) {
                        if (state.biometricEnabled) "Windows Hello 已启用" else "Windows Hello 可用，尚未为保险库启用"
                    } else "当前平台不可用",
                    available = state.biometricAvailable,
                    actionLabel = "安全设置",
                    onAction = { navigateToSettingsPage(SettingsPage.SECURITY) },
                )
                CapabilitySettingsRow(
                    title = "截图保护",
                    detail = if (state.screenshotProtectionEnabled) "窗口已从 Windows 屏幕捕获中排除" else "允许系统截图和窗口捕获",
                    available = state.screenshotProtectionEnabled,
                    actionLabel = "安全设置",
                    onAction = { navigateToSettingsPage(SettingsPage.SECURITY) },
                )
                CapabilitySettingsRow(
                    title = "二维码扫描",
                    detail = if (state.qrScanAvailable) "可扫描 TOTP/HOTP 二维码" else "Windows 当前没有可用扫描器",
                    available = state.qrScanAvailable,
                    actionLabel = "验证器",
                    onAction = { state.selectDestination(VaultDestination.AUTHENTICATOR) },
                )
                CapabilitySettingsRow(
                    title = "自动加密备份",
                    detail = if (state.scheduledBackupAvailable) "平台后台任务可用" else "当前平台只支持手动备份",
                    available = state.scheduledBackupAvailable,
                    actionLabel = "同步设置",
                    onAction = { navigateToSettingsPage(SettingsPage.SYNC) },
                )
                CapabilitySettingsRow(
                    title = "SSH 密钥生成",
                    detail = if (state.sshKeyGenerationAvailable) "支持 Ed25519 与 RSA" else "当前平台不可用",
                    available = state.sshKeyGenerationAvailable,
                    actionLabel = "生成器",
                    onAction = { state.selectDestination(VaultDestination.GENERATOR) },
                )
                CapabilitySettingsRow(
                    title = "应用发现",
                    detail = if (state.appDiscoveryAvailable) "可发现本机应用标识" else "当前平台不可用",
                    available = state.appDiscoveryAvailable,
                )
                CapabilitySettingsRow(
                    title = "网站图标发现",
                    detail = if (state.faviconDiscoveryAvailable) "可按网站查找图标" else "当前平台不可用",
                    available = state.faviconDiscoveryAvailable,
                )
                CapabilitySettingsRow(
                    title = "浏览器自动填充桥接",
                    detail = if (state.browserBridgeCapability.available) {
                        "回环服务 ${state.browserBridgeCapability.loopbackEndpoint} 正在运行 · 允许 ${state.browserBridgeCapability.allowedOriginCount} 个扩展来源 · 保险库锁定时拒绝读取"
                    } else {
                        "当前平台未启动桌面浏览器桥接"
                    },
                    available = state.browserBridgeCapability.available,
                )
            }

            if (selectedPage == SettingsPage.PASSKEY) {
                Text("Passkey 设置", style = MaterialTheme.typography.titleLarge)
                Text(
                    "与 Android 原版相同，这里只显示真实保存的凭据元数据和当前平台能力。Windows 不会向应用导出平台私钥。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CapabilitySettingsRow(
                    title = "平台凭据保护",
                    detail = if (state.biometricAvailable) "Windows Hello 可用于保护保险库和平台凭据" else "当前系统未报告 Windows Hello 能力",
                    available = state.biometricAvailable,
                    actionLabel = "安全设置",
                    onAction = { navigateToSettingsPage(SettingsPage.SECURITY) },
                )
                CapabilitySettingsRow(
                    title = "已保存的 Passkey",
                    detail = "${passkeyDiagnostics.total} 条 · ${passkeyDiagnostics.completeMetadata} 条元数据完整",
                    available = passkeyDiagnostics.total > 0 && passkeyDiagnostics.completeMetadata == passkeyDiagnostics.total,
                    actionLabel = "管理",
                    onAction = { state.selectDestination(VaultDestination.PASSKEY) },
                )
                CapabilitySettingsRow(
                    title = "平台密钥引用",
                    detail = "${passkeyDiagnostics.platformKeyReferences}/${passkeyDiagnostics.total} 条记录了引用；Windows 当前只能验证引用字段，不能导出或探测私钥内容",
                    available = passkeyDiagnostics.total > 0 && passkeyDiagnostics.platformKeyReferences == passkeyDiagnostics.total,
                )
                CapabilitySettingsRow(
                    title = "密码绑定",
                    detail = "${passkeyDiagnostics.boundPasswords} 条有效绑定 · ${passkeyDiagnostics.orphanedBindings} 条失效绑定",
                    available = passkeyDiagnostics.orphanedBindings == 0,
                )
                CapabilitySettingsRow(
                    title = "备份与引用模式",
                    detail = "${passkeyDiagnostics.backedUp} 条标记为已备份 · ${passkeyDiagnostics.referencesOnly} 条仅保存外部引用",
                    available = true,
                )
                CapabilitySettingsRow(
                    title = "同步范围",
                    detail = "同步公开凭据、站点、用户、分类和绑定关系；平台私钥始终留在系统凭据存储中",
                    available = true,
                )
                CapabilitySettingsRow(
                    title = "导入兼容性",
                    detail = "Bitwarden 导入不会伪造不可恢复的私钥；缺少平台密钥的记录不会显示为可用凭据",
                    available = true,
                    actionLabel = "数据导入",
                    onAction = { navigateToSettingsPage(SettingsPage.DATA) },
                )
            }

            if (selectedPage == SettingsPage.DATA) {
              Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("导入方式", style = MaterialTheme.typography.titleMedium)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        PortableImportMode.MERGE to "合并",
                        PortableImportMode.REPLACE to "替换",
                    ).forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = importMode == mode,
                            onClick = { importMode = mode },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            enabled = !state.exchangeBusy,
                        ) { Text(label) }
                    }
                }
                if (importMode == PortableImportMode.REPLACE) {
                    Text(
                        "替换会删除当前保险库中的现有数据。",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
              }

              HorizontalDivider()
              ExchangeSection(
                title = "Monica 加密备份",
                detail = "完整保险库，使用主密码认证",
                importLabel = "恢复",
                exportLabel = "备份",
                busy = state.exchangeBusy,
                onImport = { passwordAction = PasswordAction.RESTORE_BACKUP },
                onExport = state::exportEncryptedBackup,
            )
              ExchangeSection(
                title = "Monica Android 迁移",
                detail = "支持旧版 Monica CSV，或密码认证的 MONICAM1 / MDBX-1 迁移包",
                importLabel = "选择文件",
                exportLabel = null,
                busy = state.exchangeBusy,
                onImport = { passwordAction = PasswordAction.IMPORT_MONICA_MIGRATION },
                onExport = {},
            )
              ExchangeSection(
                title = "Portable JSON",
                detail = "完整领域数据，明文格式",
                busy = state.exchangeBusy,
                onImport = { state.importPortableJson(importMode) },
                onExport = state::exportPortableJson,
            )
              ExchangeSection(
                title = "密码 CSV",
                detail = "通用密码字段，明文格式",
                busy = state.exchangeBusy,
                onImport = { state.importPasswordCsv(importMode) },
                onExport = state::exportPasswordCsv,
            )
              ExchangeSection(
                title = "KeePass KDBX4",
                detail = "密码、验证器、笔记、钱包及 Passkey 元数据",
                busy = state.exchangeBusy,
                onImport = { passwordAction = PasswordAction.IMPORT_KEEPASS },
                onExport = { passwordAction = PasswordAction.EXPORT_KEEPASS },
            )
              ExchangeSection(
                title = "Bitwarden JSON",
                detail = "登录、验证器、笔记、银行卡和身份信息",
                importLabel = "导入",
                exportLabel = null,
                busy = state.exchangeBusy,
                onImport = { state.importBitwarden(importMode) },
                onExport = {},
              )
            }

            if (selectedPage == SettingsPage.TRASH) {
                val deletedEntries = state.entries.filter { it.isDeleted }
                val deletedSecureItems = state.secureItems.filter { it.isDeleted }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("回收站", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "共 ${deletedEntries.size + deletedSecureItems.size} 项。恢复会保留原始分类和字段。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = { showEmptyTrashConfirm = true },
                        enabled = deletedEntries.isNotEmpty() || deletedSecureItems.isNotEmpty(),
                    ) {
                        Icon(MonicaIcons.Action.delete, contentDescription = null)
                        Text("清空", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (deletedEntries.isEmpty() && deletedSecureItems.isEmpty()) {
                    SecondarySettingsEmpty("回收站为空")
                }
                deletedEntries.forEach { entry ->
                    TrashSettingsRow(
                        title = entry.title,
                        detail = "密码 · ${entry.username.ifBlank { entry.website.ifBlank { "未填写账户" } }}",
                        onRestore = { state.restoreDeletedEntry(entry.id) },
                        onDelete = { trashTarget = TrashTarget(entry.id, entry.title, false) },
                    )
                }
                deletedSecureItems.forEach { item ->
                    TrashSettingsRow(
                        title = item.title,
                        detail = item.itemType.name,
                        onRestore = { state.restoreDeletedSecureItem(item.id) },
                        onDelete = { trashTarget = TrashTarget(item.id, item.title, true) },
                    )
                }
            }

            if (selectedPage == SettingsPage.SECURITY) {
              SettingsDetailItem(
                  icon = MonicaIcons.Field.security,
                  title = "截图保护",
                  subtitle = if (state.screenshotProtectionEnabled) "已阻止常规截图和窗口捕获" else "允许系统截图和窗口捕获",
                  onClick = { state.updateScreenshotProtectionEnabled(!state.screenshotProtectionEnabled) },
                  trailing = {
                      Switch(
                          checked = state.screenshotProtectionEnabled,
                          onCheckedChange = state::updateScreenshotProtectionEnabled,
                      )
                  },
              )
              SettingsDetailItem(
                  icon = MonicaIcons.Field.biometric,
                  title = "生物识别解锁",
                  subtitle = when {
                      !state.biometricAvailable -> "当前设备不可用"
                      state.biometricEnabled -> "当前设备已注册"
                      else -> "使用系统生物识别或设备凭据"
                  },
                  enabled = state.biometricAvailable && !state.exchangeBusy,
                  onClick = {
                      if (state.biometricEnabled) state.disableBiometric() else passwordAction = PasswordAction.ENABLE_BIOMETRIC
                  },
                  trailing = {
                      Switch(
                          checked = state.biometricEnabled,
                          enabled = state.biometricAvailable && !state.exchangeBusy,
                          onCheckedChange = { enabled ->
                              if (enabled) passwordAction = PasswordAction.ENABLE_BIOMETRIC else state.disableBiometric()
                          },
                      )
                  },
              )
              SettingsDetailItem(
                  icon = MonicaIcons.Action.sync,
                  title = "自动锁定",
                  subtitle = autoLockLabel(state.autoLockSeconds),
                  onClick = { showAutoLockDialog = true },
              )
              SettingsDetailItem(
                  icon = MonicaIcons.Action.copy,
                  title = "敏感剪贴板清除",
                  subtitle = clipboardClearLabel(state.clipboardClearSeconds),
                  onClick = { showClipboardDialog = true },
              )
              OutlinedButton(
                  onClick = state::lock,
                  enabled = !state.exchangeBusy,
                  modifier = Modifier.align(Alignment.End).padding(top = 8.dp),
              ) {
                  Icon(MonicaIcons.Navigation.passwords, contentDescription = null)
                  Spacer(Modifier.padding(4.dp))
                  Text("锁定保险库")
              }
            }

            if (selectedPage == SettingsPage.SYNC) {
              SettingsSectionCard("WebDAV", "通过 HTTPS 远端保存完整加密保险库") {
                OutlinedTextField(
                    value = webDavEndpoint,
                    onValueChange = { webDavEndpoint = it },
                    label = { Text("WebDAV HTTPS 地址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.exchangeBusy,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = webDavUsername, onValueChange = { webDavUsername = it }, label = { Text("用户名") }, singleLine = true, modifier = Modifier.weight(1f), enabled = !state.exchangeBusy)
                    OutlinedTextField(value = webDavPassword, onValueChange = { webDavPassword = it }, label = { Text("密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.weight(1f), enabled = !state.exchangeBusy)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { passwordAction = PasswordAction.DOWNLOAD_WEBDAV }, enabled = !state.exchangeBusy && webDavEndpoint.isNotBlank() && webDavUsername.isNotBlank()) {
                        Icon(MonicaIcons.Action.importFile, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("下载并恢复")
                    }
                    Button(onClick = { state.uploadWebDav(WebDavConnection(webDavEndpoint, webDavUsername, webDavPassword)) }, enabled = !state.exchangeBusy && webDavEndpoint.isNotBlank() && webDavUsername.isNotBlank()) {
                        Icon(MonicaIcons.Action.exportFile, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("上传备份")
                    }
                }
              }

              SettingsSectionCard("OneDrive", "使用 Microsoft Graph 保存完整加密保险库") {
                OutlinedTextField(
                    value = oneDriveToken,
                    onValueChange = { oneDriveToken = it },
                    label = { Text("Graph 访问令牌") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.exchangeBusy,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { passwordAction = PasswordAction.DOWNLOAD_ONEDRIVE }, enabled = !state.exchangeBusy && oneDriveToken.isNotBlank()) {
                        Icon(MonicaIcons.Action.importFile, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("下载并恢复")
                    }
                    Button(onClick = { state.uploadOneDrive(OneDriveConnection(oneDriveToken)) }, enabled = !state.exchangeBusy && oneDriveToken.isNotBlank()) {
                        Icon(MonicaIcons.Action.exportFile, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("上传备份")
                    }
                }
              }

              if (state.scheduledBackupAvailable) {
                SettingsSectionCard("自动加密备份", "Windows 后台按计划上传；保险库内容始终先在本地加密") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(6L, 12L, 24L).forEachIndexed { index, hours ->
                        SegmentedButton(
                            selected = backupIntervalHours == hours,
                            onClick = { backupIntervalHours = hours },
                            shape = SegmentedButtonDefaults.itemShape(index, 3),
                            label = { Text("${hours}小时") },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = backupWifiOnly,
                        onCheckedChange = { backupWifiOnly = it },
                    )
                    Text("仅非计费网络")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            state.enableScheduledWebDav(
                                WebDavConnection(webDavEndpoint, webDavUsername, webDavPassword),
                                backupIntervalHours,
                                backupWifiOnly,
                            )
                        },
                        enabled = !state.exchangeBusy && webDavEndpoint.isNotBlank() && webDavUsername.isNotBlank(),
                    ) { Text("WebDAV") }
                    Button(
                        onClick = {
                            state.enableScheduledOneDrive(
                                OneDriveConnection(oneDriveToken),
                                backupIntervalHours,
                                backupWifiOnly,
                            )
                        },
                        enabled = !state.exchangeBusy && oneDriveToken.isNotBlank(),
                    ) { Text("OneDrive") }
                }
                if (state.scheduledBackupSettings.enabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = state::runScheduledBackupNow,
                            enabled = !state.exchangeBusy,
                        ) {
                            Icon(MonicaIcons.Action.sync, contentDescription = null)
                            Spacer(Modifier.padding(3.dp))
                            Text("立即运行")
                        }
                        TextButton(
                            onClick = state::disableScheduledBackup,
                            enabled = !state.exchangeBusy,
                        ) { Text("停用") }
                    }
                }
                }
              }
            }

            if (selectedPage == SettingsPage.COLOR_SCHEME) {
                Text("颜色方案", style = MaterialTheme.typography.titleMedium)
                Text(
                    "选择会立即应用，并加密保存在当前保险库中。方案名称与 Android 版保持一致。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val systemDarkTheme = isSystemInDarkTheme()
                val previewDarkTheme = when (state.themeMode) {
                    VaultThemeMode.SYSTEM -> systemDarkTheme
                    VaultThemeMode.LIGHT -> false
                    VaultThemeMode.DARK -> true
                }
                val customPreview = remember(state.customColorSeeds, previewDarkTheme) {
                    generateCustomMaterialColorScheme(previewDarkTheme, state.customColorSeeds)
                }
                VaultColorScheme.entries.forEach { scheme ->
                    ColorSchemeOptionCard(
                        scheme = scheme,
                        selected = state.colorScheme == scheme,
                        customColorSeeds = state.customColorSeeds,
                        customPreview = customPreview.takeIf { scheme == VaultColorScheme.CUSTOM },
                        onClick = {
                            if (scheme == VaultColorScheme.CUSTOM) {
                                navigateToSettingsPage(SettingsPage.CUSTOM_COLOR)
                            } else {
                                state.updateColorScheme(scheme)
                            }
                        },
                    )
                }
            }

            if (selectedPage == SettingsPage.LANGUAGE) {
                LanguageSettingsContent(
                    currentLanguage = state.language,
                    onLanguageSelected = state::updateLanguage,
                )
            }

            if (selectedPage == SettingsPage.EXTENSIONS) {
                ExtensionsSettingsContent(
                    state = state,
                    onClipboardClick = { showClipboardDialog = true },
                    onOpenPasswordCard = { navigateToSettingsPage(SettingsPage.PASSWORD_CARD_CUSTOMIZATION) },
                    onOpenAuthenticatorCard = { navigateToSettingsPage(SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION) },
                )
            }

            if (selectedPage == SettingsPage.PAGE_CUSTOMIZATION) {
                PageCustomizationOverviewContent(
                    onOpenPasswordList = { navigateToSettingsPage(SettingsPage.PASSWORD_LIST_CUSTOMIZATION) },
                    onOpenPasswordCard = { navigateToSettingsPage(SettingsPage.PASSWORD_CARD_CUSTOMIZATION) },
                    onOpenAuthenticatorCard = { navigateToSettingsPage(SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION) },
                    onOpenPasswordFields = { navigateToSettingsPage(SettingsPage.PASSWORD_FIELD_CUSTOMIZATION) },
                    onOpenIcons = { navigateToSettingsPage(SettingsPage.ICON_SETTINGS) },
                )
            }

            if (selectedPage == SettingsPage.PASSWORD_LIST_CUSTOMIZATION) PasswordListCustomizationContent(state)
            if (selectedPage == SettingsPage.PASSWORD_CARD_CUSTOMIZATION) PasswordCardCustomizationContent(state)
            if (selectedPage == SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION) AuthenticatorCardCustomizationContent(state)
            if (selectedPage == SettingsPage.PASSWORD_FIELD_CUSTOMIZATION) PasswordFieldCustomizationContent(state)
            if (selectedPage == SettingsPage.ICON_SETTINGS) IconSettingsContent(state)

            if (selectedPage == SettingsPage.ABOUT) {
                SettingsSectionCard("Monica KMP", "基于 Monica for Android 改造的跨平台保险库") {
                    SettingsAboutRow("平台", "Windows Desktop / Compose Multiplatform")
                    SettingsAboutRow("版本", "开发构建")
                    SettingsAboutRow("数据保护", "本地加密保险库；敏感剪贴板支持定时清除")
                    SettingsAboutRow("色彩引擎", "MaterialKolor / Material Color Utilities（MIT）")
                    SettingsAboutRow("源项目", "github.com/Monica-Pass/Monica")
                }
                SettingsSectionCard("开源与许可") {
                    Text("KMP 版本沿用原项目的数据模型和交互基线；第三方组件许可随分发包提供。", style = MaterialTheme.typography.bodyMedium)
                }
                SettingsSectionCard(
                    title = stringResource(Res.string.update_check_title),
                    subtitle = stringResource(Res.string.update_check_subtitle),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = state::checkForUpdates,
                            enabled = state.updateDeliveryAvailable &&
                                state.updateCheckStatus != VaultAppState.UpdateCheckStatus.CHECKING,
                        ) {
                            if (state.updateCheckStatus == VaultAppState.UpdateCheckStatus.CHECKING) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text(stringResource(Res.string.update_check_title))
                            }
                        }
                        state.updateRelease?.let { release ->
                            TextButton(onClick = { runCatching { uriHandler.openUri(release.releaseUrl) } }) {
                                Text(stringResource(Res.string.update_check_open_release))
                            }
                        }
                    }
                    when (state.updateCheckStatus) {
                        VaultAppState.UpdateCheckStatus.CHECKING ->
                            Text(stringResource(Res.string.update_check_checking), style = MaterialTheme.typography.bodySmall)
                        VaultAppState.UpdateCheckStatus.AVAILABLE -> {
                            val release = state.updateRelease
                            Text(stringResource(Res.string.update_check_update_available_title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(Res.string.update_check_current_version, release?.currentVersion.orEmpty()), style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(Res.string.update_check_latest_version, release?.latestVersion.orEmpty()), style = MaterialTheme.typography.bodySmall)
                            release?.releaseNotes?.let { notes ->
                                Text(notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        VaultAppState.UpdateCheckStatus.UP_TO_DATE ->
                            Text(stringResource(Res.string.update_check_no_update_message), style = MaterialTheme.typography.bodySmall)
                        VaultAppState.UpdateCheckStatus.FAILED ->
                            Text(
                                stringResource(Res.string.update_check_failed_message, state.updateCheckError.orEmpty()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        VaultAppState.UpdateCheckStatus.IDLE -> Unit
                    }
                }
            }

            if (selectedPage == SettingsPage.PREVIEW) {
                Text("预览功能", style = MaterialTheme.typography.titleMedium)
                CapabilitySettingsRow(
                    title = "密码库 V2",
                    detail = "聚合显示密码、验证器、钱包、笔记和 Passkey",
                    available = true,
                    actionLabel = "打开",
                    onAction = { state.selectDestination(VaultDestination.VAULT_V2) },
                )
                CapabilitySettingsRow(
                    title = "桌面浏览器桥接",
                    detail = if (state.browserBridgeCapability.available) "已运行" else "当前构建未启动",
                    available = state.browserBridgeCapability.available,
                )
                CapabilitySettingsRow(
                    title = "Steam 网络操作",
                    detail = state.secureItems.count { state.steamSession(it.id)?.hasCommunitySession == true }
                        .takeIf { it > 0 }
                        ?.let { "已配置 $it 个社区会话；确认、库存、报价、历史和挂单读取可用" }
                        ?: "网络引擎已接入；编辑 Steam Guard 项目并配置真实社区会话后启用",
                    available = state.secureItems.any { state.steamSession(it.id)?.hasCommunitySession == true },
                    actionLabel = "打开",
                    onAction = { state.selectDestination(VaultDestination.STEAM) },
                )
            }

            if (selectedPage == SettingsPage.DEVELOPER) {
                Text("运行状态", style = MaterialTheme.typography.titleMedium)
                CapabilitySettingsRow("保险库", "已解锁 · ${state.entries.size} 个密码条目", state.isUnlocked)
                CapabilitySettingsRow("安全项目", "${state.secureItems.size} 项", true)
                CapabilitySettingsRow("Passkey 元数据", "${state.passkeys.size} 条", true)
                CapabilitySettingsRow(
                    "浏览器桥接",
                    state.browserBridgeCapability.loopbackEndpoint.ifBlank { "未配置" },
                    state.browserBridgeCapability.available,
                )
                Text(
                    "开发者页只展示真实运行状态，不提供关闭密码校验等会降低保险库安全性的开关。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    }

    if (showLanguageDialog) {
        LanguageSelectionDialog(
            currentLanguage = state.language,
            onLanguageSelected = { language ->
                state.updateLanguage(language)
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showAutoLockDialog) {
        AlertDialog(
            onDismissRequest = { showAutoLockDialog = false },
            title = { Text("自动锁定") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(30 to "30 秒", 60 to "1 分钟", 300 to "5 分钟", 900 to "15 分钟").forEach { (seconds, label) ->
                        TextButton(
                            onClick = {
                                state.updateAutoLockSeconds(seconds)
                                showAutoLockDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label)
                                if (state.autoLockSeconds == seconds) Icon(MonicaIcons.Action.check, contentDescription = "已选择")
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAutoLockDialog = false }) { Text("取消") } },
        )
    }

    if (showClipboardDialog) {
        AlertDialog(
            onDismissRequest = { showClipboardDialog = false },
            title = { Text("敏感剪贴板清除") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0 to "不自动清除", 10 to "10 秒", 20 to "20 秒", 30 to "30 秒", 60 to "1 分钟")
                        .forEach { (seconds, label) ->
                        TextButton(
                            onClick = {
                                state.updateClipboardClearSeconds(seconds)
                                showClipboardDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label)
                                if (state.clipboardClearSeconds == seconds) Icon(MonicaIcons.Action.check, contentDescription = "已选择")
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showClipboardDialog = false }) { Text("取消") } },
        )
    }

    passwordAction?.let { action ->
        PasswordActionDialog(
            action = action,
            onDismiss = { passwordAction = null },
            onConfirm = { password ->
                passwordAction = null
                when (action) {
                    PasswordAction.RESTORE_BACKUP -> state.restoreEncryptedBackup(password)
                    PasswordAction.IMPORT_KEEPASS -> state.importKeePass(password, importMode)
                    PasswordAction.EXPORT_KEEPASS -> state.exportKeePass(password)
                    PasswordAction.IMPORT_MONICA_MIGRATION -> state.previewMonicaAndroidMigration(password, importMode)
                    PasswordAction.DOWNLOAD_WEBDAV -> state.downloadWebDav(
                        WebDavConnection(webDavEndpoint, webDavUsername, webDavPassword),
                        password,
                    )
                    PasswordAction.DOWNLOAD_ONEDRIVE -> state.downloadOneDrive(OneDriveConnection(oneDriveToken), password)
                    PasswordAction.ENABLE_BIOMETRIC -> state.enableBiometric(password)
                }
            },
        )
    }

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("新建分类") },
            text = {
                OutlinedTextField(
                    value = newCategoryName,
                    onValueChange = { newCategoryName = it },
                    label = { Text("分类名称") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.saveCategory(newCategoryName)
                        showCategoryDialog = false
                    },
                    enabled = newCategoryName.isNotBlank(),
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showCategoryDialog = false }) { Text("取消") } },
        )
    }

    if (showSecurityDetails) {
        val report = state.passwordSecurityReport
        AlertDialog(
            onDismissRequest = { showSecurityDetails = false },
            title = { Text("密码安全分析") },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Text("得分 ${report.score} · 风险项 ${report.findings.size}", style = MaterialTheme.typography.titleMedium)
                    }
                    if (report.findings.isEmpty()) {
                        item { Text("当前没有发现风险密码。", color = MaterialTheme.colorScheme.primary) }
                    }
                    items(report.findings, key = { it.entryId }) { finding ->
                        TextButton(
                            onClick = {
                                state.select(finding.entryId)
                                state.selectDestination(VaultDestination.PASSWORDS)
                                showSecurityDetails = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(finding.title.ifBlank { "未命名" })
                                Text(
                                    finding.issues.joinToString(" · ") { issue ->
                                        when (issue) {
                                            PasswordSecurityIssue.WEAK -> "弱密码"
                                            PasswordSecurityIssue.REUSED -> "重复使用"
                                            PasswordSecurityIssue.STALE -> "长期未更新"
                                            PasswordSecurityIssue.INSECURE_WEBSITE -> "HTTP 网站"
                                        }
                                    },
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSecurityDetails = false }) { Text("关闭") } },
        )
    }

    trashTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { trashTarget = null },
            title = { Text("永久删除") },
            text = { Text("永久删除“${target.title}”？此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    if (target.secureItem) state.permanentlyDeleteSecureItem(target.id)
                    else state.permanentlyDeleteEntry(target.id)
                    trashTarget = null
                }) { Text("永久删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { trashTarget = null }) { Text("取消") } },
        )
    }

    if (showEmptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            title = { Text("清空回收站") },
            text = { Text("永久删除回收站中的所有密码、验证器、笔记和钱包项目？此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    state.emptyTrash()
                    showEmptyTrashConfirm = false
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showEmptyTrashConfirm = false }) { Text("取消") } },
        )
    }

    state.migrationPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = state::cancelMonicaAndroidMigration,
            title = { Text("确认迁移") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(preview.sourceName)
                    Text("密码 ${preview.passwordCount} 项，安全项 ${preview.secureItemCount} 项，Passkey ${preview.passkeyCount} 项")
                    Text(if (preview.authenticated) "文件已通过密码认证" else "这是明文 CSV，文件本身没有完整性保护")
                    if (preview.skippedItems.isNotEmpty()) {
                        Text(
                            "将跳过 ${preview.skippedItems.size} 项：" +
                                preview.skippedItems.take(3).joinToString("；") { "${it.title.ifBlank { it.itemType }}（${it.reason}）" },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = state::confirmMonicaAndroidMigration, enabled = !state.exchangeBusy) {
                    Text("确认导入")
                }
            },
            dismissButton = {
                TextButton(onClick = state::cancelMonicaAndroidMigration) { Text("取消") }
            },
        )
    }

    val resultMessage = state.exchangeError ?: state.exchangeMessage
    if (resultMessage != null) {
        AlertDialog(
            onDismissRequest = state::clearExchangeResult,
            title = { Text(if (state.exchangeError == null) "操作完成" else "操作失败") },
            text = { Text(resultMessage) },
            confirmButton = {
                TextButton(onClick = state::clearExchangeResult) { Text("确定") }
            },
        )
    }
}

@Composable
private fun LanguageSelectionDialog(
    currentLanguage: VaultLanguage,
    onLanguageSelected: (VaultLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.language)) },
        text = {
            Column {
                VaultLanguage.entries.forEach { language ->
                    LanguageOptionRow(
                        language = language,
                        selected = language == currentLanguage,
                        onClick = { onLanguageSelected(language) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.ok))
            }
        },
    )
}

@Composable
private fun LanguageSettingsContent(
    currentLanguage: VaultLanguage,
    onLanguageSelected: (VaultLanguage) -> Unit,
) {
    Text(stringResource(Res.string.language), style = MaterialTheme.typography.titleMedium)
    VaultLanguage.entries.forEach { language ->
        LanguageOptionRow(
            language = language,
            selected = language == currentLanguage,
            onClick = { onLanguageSelected(language) },
        )
    }
}

@Composable
private fun LanguageOptionRow(
    language: VaultLanguage,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
        )
        Spacer(Modifier.width(8.dp))
        TextButton(
            onClick = onClick,
            modifier = Modifier.weight(1f).height(48.dp),
        ) {
            Row(Modifier.fillMaxWidth()) {
                Text(languageDisplayName(language))
            }
        }
    }
}

@Composable
private fun languageDisplayName(language: VaultLanguage): String = stringResource(
    when (language) {
        VaultLanguage.SYSTEM -> Res.string.language_system
        VaultLanguage.ENGLISH -> Res.string.language_english
        VaultLanguage.CHINESE -> Res.string.language_chinese
        VaultLanguage.VIETNAMESE -> Res.string.language_vietnamese
        VaultLanguage.JAPANESE -> Res.string.language_japanese
        VaultLanguage.RUSSIAN -> Res.string.language_russian
    },
)

@Composable
private fun SettingsOverview(
    state: VaultAppState,
    query: String,
    onSelect: (SettingsPage) -> Unit,
    onSecurityAnalysis: () -> Unit,
) {
    val groups = listOf(
        Res.string.settings_group_security to listOf(SettingsPage.SECURITY, SettingsPage.PERMISSIONS),
        Res.string.settings_group_data to listOf(SettingsPage.SYNC, SettingsPage.AUTOFILL, SettingsPage.TRASH, SettingsPage.DATA),
        Res.string.settings_group_appearance to listOf(SettingsPage.THEME, SettingsPage.COLOR_SCHEME, SettingsPage.LANGUAGE, SettingsPage.NAVIGATION, SettingsPage.EXTENSIONS, SettingsPage.PAGE_CUSTOMIZATION),
        Res.string.settings_group_about to listOf(SettingsPage.ABOUT),
        Res.string.settings_group_developer to listOf(SettingsPage.PREVIEW, SettingsPage.DEVELOPER),
    )
    val normalized = query.trim()
    var visibleCount = 0
    val securityAnalysisTitle = stringResource(Res.string.security_analysis)
    val securityAnalysisSubtitle = stringResource(Res.string.security_analysis_description)
    if (normalized.isBlank() || securityAnalysisTitle.contains(normalized, ignoreCase = true) ||
        securityAnalysisSubtitle.contains(normalized, ignoreCase = true)
    ) {
        Card(
            onClick = onSecurityAnalysis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    MonicaIcons.Field.security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        securityAnalysisTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        securityAnalysisSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                    )
                }
                Icon(
                    MonicaIcons.Navigation.forward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        visibleCount++
    }
    groups.forEach { (title, pages) ->
        val visiblePages = pages.filter { page ->
            normalized.isBlank() || stringResource(page.label).contains(normalized, ignoreCase = true) ||
                settingsPageDescription(page, state).contains(normalized, ignoreCase = true) ||
                settingsPageSearchKeywords(page).contains(normalized, ignoreCase = true)
        }
        if (visiblePages.isNotEmpty()) {
            visibleCount += visiblePages.size
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 16.dp, start = 16.dp, bottom = 8.dp),
            )
            visiblePages.forEach { page ->
                SettingsOverviewItem(
                    icon = settingsPageIcon(page),
                    title = stringResource(page.label),
                    subtitle = if (page == SettingsPage.LANGUAGE) {
                        languageDisplayName(state.language)
                    } else {
                        settingsPageDescription(page, state)
                    },
                    onClick = { onSelect(page) },
                )
            }
        }
    }
    if (visibleCount == 0) {
        SecondarySettingsEmpty(stringResource(Res.string.settings_no_match))
    }
}

@Composable
private fun SettingsOverviewItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(MonicaIcons.Navigation.forward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun settingsPageIcon(page: SettingsPage): ImageVector = when (page) {
    SettingsPage.APPEARANCE -> MonicaIcons.Navigation.settings
    SettingsPage.THEME -> MonicaIcons.Navigation.settings
    SettingsPage.COLOR_SCHEME -> MonicaIcons.Field.security
    SettingsPage.CUSTOM_COLOR -> MonicaIcons.Field.security
    SettingsPage.LANGUAGE -> MonicaIcons.Field.website
    SettingsPage.NAVIGATION -> MonicaIcons.Navigation.home
    SettingsPage.EXTENSIONS -> MonicaIcons.Navigation.generator
    SettingsPage.PAGE_CUSTOMIZATION -> MonicaIcons.Action.grid
    SettingsPage.PASSWORD_LIST_CUSTOMIZATION -> MonicaIcons.Action.list
    SettingsPage.PASSWORD_CARD_CUSTOMIZATION -> MonicaIcons.Action.grid
    SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION -> MonicaIcons.Navigation.authenticator
    SettingsPage.PASSWORD_FIELD_CUSTOMIZATION -> MonicaIcons.Action.edit
    SettingsPage.ICON_SETTINGS -> MonicaIcons.Field.key
    SettingsPage.ABOUT -> MonicaIcons.Field.website
    SettingsPage.PREVIEW -> MonicaIcons.Navigation.generator
    SettingsPage.DEVELOPER -> MonicaIcons.Field.security
    SettingsPage.CATEGORIES -> MonicaIcons.Action.folder
    SettingsPage.PERMISSIONS -> MonicaIcons.Field.security
    SettingsPage.PASSKEY -> MonicaIcons.Navigation.passkey
    SettingsPage.SECURITY -> MonicaIcons.Navigation.passwords
    SettingsPage.AUTOFILL -> MonicaIcons.Field.key
    SettingsPage.DATA -> MonicaIcons.Action.importFile
    SettingsPage.TRASH -> MonicaIcons.Action.delete
    SettingsPage.SYNC -> MonicaIcons.Action.sync
}

private fun settingsPageDescription(page: SettingsPage, state: VaultAppState): String = when (page) {
    SettingsPage.APPEARANCE -> "主题、导航项目和顺序"
    SettingsPage.THEME -> when (state.themeMode) {
        VaultThemeMode.SYSTEM -> "跟随系统"
        VaultThemeMode.LIGHT -> "浅色"
        VaultThemeMode.DARK -> "深色"
    }
    SettingsPage.COLOR_SCHEME -> colorSchemeLabel(state.colorScheme)
    SettingsPage.CUSTOM_COLOR -> "五种 HCT 种子色"
    SettingsPage.LANGUAGE -> state.language.preferenceValue
    SettingsPage.NAVIGATION -> "显示项目和顺序"
    SettingsPage.EXTENSIONS -> "安全、显示、验证器与平台扩展"
    SettingsPage.PAGE_CUSTOMIZATION -> "密码列表、卡片、字段与图标"
    SettingsPage.PASSWORD_LIST_CUSTOMIZATION -> "聚合内容、快捷筛选和分类入口"
    SettingsPage.PASSWORD_CARD_CUSTOMIZATION -> "显示字段、验证器和堆叠规则"
    SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION -> "验证码、进度与卡片字段"
    SettingsPage.PASSWORD_FIELD_CUSTOMIZATION -> "系统字段和预设自定义字段"
    SettingsPage.ICON_SETTINGS -> "页面图标与无匹配图标策略"
    SettingsPage.ABOUT -> "版本、许可证和项目链接"
    SettingsPage.PREVIEW -> "实验能力状态"
    SettingsPage.DEVELOPER -> "诊断和平台调试信息"
    SettingsPage.CATEGORIES -> "${state.categoryRecords.size} 个自定义分类"
    SettingsPage.PERMISSIONS -> "Windows Hello、二维码、应用与图标发现"
    SettingsPage.PASSKEY -> "${state.passkeys.size} 条凭据元数据"
    SettingsPage.SECURITY -> "自动锁定、剪贴板与密码安全分析"
    SettingsPage.AUTOFILL -> if (state.browserBridgeCapability.available) "浏览器桥接已运行" else "桌面浏览器桥接未启动"
    SettingsPage.DATA -> "导入、导出与 Android 数据迁移"
    SettingsPage.TRASH -> "${state.entries.count { it.isDeleted } + state.secureItems.count { it.isDeleted }} 个已删除项目"
    SettingsPage.SYNC -> if (state.scheduledBackupSettings.enabled) "自动备份已启用" else "WebDAV、OneDrive 与计划备份"
}

private fun settingsPageSearchKeywords(page: SettingsPage): String = when (page) {
    SettingsPage.EXTENSIONS -> "剪贴板 自动清除 密码显示 智能去重 密码安全分析 滑动选择 验证器 临近过期 复制下一组验证码 Steam"
    SettingsPage.PAGE_CUSTOMIZATION -> "密码列表 快捷筛选 聚合 添加菜单 密码卡片 堆叠 分组 网站匹配 验证器卡片 进度条 预设字段 自定义字段 图标"
    SettingsPage.SECURITY -> "自动锁定 剪贴板 Windows Hello 生物识别 截图保护"
    SettingsPage.SYNC -> "WebDAV OneDrive 自动备份 计划备份"
    SettingsPage.DATA -> "导入 导出 Monica Android KeePass Bitwarden JSON CSV"
    SettingsPage.NAVIGATION -> "底部导航 排序 显示页面"
    SettingsPage.COLOR_SCHEME -> "配色 种子色 自定义颜色"
    SettingsPage.CUSTOM_COLOR -> "主色 次色 第三色 中性色 HCT HSV 十六进制"
    else -> ""
}

@Composable
private fun SettingsStatusCard(
    title: String,
    detail: String,
    available: Boolean,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (available) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            },
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                if (available) MonicaIcons.Field.security else MonicaIcons.Navigation.settings,
                contentDescription = null,
                tint = if (available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            content()
        }
    }
}

@Composable
private fun SettingsAboutRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(88.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ColorSchemeOptionCard(
    scheme: VaultColorScheme,
    selected: Boolean,
    customColorSeeds: CustomColorSeeds,
    customPreview: androidx.compose.material3.ColorScheme?,
    onClick: () -> Unit,
) {
    val colors = colorSchemePreview(scheme)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (customPreview == null) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(colorSchemeLabel(scheme), style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        colors.forEach { color ->
                            Surface(modifier = Modifier.size(14.dp), shape = CircleShape, color = color) {}
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.size(60.dp),
                    shape = MaterialTheme.shapes.large,
                    color = customPreview.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            listOf(customPreview.primary, customPreview.secondary, customPreview.tertiary).forEach { color ->
                                Surface(modifier = Modifier.size(8.dp), shape = CircleShape, color = color) {}
                            }
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            shape = CircleShape,
                            color = customPreview.primaryContainer,
                        ) {}
                        Surface(
                            modifier = Modifier.fillMaxWidth().height(1.dp),
                            color = customPreview.outlineVariant,
                        ) {}
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(colorSchemeLabel(scheme), style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            customColorSeeds.primary,
                            customColorSeeds.secondary,
                            customColorSeeds.tertiary,
                            customColorSeeds.neutral,
                            customColorSeeds.neutralVariant,
                        ).forEach { argb ->
                            Surface(modifier = Modifier.size(14.dp), shape = CircleShape, color = Color(argb)) {}
                        }
                    }
                }
            }
            if (selected) Icon(MonicaIcons.Action.check, contentDescription = "已选择", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun colorSchemePreview(scheme: VaultColorScheme): List<Color> {
    val primary = when (scheme) {
        VaultColorScheme.DEFAULT -> Color(0xFF6650A4)
        VaultColorScheme.OCEAN_BLUE -> Color(0xFF00639A)
        VaultColorScheme.SUNSET_ORANGE -> Color(0xFF984900)
        VaultColorScheme.FOREST_GREEN -> Color(0xFF286C3A)
        VaultColorScheme.TECH_PURPLE -> Color(0xFF6750A4)
        VaultColorScheme.BLACK_MAMBA -> Color(0xFF303034)
        VaultColorScheme.GREY_STYLE -> Color(0xFF5E5A68)
        VaultColorScheme.WATER_LILIES -> Color(0xFF386675)
        VaultColorScheme.IMPRESSION_SUNRISE -> Color(0xFF914E48)
        VaultColorScheme.JAPANESE_BRIDGE -> Color(0xFF24675D)
        VaultColorScheme.HAYSTACKS -> Color(0xFF735B16)
        VaultColorScheme.ROUEN_CATHEDRAL -> Color(0xFF5D5D7D)
        VaultColorScheme.PARLIAMENT_FOG -> Color(0xFF4E6172)
        VaultColorScheme.CATPPUCCIN_LATTE -> Color(0xFF4C4F69)
        VaultColorScheme.CATPPUCCIN_FRAPPE -> Color(0xFF8CAAEE)
        VaultColorScheme.CATPPUCCIN_MACCHIATO -> Color(0xFF8AADF4)
        VaultColorScheme.CATPPUCCIN_MOCHA -> Color(0xFF89B4FA)
        VaultColorScheme.CUSTOM -> Color(0xFF9A3E72)
    }
    return listOf(
        primary,
        primary.copy(alpha = 0.72f),
        primary.copy(alpha = 0.52f),
        Color(0xFF77727C),
        Color(0xFF928F99),
    )
}

@Composable
private fun SettingsDetailItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (trailing != null) {
                trailing()
            } else {
                Icon(MonicaIcons.Navigation.forward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun autoLockLabel(seconds: Int): String = when (seconds) {
    30 -> "30 秒"
    60 -> "1 分钟"
    300 -> "5 分钟"
    900 -> "15 分钟"
    else -> "$seconds 秒"
}

private fun clipboardClearLabel(seconds: Int): String = when (seconds) {
    0 -> "不自动清除"
    30 -> "30 秒后清除"
    60 -> "1 分钟后清除"
    120 -> "2 分钟后清除"
    else -> "$seconds 秒后清除"
}

@Composable
private fun NavigationPreferenceRow(
    destination: VaultDestination,
    label: String,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                settingsDestinationIcon(destination),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(label)
                Text(destination.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = enabled,
                onCheckedChange = onCheckedChange,
                enabled = enabled || destination != VaultDestination.SETTINGS,
            )
            IconButton(onClick = onMoveUp, enabled = enabled && canMoveUp) {
                Icon(MonicaIcons.Action.expandLess, contentDescription = "上移")
            }
            IconButton(onClick = onMoveDown, enabled = enabled && canMoveDown) {
                Icon(MonicaIcons.Action.expandMore, contentDescription = "下移")
            }
        }
    }
}

private fun settingsDestinationIcon(destination: VaultDestination): ImageVector = when (destination) {
    VaultDestination.VAULT_V2 -> MonicaIcons.Navigation.home
    VaultDestination.PASSWORDS -> MonicaIcons.Navigation.passwords
    VaultDestination.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
    VaultDestination.WALLET -> MonicaIcons.Navigation.wallet
    VaultDestination.PASSKEY -> MonicaIcons.Navigation.passkey
    VaultDestination.NOTES -> MonicaIcons.Navigation.notes
    VaultDestination.SEND -> MonicaIcons.Navigation.send
    VaultDestination.GENERATOR -> MonicaIcons.Navigation.generator
    VaultDestination.STEAM -> MonicaIcons.Navigation.steam
    VaultDestination.SETTINGS -> MonicaIcons.Navigation.settings
}

@Composable
private fun CapabilitySettingsRow(
    title: String,
    detail: String,
    available: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                if (available) MonicaIcons.Field.security else MonicaIcons.Navigation.settings,
                contentDescription = null,
                tint = if (available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@Composable
private fun TrashSettingsRow(
    title: String,
    detail: String,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(MonicaIcons.Action.delete, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(title.ifBlank { "未命名" }, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onRestore) {
                Icon(MonicaIcons.Action.unarchive, contentDescription = null)
                Text("恢复")
            }
            TextButton(onClick = onDelete) { Text("永久删除", color = MaterialTheme.colorScheme.error) }
        }
    }
}

private fun destinationLabel(destination: VaultDestination): String = when (destination) {
    VaultDestination.VAULT_V2 -> "总览"
    VaultDestination.PASSWORDS -> "密码"
    VaultDestination.AUTHENTICATOR -> "验证器"
    VaultDestination.PASSKEY -> "Passkey"
    VaultDestination.NOTES -> "笔记"
    VaultDestination.SEND -> "Send"
    VaultDestination.WALLET -> "钱包"
    VaultDestination.GENERATOR -> "生成器"
    VaultDestination.STEAM -> "Steam"
    VaultDestination.SETTINGS -> "设置"
}

private fun colorSchemeLabel(scheme: VaultColorScheme): String = when (scheme) {
    VaultColorScheme.DEFAULT -> "默认"
    VaultColorScheme.OCEAN_BLUE -> "海洋蓝"
    VaultColorScheme.SUNSET_ORANGE -> "日落橙"
    VaultColorScheme.FOREST_GREEN -> "森林绿"
    VaultColorScheme.TECH_PURPLE -> "科技紫"
    VaultColorScheme.BLACK_MAMBA -> "黑曼巴"
    VaultColorScheme.GREY_STYLE -> "小黑紫"
    VaultColorScheme.WATER_LILIES -> "睡莲"
    VaultColorScheme.IMPRESSION_SUNRISE -> "印象·日出"
    VaultColorScheme.JAPANESE_BRIDGE -> "日本桥"
    VaultColorScheme.HAYSTACKS -> "干草堆"
    VaultColorScheme.ROUEN_CATHEDRAL -> "鲁昂大教堂"
    VaultColorScheme.PARLIAMENT_FOG -> "国会大厦"
    VaultColorScheme.CATPPUCCIN_LATTE -> "Catppuccin Latte"
    VaultColorScheme.CATPPUCCIN_FRAPPE -> "Catppuccin Frappe"
    VaultColorScheme.CATPPUCCIN_MACCHIATO -> "Catppuccin Macchiato"
    VaultColorScheme.CATPPUCCIN_MOCHA -> "Catppuccin Mocha"
    VaultColorScheme.CUSTOM -> "自定义"
}

@Composable
private fun SecondarySettingsEmpty(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PasswordSecuritySection(report: PasswordSecurityReport, onOpenDetails: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("密码安全", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${report.totalPasswords} 个密码",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "${report.score}",
                style = MaterialTheme.typography.headlineSmall,
                color = if (report.score >= 80) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        Text(
            "弱密码 ${report.weakCount} · 重复使用 ${report.reusedCount} · 长期未更新 ${report.staleCount} · 非安全网站 ${report.insecureWebsiteCount}",
            style = MaterialTheme.typography.bodyMedium,
        )
        report.findings.take(5).forEach { finding ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(finding.title.ifBlank { "未命名" }, modifier = Modifier.weight(1f))
                Text(
                    finding.issues.joinToString(" · ") { issue ->
                        when (issue) {
                            PasswordSecurityIssue.WEAK -> "弱"
                            PasswordSecurityIssue.REUSED -> "重复"
                            PasswordSecurityIssue.STALE -> "过期"
                            PasswordSecurityIssue.INSECURE_WEBSITE -> "HTTP"
                        }
                    },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (report.findings.size > 5) {
            TextButton(onClick = onOpenDetails) { Text("查看全部 ${report.findings.size} 项") }
        }
    }
}

@Composable
private fun ExchangeSection(
    title: String,
    detail: String,
    busy: Boolean,
    onImport: () -> Unit,
    onExport: () -> Unit,
    importLabel: String = "导入",
    exportLabel: String? = "导出",
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onImport, enabled = !busy) {
                    Icon(MonicaIcons.Action.importFile, contentDescription = null)
                    Spacer(Modifier.padding(3.dp))
                    Text(importLabel)
                }
                if (exportLabel != null) {
                    Button(onClick = onExport, enabled = !busy) {
                        Icon(MonicaIcons.Action.exportFile, contentDescription = null)
                        Spacer(Modifier.padding(3.dp))
                        Text(exportLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordActionDialog(
    action: PasswordAction,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var password by remember(action) { mutableStateOf("") }
    val title = when (action) {
        PasswordAction.RESTORE_BACKUP -> "恢复加密备份"
        PasswordAction.IMPORT_KEEPASS -> "导入 KeePass"
        PasswordAction.EXPORT_KEEPASS -> "导出 KeePass"
        PasswordAction.IMPORT_MONICA_MIGRATION -> "导入 Monica Android 数据"
        PasswordAction.DOWNLOAD_WEBDAV -> "下载 WebDAV 备份"
        PasswordAction.DOWNLOAD_ONEDRIVE -> "下载 OneDrive 备份"
        PasswordAction.ENABLE_BIOMETRIC -> "启用生物识别解锁"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = {
                    Text(
                        if (action in setOf(
                                PasswordAction.RESTORE_BACKUP,
                                PasswordAction.DOWNLOAD_WEBDAV,
                                PasswordAction.DOWNLOAD_ONEDRIVE,
                                PasswordAction.ENABLE_BIOMETRIC,
                            )
                        ) "保险库主密码"
                        else if (action == PasswordAction.IMPORT_MONICA_MIGRATION) "迁移包密码（旧 CSV 可留空）"
                        else "KDBX 密码",
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(password) },
                enabled = password.isNotBlank() || action == PasswordAction.IMPORT_MONICA_MIGRATION,
            ) {
                Text("继续")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
