package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.localPasswordProjectIdentity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopMasterDetail
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalUriHandler
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.generateCustomMaterialColorScheme
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import com.monicapass.kmp.ui.secondary.formatEpochDate
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    state: VaultAppState,
    modifier: Modifier = Modifier,
    navigation: SettingsNavigationState = remember { SettingsNavigationState() },
) {
    val shellExpanded = com.monicapass.kmp.ui.desktop.LocalDesktopShellExpanded.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wideLayout = com.monicapass.kmp.ui.desktop.isDesktopMasterDetailWide(maxWidth, shellExpanded)
        SettingsScreenContent(
            state = state,
            wideLayout = wideLayout,
            navigation = navigation,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsScreenContent(
    state: VaultAppState,
    wideLayout: Boolean,
    navigation: SettingsNavigationState,
) {
    var importMode by remember { mutableStateOf(PortableImportMode.MERGE) }
    var selectedPage by navigation.page
    var settingsPageHistory by navigation.history
    val settingsScrollStates = navigation.scrollStates
    var settingsQuery by navigation.query
    val screenshotProtectionLabel = stringResource(Res.string.screenshot_protection)
    val settingsSearchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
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
    var transitionDirection by remember { mutableStateOf(1) }
    val uriHandler = LocalUriHandler.current
    val canSearchSettings = (selectedPage == null || wideLayout) && !showSecurityDetails && !showChangePassword && !showRecoveryQuestions
    com.monicapass.kmp.ui.desktop.RegisterDesktopCommand(com.monicapass.kmp.ui.desktop.DesktopCommand.SEARCH, canSearchSettings) { settingsSearchFocus.requestFocus() }
    LaunchedEffect(settingsQuery) {
        if (isDesktopUi) settingsScrollStates[null]?.scrollTo(0)
    }
    fun leaveSettingsConnections(action: () -> Unit) {
        if (state.settingsConnectionsBusy) return
        state.desktopWorkspace.requestLeave {
            if (state.closeSettingsConnections()) action()
        }
    }

    fun showSecurityAnalysis() = leaveSettingsConnections {
        transitionDirection = 1
        showSecurityDetails = true
    }

    fun navigateToSettingsPage(page: SettingsPage, fromOverview: Boolean = false, webDav: Boolean = false) {
        if (isDesktopUi && page == SettingsPage.CATEGORIES) return
        // The password/recovery forms own their busy state and explicit back action.
        if (showChangePassword || showRecoveryQuestions) return
        if (page == SettingsPage.INTERFACE_SCALE && !isDesktopUi) { showInterfaceScale = true; return }
        if (page == SettingsPage.PASSKEY && isDesktopUi) {
            leaveSettingsConnections { state.selectDestination(VaultDestination.PASSKEY) }
            return
        }
        if (page == selectedPage && !showSecurityDetails && !state.settingsConnectionsOpen && !webDav) return
        leaveSettingsConnections {
            state.desktopWorkspace.resetEditors()
            transitionDirection = 1
            showSecurityDetails = false
            if (page == SettingsPage.SCREENSHOT_PROTECTION && !isDesktopUi) {
                // Legacy page requests locate the overview control without changing its value.
                selectedPage = null
                settingsPageHistory = emptyList()
                settingsQuery = screenshotProtectionLabel
            } else {
                if (fromOverview && wideLayout) {
                    settingsPageHistory = emptyList()
                } else {
                    val parent = selectedPage ?: SettingsPage.DATA.takeIf { page == SettingsPage.IMPORT || page == SettingsPage.EXPORT }
                    if (parent != null && parent != page) settingsPageHistory = settingsPageHistory + parent
                }
                selectedPage = page
                if (webDav) state.providers.showSettingsConnections(com.monicapass.kmp.presentation.SettingsConnections.WEBDAV)
            }
        }
    }

    fun navigateBackInSettings() {
        transitionDirection = -1
        if (selectedPage == null && state.shouldAutoHideBottomNavigation) {
            state.selectDestination(state.visibleDestinations.first { it != VaultDestination.SETTINGS })
            return
        }
        selectedPage = settingsPageHistory.lastOrNull()
        settingsPageHistory = settingsPageHistory.dropLast(1)
    }

    LaunchedEffect(state.requestedSettingsPage) {
        val request = state.requestedSettingsPage ?: return@LaunchedEffect
        if (request == "SECURITY_ANALYSIS") showSecurityAnalysis()
        else if (request == "CONNECTIONS") {
            navigateToSettingsPage(SettingsPage.DATA)
            state.providers.showSettingsConnections(com.monicapass.kmp.presentation.SettingsConnections.ALL)
        }
        else SettingsPage.entries.firstOrNull { it.name == request }?.let { navigateToSettingsPage(it) }
        state.clearRequestedSettingsPage()
    }
    val pageMotion = com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion(
        routeKey = if (showSecurityDetails) "SECURITY_ANALYSIS" else if (showRecoveryQuestions) "RECOVERY_QUESTIONS" else if (showChangePassword) "RESET_PASSWORD" else selectedPage?.name ?: "OVERVIEW",
        enabled = !state.reduceAnimations,
        direction = transitionDirection,
    )
    androidx.compose.runtime.DisposableEffect(selectedPage, showRecoveryQuestions, showChangePassword, showSecurityDetails) {
        state.updateSettingsDetailVisibility(selectedPage != null || showRecoveryQuestions || showChangePassword || showSecurityDetails)
        onDispose { state.updateSettingsDetailVisibility(false) }
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(
        !state.settingsConnectionsOpen && !showSecurityDetails && (selectedPage != null || state.shouldAutoHideBottomNavigation),
        ::navigateBackInSettings,
    )
    @Composable
    fun settingsContent(paneModifier: Modifier, page: SettingsPage?) {
        val overviewEnabled = !showChangePassword && !showRecoveryQuestions
        val currentSettingsScrollState = remember(page) {
            settingsScrollStates.getOrPut(page) { ScrollState(initial = 0) }
        }
        val deletedEntries = if (page == SettingsPage.TRASH) state.entries.filter { it.isDeleted } else emptyList()
        val deletedSecureItems = if (page == SettingsPage.TRASH) state.secureItems.filter { it.isDeleted } else emptyList()
        val trashHasItems = deletedEntries.isNotEmpty() || deletedSecureItems.isNotEmpty()
        val applyPaneMotion = page != null || !wideLayout
        Scaffold(
            modifier = paneModifier.fillMaxSize().then(if (applyPaneMotion) pageMotion else Modifier),
            containerColor = if (isDesktopUi && page != null) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets(0),
            topBar = {
                if (isDesktopUi && page == null) {
                    DesktopSettingsOverviewBar(
                        query = settingsQuery,
                        onQueryChange = { settingsQuery = it },
                        searchFocus = settingsSearchFocus,
                        enabled = overviewEnabled,
                        busy = state.exchangeBusy,
                        onBack = if (state.shouldAutoHideBottomNavigation && !wideLayout) ::navigateBackInSettings else null,
                        onSecurityAnalysis = ::showSecurityAnalysis,
                    )
                } else if (isDesktopUi && page != null) {
                    DesktopSettingsDetailTopBar(
                        title = stringResource(page.label),
                        busy = state.exchangeBusy,
                        onBack = ::navigateBackInSettings,
                        showBack = true,
                        actions = {
                            if (page == SettingsPage.TRASH && trashHasItems) {
                                TextButton(
                                    onClick = { showEmptyTrashConfirm = true },
                                    enabled = !state.exchangeBusy,
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error,
                                    ),
                                ) {
                                    Icon(MonicaIcons.Action.delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.timeline_empty_action), maxLines = 1, softWrap = false)
                                }
                            }
                        },
                    )
                } else if (page != null || state.shouldAutoHideBottomNavigation) {
                    SettingsTopBar(
                        title = page?.let { stringResource(it.label) } ?: stringResource(Res.string.settings),
                        busy = state.exchangeBusy,
                        onBack = ::navigateBackInSettings,
                        showBack = page != null || !wideLayout || settingsPageHistory.isNotEmpty(),
                        actions = {
                            if (page == SettingsPage.TRASH && trashHasItems) {
                                TextButton(
                                    onClick = { showEmptyTrashConfirm = true },
                                    enabled = !state.exchangeBusy,
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error,
                                    ),
                                ) {
                                    Icon(MonicaIcons.Action.delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.timeline_empty_action), maxLines = 1, softWrap = false)
                                }
                            }
                        },
                    )
                }
            },
        ) { paddingValues ->
            Box(Modifier.fillMaxSize().padding(paddingValues)) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(currentSettingsScrollState),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            Column(
                modifier = Modifier
                    .then(if (page != null && isDesktopUi) Modifier.widthIn(max = DesktopExpressive.maxDetailWidth) else Modifier)
                    .fillMaxWidth()
                    .padding(
                        horizontal = when {
                            page == null -> 0.dp
                            isDesktopUi -> 24.dp
                            else -> 12.dp
                        },
                        vertical = when {
                            page == null -> 0.dp
                            isDesktopUi -> 12.dp
                            else -> 16.dp
                        },
                    ),
                verticalArrangement = Arrangement.spacedBy(if (page == null) 0.dp else 12.dp),
            ) {
                if (page == null && !isDesktopUi) {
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
                }
                if (page == null) {
                    SettingsOverview(
                        state = state,
                        query = settingsQuery,
                        enabled = overviewEnabled,
                        selected = when (selectedPage) {
                            SettingsPage.IMPORT, SettingsPage.EXPORT -> SettingsPage.DATA
                            SettingsPage.CUSTOM_COLOR -> SettingsPage.COLOR_SCHEME
                            SettingsPage.PASSWORD_LIST_CUSTOMIZATION, SettingsPage.PASSWORD_CARD_CUSTOMIZATION,
                            SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION, SettingsPage.PASSWORD_FIELD_CUSTOMIZATION,
                            SettingsPage.ICON_SETTINGS -> SettingsPage.PAGE_CUSTOMIZATION
                            else -> selectedPage
                        },
                        wideLayout = wideLayout,
                        onSelect = { targetPage ->
                            if (targetPage == SettingsPage.QUICK_SETUP) {
                                state.openQuickSetup()
                            } else if (targetPage == SettingsPage.LANGUAGE && !wideLayout) {
                                showLanguageDialog = true
                            } else {
                                navigateToSettingsPage(targetPage, fromOverview = true,
                                    webDav = isDesktopUi && targetPage == SettingsPage.DATA && state.providers.available &&
                                        settingsQuery.trim().equals("WebDAV", ignoreCase = true))
                            }
                        },
                    )
                }

                if (page == SettingsPage.INTERFACE_SCALE && isDesktopUi) SettingsInterfaceScalePage(state)
                if (page == SettingsPage.THEME) SettingsThemeContent(state)
                if (page == SettingsPage.SCREENSHOT_PROTECTION && isDesktopUi) SettingsScreenshotProtectionContent(state)

                if (page == SettingsPage.CATEGORIES) {
                    val colors = MaterialTheme.colorScheme
                    val fontScale = LocalDensity.current.fontScale
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stacked = fontScale > 1.2f || maxWidth < 460.dp
                        if (stacked) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(stringResource(Res.string.settings_page_categories), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(Res.string.kmp_ui_deleting_a_category_does_not_delete_the_item_it_just_moves_the_associated_i),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                                Button(
                                    onClick = { newCategoryName = ""; showCategoryDialog = true },
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.add_category), maxLines = 1, softWrap = false)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(stringResource(Res.string.settings_page_categories), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        stringResource(Res.string.kmp_ui_deleting_a_category_does_not_delete_the_item_it_just_moves_the_associated_i),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                Button(
                                    onClick = { newCategoryName = ""; showCategoryDialog = true },
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.add_category), maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                    if (state.categoryRecords.isEmpty()) {
                        SecondarySettingsEmpty(
                            text = stringResource(Res.string.kmp_ui_no_custom_categories),
                            icon = MonicaIcons.Action.folder,
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            state.categoryRecords.forEachIndexed { index, category ->
                                val shape = RoundedCornerShape(
                                    topStart = if (index == 0) 20.dp else 4.dp,
                                    topEnd = if (index == 0) 20.dp else 4.dp,
                                    bottomStart = if (index == state.categoryRecords.lastIndex) 20.dp else 4.dp,
                                    bottomEnd = if (index == state.categoryRecords.lastIndex) 20.dp else 4.dp,
                                )
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = shape,
                                    color = colors.surfaceContainerLow,
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(36.dp),
                                            shape = RoundedCornerShape(11.dp),
                                            color = colors.primaryContainer,
                                            contentColor = colors.onPrimaryContainer,
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        Text(
                                            category.name,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        TextButton(
                                            onClick = { state.deleteCategory(category.id) },
                                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                                        ) {
                                            Icon(MonicaIcons.Action.delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(Res.string.attachment_delete), maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (page == SettingsPage.AUTOFILL) PlatformAutofillSettings(state.browserBridgeCapability.available)
                if (page == SettingsPage.PERMISSIONS) {
                    SettingsCapabilitiesContent(state)
                }
                if (page == SettingsPage.PASSKEY) {
                    PasskeyDiagnosticsContent(state)
                }

                if (page == SettingsPage.DATA) {
                    DatabaseBackupSettings(state) { navigateToSettingsPage(it) }
                }
                if (page == SettingsPage.IMPORT || page == SettingsPage.EXPORT) {
                    SettingsDataContent(
                        importing = page == SettingsPage.IMPORT,
                        state = state,
                        importMode = importMode,
                        onImportModeChange = { importMode = it },
                        onPasswordAction = { passwordAction = it },
                    )
                }

                if (page == SettingsPage.TRASH) {
                    SettingsTrashContent(
                        state = state,
                        deletedEntries = deletedEntries,
                        deletedSecureItems = deletedSecureItems,
                        onRequestDelete = { trashTarget = it },
                    )
                }

                if (page == SettingsPage.CLI_CENTER && isDesktopUi) DesktopGatewaySettings()
                if (page == SettingsPage.SECURITY) {
                  SettingsControlGroup({
                      SettingsDetailItem(icon = MonicaIcons.Field.key, title = stringResource(Res.string.reset_master_password),
                      subtitle = stringResource(Res.string.reset_password_description), onClick = { transitionDirection = 1; showChangePassword = true })}, {
                      SettingsDetailItem(icon = MonicaIcons.Field.security, title = stringResource(Res.string.security_questions),
                      subtitle = stringResource(if (state.recoveryQuestions != null) Res.string.qs_security_questions_set else Res.string.security_questions_description), onClick = { transitionDirection = 1; showRecoveryQuestions = true })}, {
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
                  FilledTonalButton(
                      onClick = state::lock,
                      enabled = !state.exchangeBusy,
                      shapes = ButtonDefaults.shapes(),
                      modifier = Modifier.align(Alignment.End).padding(top = 8.dp),
                  ) {
                      Icon(MonicaIcons.Navigation.passwords, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(8.dp))
                      Text(stringResource(Res.string.local_lock_vault), maxLines = 1, softWrap = false)
                  }
                }

                if (page == SettingsPage.COLOR_SCHEME) {
                    if (!isDesktopUi) Text(stringResource(Res.string.color_scheme), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(Res.string.kmp_ui_the_selection_is_applied_immediately_and_stored_encrypted_in_the_current_va),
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
                    Column(verticalArrangement = Arrangement.spacedBy(if (isDesktopUi) 2.dp else 12.dp)) {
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
                    SettingsAboutContent(
                        state = state,
                        onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
                    )
                }

                if (page == SettingsPage.DEVELOPER) {
                    Text(stringResource(Res.string.kmp_ui_running_status), style = MaterialTheme.typography.titleMedium)
                    CapabilitySettingsRow(stringResource(Res.string.password_picker_filter_vault), stringResource(Res.string.kmp_ui_unlocked_value_password_entries, state.entries.size), state.isUnlocked)
                    CapabilitySettingsRow(stringResource(Res.string.kmp_ui_secure_items), stringResource(Res.string.kmp_ui_value_items, state.secureItems.size), true)
                    CapabilitySettingsRow(stringResource(Res.string.kmp_ui_passkey_metadata), stringResource(Res.string.kmp_ui_value_entries, state.passkeys.size), true)
                    CapabilitySettingsRow(
                        stringResource(Res.string.kmp_ui_browser_bridge_2),
                        state.browserBridgeCapability.loopbackEndpoint.ifBlank { stringResource(Res.string.common_account_not_configured) },
                        state.browserBridgeCapability.available,
                    )
                    Text(
                        stringResource(Res.string.kmp_ui_the_developer_page_only_displays_the_actual_running_status_and_does_not_pro),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            }
            if (isDesktopUi) {
                DesktopContentScrollbar(
                    state = currentSettingsScrollState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                )
            }
            }
        }

    }

    val detailContent: @Composable (Modifier) -> Unit = detail@{ paneModifier ->
        if (state.settingsConnectionsOpen) {
            ProviderWorkspaceScreen(state, paneModifier, inSettingsPane = true)
            return@detail
        }
        if (showSecurityDetails) {
            SecurityAnalysisScreen(
                report = state.passwordSecurityReport,
                onBack = { transitionDirection = -1; showSecurityDetails = false },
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
            com.monicapass.kmp.ui.recovery.RecoveryQuestionsSetupScreen(state, { transitionDirection = -1; showRecoveryQuestions = false }, paneModifier.then(pageMotion))
            return@detail
        }
        if (showChangePassword) {
            com.monicapass.kmp.ui.recovery.MasterPasswordResetScreen(state, { transitionDirection = -1; showChangePassword = false }, paneModifier.then(pageMotion))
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
                modifier = paneModifier.then(pageMotion),
            )
            return@detail
        }

        androidx.compose.runtime.key(selectedPage) {
            settingsContent(paneModifier, selectedPage)
        }
    }
    DesktopMasterDetail(
        preferredListWidth = 340.dp,
        list = { settingsContent(it, null) },
        detail = detailContent.takeIf {
            state.settingsConnectionsOpen || selectedPage != null ||
                showSecurityDetails || showRecoveryQuestions || showChangePassword
        },
        emptyDetail = { paneModifier ->
            DesktopSettingsShortcuts(
                state = state,
                onSecurityAnalysis = ::showSecurityAnalysis,
                onOpen = { navigateToSettingsPage(it, fromOverview = true) },
                modifier = paneModifier.then(pageMotion),
            )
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
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showAutoLockDialog = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.settings_auto_lock_title)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(30, 60, 300, 900).forEach { seconds ->
                        val selected = state.autoLockSeconds == seconds
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = {
                                        state.updateAutoLockSeconds(seconds)
                                        showAutoLockDialog = false
                                    },
                                ),
                            shape = RoundedCornerShape(if (selected) 16.dp else 12.dp),
                            color = if (selected) colors.secondaryContainer else Color.Transparent,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Text(
                                    text = autoLockLabel(seconds),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAutoLockDialog = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    if (showClipboardDialog) {
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showClipboardDialog = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.clipboard_auto_clear_title)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(0, 10, 20, 30, 60).forEach { seconds ->
                        val selected = state.clipboardClearSeconds == seconds
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = {
                                        state.updateClipboardClearSeconds(seconds)
                                        showClipboardDialog = false
                                    },
                                ),
                            shape = RoundedCornerShape(if (selected) 16.dp else 12.dp),
                            color = if (selected) colors.secondaryContainer else Color.Transparent,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Text(
                                    text = clipboardClearLabel(seconds),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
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
                    PasswordAction.IMPORT_MONICA_MIGRATION -> state.previewMonicaAndroidMigration(password, importMode)
                    PasswordAction.ENABLE_BIOMETRIC -> state.enableBiometric(password)
                    PasswordAction.EXPORT_ANDROID_V2 -> state.exportAndroidBackup(password)
                    PasswordAction.EXPORT_ANDROID_V1 -> state.exportAndroidBackup(password, enhanced = false)
                }
            },
        )
    }

    if (showCategoryDialog) {
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.add_category)) },
            text = {
                OutlinedTextField(
                    value = newCategoryName,
                    onValueChange = { newCategoryName = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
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
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showCategoryDialog = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    trashTarget?.let { target ->
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { trashTarget = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            icon = {
                Icon(
                    imageVector = MonicaIcons.Action.delete,
                    contentDescription = null,
                    tint = colors.error,
                )
            },
            title = { Text(stringResource(Res.string.timeline_permanent_delete_title)) },
            text = { Text(stringResource(Res.string.kmp_ui_permanently_delete_value_this_action_cannot_be_undone, target.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        if (target.secureItem) state.permanentlyDeleteSecureItem(target.id)
                        else state.permanentlyDeleteEntry(target.id)
                        trashTarget = null
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error,
                        contentColor = colors.onError,
                    ),
                ) { Text(stringResource(Res.string.timeline_permanent_delete_title)) }
            },
            dismissButton = { TextButton(onClick = { trashTarget = null }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    if (showEmptyTrashConfirm) {
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            icon = {
                Icon(
                    imageVector = MonicaIcons.Action.delete,
                    contentDescription = null,
                    tint = colors.error,
                )
            },
            title = { Text(stringResource(Res.string.timeline_empty_trash_title)) },
            text = { Text(stringResource(Res.string.kmp_ui_permanently_delete_all_passwords_authenticators_notes_and_wallet_items_in_t)) },
            confirmButton = {
                Button(
                    onClick = {
                        state.emptyTrash()
                        showEmptyTrashConfirm = false
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error,
                        contentColor = colors.onError,
                    ),
                ) { Text(stringResource(Res.string.timeline_empty_action)) }
            },
            dismissButton = { TextButton(onClick = { showEmptyTrashConfirm = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    state.migrationPreview?.let { preview ->
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = state::cancelMonicaAndroidMigration,
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.kmp_ui_confirm_migration)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(preview.sourceName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(Res.string.kmp_ui_value_passwords_value_secure_items_value_passkeys, preview.passwordCount, preview.secureItemCount, preview.passkeyCount))
                    Text(
                        if (preview.authenticated) stringResource(Res.string.kmp_ui_file_has_been_password_authenticated)
                        else stringResource(Res.string.kmp_ui_this_is_an_unencrypted_file_and_the_file_itself_has_no_integrity_protection),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    if (preview.skippedItems.isNotEmpty()) {
                        Text(
                            stringResource(Res.string.kmp_ui_there_are_value_items_reserved_or_not_enabled, preview.skippedItems.size) +
                                preview.skippedItems.take(3).joinToString("；") { "${it.title.ifBlank { it.itemType }}（${it.reason}）" },
                            color = colors.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = state::confirmMonicaAndroidMigration,
                    enabled = !state.exchangeBusy,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(Res.string.kmp_ui_confirm_import))
                }
            },
            dismissButton = {
                TextButton(onClick = state::cancelMonicaAndroidMigration) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) }
            },
        )
    }

    val resultMessage = state.exchangeError ?: state.exchangeMessage
    if (resultMessage != null) {
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = state::clearExchangeResult,
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(if (state.exchangeError == null) stringResource(Res.string.pc_send_completed) else stringResource(Res.string.kmp_ui_operation_failed)) },
            text = { Text(resultMessage) },
            confirmButton = {
                Button(
                    onClick = state::clearExchangeResult,
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.attachment_move_dialog_confirm)) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsAboutContent(
    state: VaultAppState,
    onOpenUrl: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val repoUrl = "https://github.com/Monica-Pass/Monica"
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (desktop) Modifier.desktopHeroContainer(DesktopExpressive.identity) else Modifier),
        shape = if (desktop) DesktopExpressive.identity else RoundedCornerShape(24.dp),
        color = if (desktop) Color.Transparent else colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Field.security, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Monica KMP", style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
                    Text(
                        stringResource(Res.string.kmp_ui_cross_platform_vault_based_on_monica_for_android),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.28f))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = state::checkForUpdates,
                    enabled = state.updateDeliveryAvailable &&
                        state.updateCheckStatus != VaultAppState.UpdateCheckStatus.CHECKING,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    if (state.updateCheckStatus == VaultAppState.UpdateCheckStatus.CHECKING) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(Res.string.update_check_title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                TextButton(onClick = { onOpenUrl(repoUrl) }) {
                    Icon(MonicaIcons.Action.code, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.version_info_github_label), maxLines = 1, softWrap = false)
                }
                state.updateRelease?.let { release ->
                    TextButton(onClick = { onOpenUrl(release.releaseUrl) }) {
                        Text(stringResource(Res.string.update_check_open_release), maxLines = 1, softWrap = false)
                    }
                }
            }
            when (state.updateCheckStatus) {
                VaultAppState.UpdateCheckStatus.IDLE -> Text(
                    stringResource(Res.string.update_check_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                VaultAppState.UpdateCheckStatus.CHECKING -> Text(
                    stringResource(Res.string.update_check_checking),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                VaultAppState.UpdateCheckStatus.AVAILABLE -> {
                    val release = state.updateRelease
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(Res.string.update_check_update_available_title), style = MaterialTheme.typography.titleSmall, color = colors.primary)
                        Text(stringResource(Res.string.update_check_current_version, release?.currentVersion.orEmpty()), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text(stringResource(Res.string.update_check_latest_version, release?.latestVersion.orEmpty()), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        release?.releaseNotes?.let { notes ->
                            Text(notes, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
                VaultAppState.UpdateCheckStatus.UP_TO_DATE -> Text(
                    stringResource(Res.string.update_check_no_update_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                VaultAppState.UpdateCheckStatus.CHANNEL_UNAVAILABLE -> Text(
                    stringResource(Res.string.kmp_update_channel_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                VaultAppState.UpdateCheckStatus.PLATFORM_UNAVAILABLE -> Text(
                    stringResource(Res.string.kmp_update_platform_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                VaultAppState.UpdateCheckStatus.FAILED -> Text(
                    stringResource(Res.string.update_check_failed_message, state.updateCheckError.orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
        }
    }

    val details = listOf(
        Triple(
            stringResource(Res.string.version),
            "v${com.monicapass.kmp.KmpBuildInfo.VERSION_NAME} · ${stringResource(Res.string.kmp_ui_development_build)}",
            null as (() -> Unit)?,
        ),
        Triple(
            stringResource(Res.string.local_settings_platform),
            stringResource(Res.string.local_settings_platform_value),
            null,
        ),
        Triple(
            stringResource(Res.string.kmp_ui_data_protection),
            stringResource(Res.string.kmp_ui_local_encrypted_vault_sensitive_clipboard_supports_scheduled_clearing),
            null,
        ),
        Triple(
            stringResource(Res.string.kmp_ui_color_engine),
            "MaterialKolor / Material Color Utilities (MIT)",
            null,
        ),
        Triple(
            stringResource(Res.string.kmp_ui_source_item),
            "github.com/Monica-Pass/Monica",
            { onOpenUrl(repoUrl) },
        ),
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        details.forEachIndexed { index, (label, value, onClick) ->
            val shape = RoundedCornerShape(
                topStart = if (index == 0) 24.dp else 4.dp,
                topEnd = if (index == 0) 24.dp else 4.dp,
                bottomStart = if (index == details.lastIndex) 24.dp else 4.dp,
                bottomEnd = if (index == details.lastIndex) 24.dp else 4.dp,
            )
            if (onClick != null) {
                Surface(
                    onClick = onClick,
                    modifier = Modifier.fillMaxWidth(),
                    shape = shape,
                    color = colors.surfaceContainerLow,
                ) {
                    AboutDetailListItem(label = label, value = value, clickable = true)
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = shape,
                    color = colors.surfaceContainerLow,
                ) {
                    AboutDetailListItem(label = label, value = value, clickable = false)
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            stringResource(Res.string.kmp_ui_open_source_and_licensing),
            style = MaterialTheme.typography.labelLarge,
            color = colors.primary,
        )
        Text(
            stringResource(Res.string.kmp_ui_the_kmp_version_follows_the_data_model_and_interaction_baseline_of_the_orig),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Text(
            stringResource(Res.string.version_info_simple_icons_note),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun AboutDetailListItem(
    label: String,
    value: String,
    clickable: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    ListItem(
        overlineContent = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        },
        headlineContent = {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
            )
        },
        trailingContent = if (clickable) {
            {
                Icon(
                    imageVector = MonicaIcons.Action.link,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = colors.onSurfaceVariant,
                )
            }
        } else null,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SettingsTrashContent(
    state: VaultAppState,
    deletedEntries: List<VaultEntry>,
    deletedSecureItems: List<VaultSecureItem>,
    onRequestDelete: (TrashTarget) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val totalCount = deletedEntries.size + deletedSecureItems.size
    if (totalCount == 0) {
        SecondarySettingsEmpty(
            text = stringResource(Res.string.timeline_trash_empty_title),
            icon = MonicaIcons.Action.delete,
            subtitle = stringResource(Res.string.timeline_trash_empty_hint),
        )
        return
    }

    val groupedEntries = remember(deletedEntries) {
        deletedEntries
            .sortedByDescending { it.deletedAtEpochMillis ?: it.updatedAtEpochMillis }
            .groupBy { it.localPasswordProjectIdentity() }
            .values
            .toList()
    }
    val sortedSecureItems = remember(deletedSecureItems) {
        deletedSecureItems.sortedByDescending { it.deletedAtEpochMillis ?: it.updatedAtEpochMillis }
    }
    val totalRows = groupedEntries.size + sortedSecureItems.size

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.errorContainer.copy(alpha = 0.72f),
                contentColor = colors.onErrorContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Action.delete, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(Res.string.timeline_deleted_items_count, totalCount),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Text(
                    text = stringResource(
                        Res.string.kmp_ui_total_value_items_restoration_preserves_the_original_categories_and_fields,
                        totalCount.toString(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        var rowIndex = 0
        fun segmentedShape(index: Int): RoundedCornerShape = RoundedCornerShape(
            topStart = if (index == 0) 20.dp else 4.dp,
            topEnd = if (index == 0) 20.dp else 4.dp,
            bottomStart = if (index == totalRows - 1) 20.dp else 4.dp,
            bottomEnd = if (index == totalRows - 1) 20.dp else 4.dp,
        )

        val passwordTypeLabel = stringResource(Res.string.timeline_item_password)
        groupedEntries.forEach { members ->
            val shape = segmentedShape(rowIndex++)
            if (members.size > 1) {
                val latestDeleted = members.mapNotNull { it.deletedAtEpochMillis }.maxOrNull()
                val detailText = if (latestDeleted != null) {
                    stringResource(
                        Res.string.timeline_deleted_at_with_type,
                        passwordTypeLabel,
                        formatEpochDate(latestDeleted),
                    )
                } else {
                    passwordTypeLabel
                }
                TrashProjectRow(
                    members = members,
                    detail = detailText,
                    enabled = !state.exchangeBusy,
                    shape = shape,
                    onRestoreProject = { state.restoreDeletedProject(members.map { it.id }.toSet()) },
                    onRestoreMember = { entry -> state.restoreDeletedEntry(entry.id) },
                    onDeleteMember = { entry ->
                        onRequestDelete(
                            TrashTarget(
                                id = entry.id,
                                title = entry.title.ifBlank { entry.username.ifBlank { entry.website } },
                                secureItem = false,
                            ),
                        )
                    },
                )
            } else {
                val entry = members.first()
                val subtitle = entry.username.ifBlank { entry.website }.ifBlank { passwordTypeLabel }
                val deletedTime = entry.deletedAtEpochMillis?.let {
                    stringResource(Res.string.timeline_deleted_at_with_type, passwordTypeLabel, formatEpochDate(it))
                }
                TrashSettingsRow(
                    title = entry.title,
                    detail = subtitle,
                    secondaryDetail = deletedTime,
                    icon = MonicaIcons.Field.key,
                    iconContainerColor = colors.primaryContainer,
                    iconContentColor = colors.onPrimaryContainer,
                    enabled = !state.exchangeBusy,
                    shape = shape,
                    onRestore = { state.restoreDeletedEntry(entry.id) },
                    onDelete = {
                        onRequestDelete(
                            TrashTarget(
                                id = entry.id,
                                title = entry.title.ifBlank { subtitle },
                                secureItem = false,
                            ),
                        )
                    },
                )
            }
        }

        sortedSecureItems.forEach { item ->
            val shape = segmentedShape(rowIndex++)
            val (typeIcon, typeLabel) = when (item.itemType) {
                VaultSecureItemType.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator to stringResource(Res.string.timeline_item_authenticator)
                VaultSecureItemType.NOTE -> MonicaIcons.Navigation.notes to stringResource(Res.string.timeline_item_note)
                VaultSecureItemType.BANK_CARD,
                VaultSecureItemType.PAYMENT_ACCOUNT,
                -> MonicaIcons.Navigation.wallet to stringResource(Res.string.timeline_item_card)
                VaultSecureItemType.DOCUMENT,
                VaultSecureItemType.BILLING_ADDRESS,
                -> MonicaIcons.Field.document to stringResource(Res.string.timeline_item_document)
            }
            val detailText = item.deletedAtEpochMillis?.let {
                stringResource(Res.string.timeline_deleted_at_with_type, typeLabel, formatEpochDate(it))
            } ?: typeLabel
            TrashSettingsRow(
                title = item.title,
                detail = detailText,
                icon = typeIcon,
                iconContainerColor = colors.secondaryContainer,
                iconContentColor = colors.onSecondaryContainer,
                enabled = !state.exchangeBusy,
                shape = shape,
                onRestore = { state.restoreDeletedSecureItem(item.id) },
                onDelete = {
                    onRequestDelete(
                        TrashTarget(
                            id = item.id,
                            title = item.title.ifBlank { typeLabel },
                            secureItem = true,
                        ),
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesktopSettingsShortcuts(
    state: VaultAppState,
    onSecurityAnalysis: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = DesktopExpressive.maxDetailWidth).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(Res.string.quick_actions_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            SettingsSecuritySummary(onOpen = onSecurityAnalysis, enabled = !state.exchangeBusy)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsOverviewItem(0, 3, MonicaIcons.Action.link, stringResource(Res.string.desktop_ai_connections), stringResource(Res.string.cli_center_desc),
                    { onOpen(SettingsPage.CLI_CENTER) }, enabled = !state.exchangeBusy)
                SettingsOverviewItem(1, 3, MonicaIcons.Action.sync, stringResource(Res.string.quick_action_backup),
                    stringResource(Res.string.sync_backup_description), { onOpen(SettingsPage.DATA) }, enabled = !state.exchangeBusy)
                SettingsOverviewItem(2, 3, settingsPageIcon(SettingsPage.NAVIGATION), stringResource(Res.string.desktop_drag_reorder),
                    stringResource(Res.string.qs_dock_subtitle), { onOpen(SettingsPage.NAVIGATION) }, enabled = !state.exchangeBusy)
            }
            Text(stringResource(Res.string.settings_data_management),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 14.dp, top = 6.dp).semantics { heading() })
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsOverviewItem(0, 2, MonicaIcons.Action.importFile, stringResource(Res.string.import_data),
                    stringResource(Res.string.local_settings_password_csv) + " · 1Password", { onOpen(SettingsPage.IMPORT) }, enabled = !state.exchangeBusy)
                SettingsOverviewItem(1, 2, MonicaIcons.Action.exportFile, stringResource(Res.string.export_data),
                    stringResource(Res.string.local_settings_encrypted_backup), { onOpen(SettingsPage.EXPORT) }, enabled = !state.exchangeBusy)
            }
        }
    }
}
