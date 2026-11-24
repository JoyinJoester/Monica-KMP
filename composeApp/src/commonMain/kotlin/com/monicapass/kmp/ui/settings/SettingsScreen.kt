package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import com.monicapass.kmp.ui.desktop.DesktopMasterDetail
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalUriHandler
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.generateCustomMaterialColorScheme
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: VaultAppState,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier.fillMaxSize()) {
    val wideLayout = isDesktopUi && maxWidth >= 900.dp
    var importMode by remember { mutableStateOf(PortableImportMode.MERGE) }
    var selectedPage by remember { mutableStateOf<SettingsPage?>(null) }
    var settingsPageHistory by remember { mutableStateOf<List<SettingsPage>>(emptyList()) }
    val settingsScrollStates = remember { mutableMapOf<SettingsPage?, ScrollState>() }
    var settingsQuery by remember { mutableStateOf("") }
    val settingsSearchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var searchRequest by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showSecurityDetails by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showChangePassword by remember { mutableStateOf(false) }
    var showRecoveryQuestions by remember { mutableStateOf(false) }
    var showInterfaceScale by remember { mutableStateOf(false) }
    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showClipboardDialog by remember { mutableStateOf(false) }
    var trashTarget by remember { mutableStateOf<TrashTarget?>(null) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var newCategoryName by remember { mutableStateOf("") }
    var passwordAction by remember { mutableStateOf<PasswordAction?>(null) }
    val uriHandler = LocalUriHandler.current
    val canSearchSettings = (selectedPage == null || wideLayout) && !showSecurityDetails && !showChangePassword && !showRecoveryQuestions
    com.monicapass.kmp.ui.desktop.RegisterDesktopCommand(com.monicapass.kmp.ui.desktop.DesktopCommand.SEARCH, canSearchSettings) { searchRequest++ }
    LaunchedEffect(searchRequest, canSearchSettings) { if (searchRequest > 0 && canSearchSettings) settingsSearchFocus.requestFocus() }
    fun navigateToSettingsPage(page: SettingsPage) {
        // The password/recovery forms own their busy state and explicit back action.
        if (showChangePassword || showRecoveryQuestions) return
        if (page == SettingsPage.INTERFACE_SCALE) { showInterfaceScale = true; return }
        if (page == selectedPage && !showSecurityDetails) return
        state.desktopWorkspace.requestLeave {
            state.desktopWorkspace.resetEditors()
            showSecurityDetails = false
            selectedPage?.let { current -> if (current != page) settingsPageHistory = settingsPageHistory + current }
            selectedPage = page
        }
    }

    fun navigateBackInSettings() {
        if (selectedPage == null && state.shouldAutoHideBottomNavigation) {
            state.selectDestination(state.visibleDestinations.first { it != VaultDestination.SETTINGS })
            return
        }
        selectedPage = settingsPageHistory.lastOrNull()
        settingsPageHistory = settingsPageHistory.dropLast(1)
    }

    LaunchedEffect(state.requestedSettingsPage) {
        val request = state.requestedSettingsPage ?: return@LaunchedEffect
        if (request == "SECURITY_ANALYSIS") showSecurityDetails = true
        else SettingsPage.entries.firstOrNull { it.name == request }?.let { navigateToSettingsPage(it) }
        state.clearRequestedSettingsPage()
    }
    val pageMotion = com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion(
        if (showSecurityDetails) "SECURITY_ANALYSIS" else if (showRecoveryQuestions) "RECOVERY_QUESTIONS" else if (showChangePassword) "RESET_PASSWORD" else selectedPage?.name ?: "OVERVIEW", !state.reduceAnimations)
    androidx.compose.runtime.DisposableEffect(selectedPage, showRecoveryQuestions, showChangePassword, showSecurityDetails) {
        state.updateSettingsDetailVisibility(selectedPage != null || showRecoveryQuestions || showChangePassword || showSecurityDetails)
        onDispose { state.updateSettingsDetailVisibility(false) }
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(!showSecurityDetails && (selectedPage != null || state.shouldAutoHideBottomNavigation), ::navigateBackInSettings)
    @Composable
    fun settingsContent(paneModifier: Modifier, page: SettingsPage?) {
        val overviewEnabled = !showChangePassword && !showRecoveryQuestions
        val currentSettingsScrollState = remember(page) {
            settingsScrollStates.getOrPut(page) { ScrollState(initial = 0) }
        }
        Scaffold(
            modifier = paneModifier.fillMaxSize().then(if (page == null) Modifier else pageMotion),
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
            topBar = {
                if (page != null || state.shouldAutoHideBottomNavigation || wideLayout) {
                SettingsTopBar(
                    title = page?.let { stringResource(it.label) } ?: stringResource(Res.string.settings),
                    isOverview = page == null && (!state.shouldAutoHideBottomNavigation || wideLayout),
                    busy = state.exchangeBusy,
                    onBack = ::navigateBackInSettings,
                    onSecurityAnalysis = { if (overviewEnabled) showSecurityDetails = true },
                )
                }
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier.fillMaxSize().padding(paddingValues).verticalScroll(currentSettingsScrollState),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = if (page == null) 0.dp else 12.dp, vertical = if (page == null) 0.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (page == null) 0.dp else 8.dp),
            ) {
                if (page == null) {
                    SettingsSecuritySummary(onOpen = { if (overviewEnabled) showSecurityDetails = true }, enabled = overviewEnabled)
                    OutlinedTextField(
                        value = settingsQuery,
                        onValueChange = { settingsQuery = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).then(Modifier.focusRequester(settingsSearchFocus)),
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

                    com.monicapass.kmp.ui.desktop.LocalDesktopShortcutHelp.current?.let { openHelp ->
                        androidx.compose.material3.FilledTonalButton(onClick = openHelp, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Icon(MonicaIcons.Action.list, null)
                            Text(stringResource(Res.string.desktop_shortcuts_title) + " · Ctrl+K / F1", Modifier.padding(start = 12.dp))
                        }
                    }
                    if (state.providers.available) {
                        androidx.compose.material3.FilledTonalButton(onClick = { state.desktopWorkspace.requestLeave { state.providers.show() } }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Icon(MonicaIcons.Action.folder, null)
                            Text(stringResource(Res.string.providers_title), Modifier.padding(start = 12.dp))
                        }
                    }
                    SettingsOverview(
                        state = state,
                        query = settingsQuery,
                        enabled = overviewEnabled,
                        selected = when (selectedPage) {
                            SettingsPage.CUSTOM_COLOR -> SettingsPage.COLOR_SCHEME
                            SettingsPage.PASSWORD_LIST_CUSTOMIZATION, SettingsPage.PASSWORD_CARD_CUSTOMIZATION,
                            SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION, SettingsPage.PASSWORD_FIELD_CUSTOMIZATION,
                            SettingsPage.ICON_SETTINGS -> SettingsPage.PAGE_CUSTOMIZATION
                            else -> selectedPage
                        },
                        onSelect = { page ->
                            if (page == SettingsPage.SCREENSHOT_PROTECTION) {
                                navigateToSettingsPage(SettingsPage.SECURITY)
                            } else if (page == SettingsPage.QUICK_SETUP) {
                                state.openQuickSetup()
                            } else if (page == SettingsPage.LANGUAGE && !wideLayout) {
                                showLanguageDialog = true
                            } else {
                                navigateToSettingsPage(page)
                            }
                        },
                    )
                }

                if (page == SettingsPage.THEME) SettingsThemeContent(state)

                if (page == SettingsPage.CATEGORIES) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(stringResource(Res.string.settings_page_categories), style = MaterialTheme.typography.titleMedium)
                            Text(
                                "删除分类不会删除项目，只会将关联项目移回未分类。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(onClick = { newCategoryName = ""; showCategoryDialog = true }) {
                            Icon(MonicaIcons.Action.add, contentDescription = null)
                            Text(stringResource(Res.string.add_category))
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
                                    Text(stringResource(Res.string.attachment_delete), color = MaterialTheme.colorScheme.error)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }

                if (page in setOf(SettingsPage.PERMISSIONS, SettingsPage.AUTOFILL)) {
                    SettingsCapabilitiesContent(state, onSecurity = { navigateToSettingsPage(SettingsPage.SECURITY) })
                }
                if (page == SettingsPage.PASSKEY) {
                    SettingsPasskeyContent(state)
                }

                if (page == SettingsPage.DATA) {
                    SettingsDataContent(
                        state = state,
                        importMode = importMode,
                        onImportModeChange = { importMode = it },
                        onPasswordAction = { passwordAction = it },
                    )
                }

                if (page == SettingsPage.TRASH) {
                    val deletedEntries = state.entries.filter { it.isDeleted }
                    val deletedSecureItems = state.secureItems.filter { it.isDeleted }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(stringResource(Res.string.timeline_trash_title), style = MaterialTheme.typography.titleMedium)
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
                            Text(stringResource(Res.string.timeline_empty_action), color = MaterialTheme.colorScheme.error)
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

                if (page == SettingsPage.SECURITY) {
                  SettingsControlGroup({
                      SettingsDetailItem(icon = MonicaIcons.Field.security, title = stringResource(Res.string.security_analysis),
                      subtitle = stringResource(Res.string.kmp_security_summary_description), onClick = { showSecurityDetails = true })}, {
                      SettingsDetailItem(icon = MonicaIcons.Field.key, title = stringResource(Res.string.reset_master_password),
                      subtitle = stringResource(Res.string.reset_password_description), onClick = { showChangePassword = true })}, {
                      SettingsDetailItem(icon = MonicaIcons.Field.security, title = stringResource(Res.string.security_questions),
                      subtitle = stringResource(if (state.recoveryQuestions != null) Res.string.qs_security_questions_set else Res.string.security_questions_description), onClick = { showRecoveryQuestions = true })}, {
                      SettingsDetailItem(
                      icon = MonicaIcons.Field.security,
                      title = stringResource(Res.string.screenshot_protection),
                      subtitle = stringResource(if (state.screenshotProtectionEnabled) Res.string.screenshot_protection_enabled else Res.string.screenshot_protection_disabled),
                      onClick = { state.updateScreenshotProtectionEnabled(!state.screenshotProtectionEnabled) },
                      checked = state.screenshotProtectionEnabled,
                      onCheckedChange = state::updateScreenshotProtectionEnabled,
                  )}, {
                      SettingsDetailItem(
                      icon = MonicaIcons.Field.biometric,
                      title = stringResource(if (state.usesWindowsHello) Res.string.windows_hello_title else Res.string.settings_biometric_title),
                      subtitle = when {
                          !state.biometricAvailable -> stringResource(Res.string.biometric_not_available)
                          state.biometricEnabled -> stringResource(Res.string.local_settings_biometric_enabled)
                          else -> stringResource(Res.string.local_settings_biometric_available)
                      },
                      enabled = (state.biometricAvailable || state.biometricEnabled) && !state.exchangeBusy,
                      onClick = {
                          if (state.biometricEnabled) state.disableBiometric() else passwordAction = PasswordAction.ENABLE_BIOMETRIC
                      },
                      checked = state.biometricEnabled,
                      onCheckedChange = { enabled ->
                          if (enabled) passwordAction = PasswordAction.ENABLE_BIOMETRIC else state.disableBiometric()
                      },
                  )}, {
                      SettingsDetailItem(
                      icon = MonicaIcons.Action.sync,
                      title = stringResource(Res.string.settings_auto_lock_title),
                      subtitle = autoLockLabel(state.autoLockSeconds),
                      onClick = { showAutoLockDialog = true },
                  )}, {
                      SettingsDetailItem(
                      icon = MonicaIcons.Action.copy,
                      title = stringResource(Res.string.clipboard_auto_clear_title),
                      subtitle = clipboardClearLabel(state.clipboardClearSeconds),
                      onClick = { showClipboardDialog = true },
                  )
                  })
                  OutlinedButton(
                      onClick = state::lock,
                      enabled = !state.exchangeBusy,
                      modifier = Modifier.align(Alignment.End).padding(top = 8.dp),
                  ) {
                      Icon(MonicaIcons.Navigation.passwords, contentDescription = null)
                      Spacer(Modifier.padding(4.dp))
                      Text(stringResource(Res.string.local_lock_vault))
                  }
                }

                if (page == SettingsPage.COLOR_SCHEME) {
                    Text(stringResource(Res.string.color_scheme), style = MaterialTheme.typography.titleMedium)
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

                if (page == SettingsPage.LANGUAGE) {
                    LanguageSettingsContent(
                        currentLanguage = state.language,
                        onLanguageSelected = state::updateLanguage,
                    )
                }

                if (page == SettingsPage.PAGE_CUSTOMIZATION) {
                    PageCustomizationOverviewContent(
                        onOpenPasswordList = { navigateToSettingsPage(SettingsPage.PASSWORD_LIST_CUSTOMIZATION) },
                        onOpenPasswordCard = { navigateToSettingsPage(SettingsPage.PASSWORD_CARD_CUSTOMIZATION) },
                        onOpenAuthenticatorCard = { navigateToSettingsPage(SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION) },
                        onOpenPasswordFields = { navigateToSettingsPage(SettingsPage.PASSWORD_FIELD_CUSTOMIZATION) },
                        onOpenIcons = { navigateToSettingsPage(SettingsPage.ICON_SETTINGS) },
                    )
                }

                if (page == SettingsPage.PASSWORD_LIST_CUSTOMIZATION) PasswordListCustomizationContent(state)
                if (page == SettingsPage.PASSWORD_CARD_CUSTOMIZATION) PasswordCardCustomizationContent(state)
                if (page == SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION) AuthenticatorCardCustomizationContent(state)
                if (page == SettingsPage.PASSWORD_FIELD_CUSTOMIZATION) PasswordFieldCustomizationContent(state)
                if (page == SettingsPage.ICON_SETTINGS) IconSettingsContent(state)

                if (page == SettingsPage.ABOUT) {
                    SettingsSectionCard("Monica KMP", "基于 Monica for Android 改造的跨平台保险库") {
                        SettingsAboutRow(stringResource(Res.string.local_settings_platform), stringResource(Res.string.local_settings_platform_value))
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
                            VaultAppState.UpdateCheckStatus.CHANNEL_UNAVAILABLE ->
                                Text(stringResource(Res.string.kmp_update_channel_unavailable), style = MaterialTheme.typography.bodySmall)
                            VaultAppState.UpdateCheckStatus.PLATFORM_UNAVAILABLE ->
                                Text(stringResource(Res.string.kmp_update_platform_unavailable), style = MaterialTheme.typography.bodySmall)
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

                if (page == SettingsPage.DEVELOPER) {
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

    }

    val detailContent: @Composable (Modifier) -> Unit = detail@{ paneModifier ->
        if (showSecurityDetails) {
            SecurityAnalysisScreen(
                report = state.passwordSecurityReport,
                onBack = { showSecurityDetails = false },
                onOpenEntry = { id ->
                    state.select(id)
                    state.selectDestination(VaultDestination.PASSWORDS)
                    showSecurityDetails = false
                },
                modifier = paneModifier.then(pageMotion),
                desktopLayout = com.monicapass.kmp.ui.desktop.isDesktopUi,
                onWindowAction = if (state.desktopWorkspace.enabled) ({
                    state.desktopSecurityTool.open(state.desktopSessionVersion)
                    showSecurityDetails = false
                }) else null,
            )
            return@detail
        }
        if (selectedPage == SettingsPage.NAVIGATION) {
            BottomNavigationSettingsScreen(state, ::navigateBackInSettings, paneModifier.then(pageMotion))
            return@detail
        }
        if (showRecoveryQuestions) {
            com.monicapass.kmp.ui.recovery.RecoveryQuestionsSetupScreen(state, { showRecoveryQuestions = false }, paneModifier.then(pageMotion))
            return@detail
        }
        if (showChangePassword) {
            com.monicapass.kmp.ui.recovery.MasterPasswordResetScreen(state, { showChangePassword = false }, paneModifier.then(pageMotion))
            return@detail
        }
        if (selectedPage == SettingsPage.COMMON_ACCOUNTS) {
            CommonAccountTemplatesScreen(state, ::navigateBackInSettings, paneModifier.then(pageMotion))
            return@detail
        }


        if (selectedPage == SettingsPage.CUSTOM_COLOR) {
            CustomColorSettingsScreen(
                state = state,
                onNavigateBack = { navigateBackInSettings() },
                modifier = paneModifier,
            )
            return@detail
        }

        settingsContent(paneModifier, selectedPage)
    }
    DesktopMasterDetail(
        list = { settingsContent(it, null) },
        detail = detailContent.takeIf { selectedPage != null || showSecurityDetails || showRecoveryQuestions || showChangePassword },
        emptyDetail = { paneModifier ->
            Box(paneModifier.padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.desktop_settings_select_hint), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
    if (showInterfaceScale) SettingsInterfaceScaleSheet(state) { showInterfaceScale = false }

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
            title = { Text(stringResource(Res.string.settings_auto_lock_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(30, 60, 300, 900).forEach { seconds ->
                        TextButton(
                            onClick = {
                                state.updateAutoLockSeconds(seconds)
                                showAutoLockDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(autoLockLabel(seconds))
                                if (state.autoLockSeconds == seconds) Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.local_settings_selected))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAutoLockDialog = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    if (showClipboardDialog) {
        AlertDialog(
            onDismissRequest = { showClipboardDialog = false },
            title = { Text(stringResource(Res.string.clipboard_auto_clear_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0, 10, 20, 30, 60).forEach { seconds ->
                        TextButton(
                            onClick = {
                                state.updateClipboardClearSeconds(seconds)
                                showClipboardDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(clipboardClearLabel(seconds))
                                if (state.clipboardClearSeconds == seconds) Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.local_settings_selected))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showClipboardDialog = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    passwordAction?.let { action ->
        PasswordActionDialog(
            action = action,
            onDismiss = { passwordAction = null },
            biometricTitle = if (state.usesWindowsHello) stringResource(Res.string.windows_hello_title) else null,
            onConfirm = { password ->
                passwordAction = null
                when (action) {
                    PasswordAction.RESTORE_BACKUP -> state.restoreEncryptedBackup(password)
                    PasswordAction.IMPORT_MONICA_MIGRATION -> state.previewMonicaAndroidMigration(password, importMode)
                    PasswordAction.ENABLE_BIOMETRIC -> state.enableBiometric(password)
                    PasswordAction.EXPORT_ANDROID_V2 -> state.exportAndroidBackup(password)
                    PasswordAction.EXPORT_ANDROID_V1 -> state.exportAndroidBackup(password, enhanced = false)
                }
            },
        )
    }

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text(stringResource(Res.string.add_category)) },
            text = {
                OutlinedTextField(
                    value = newCategoryName,
                    onValueChange = { newCategoryName = it },
                    label = { Text(stringResource(Res.string.category_name)) },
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
                ) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showCategoryDialog = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    trashTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { trashTarget = null },
            title = { Text(stringResource(Res.string.timeline_permanent_delete_title)) },
            text = { Text("永久删除“${target.title}”？此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    if (target.secureItem) state.permanentlyDeleteSecureItem(target.id)
                    else state.permanentlyDeleteEntry(target.id)
                    trashTarget = null
                }) { Text(stringResource(Res.string.timeline_permanent_delete_title), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { trashTarget = null }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    if (showEmptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            title = { Text(stringResource(Res.string.timeline_empty_trash_title)) },
            text = { Text("永久删除回收站中的所有密码、验证器、笔记和钱包项目？此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    state.emptyTrash()
                    showEmptyTrashConfirm = false
                }) { Text(stringResource(Res.string.timeline_empty_action), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showEmptyTrashConfirm = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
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
                    Text(if (preview.authenticated) "文件已通过密码认证" else "这是未加密文件，文件本身没有完整性保护")
                    if (preview.skippedItems.isNotEmpty()) {
                        Text(
                            "另有 ${preview.skippedItems.size} 项保留或未启用：" +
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
                TextButton(onClick = state::cancelMonicaAndroidMigration) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) }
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
                TextButton(onClick = state::clearExchangeResult) { Text(stringResource(Res.string.attachment_move_dialog_confirm)) }
            },
        )
    }
}
