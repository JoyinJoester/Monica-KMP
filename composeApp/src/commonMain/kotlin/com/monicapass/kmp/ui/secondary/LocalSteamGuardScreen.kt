package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.VaultSelectionBar
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.providers.NativeItemPage
import com.monicapass.kmp.ui.components.SecondaryQuickFilterBar
import com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.NativeCatalogItemsSection
import com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Local Steam management uses the same encrypted records and original shared OTP card. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LocalSteamGuardScreen(state: VaultAppState, modifier: Modifier = Modifier, onOnline: (() -> Unit)? = null) {
    // Keep only list coordinates and UI filters alive while the current detail/editor is shown.
    val listState = rememberLazyListState()
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var searchExpanded by remember { mutableStateOf(state.searchQuery.isNotBlank()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val sourceKey = state.secondarySourceKey(VaultDestination.STEAM)
    val sourceTiles = state.providers.sourceTiles()
    val effectiveSource = sourceKey?.takeIf { it == "local" || sourceTiles.any { tile -> tile.key == it } }
    LaunchedEffect(sourceKey, sourceTiles) {
        if (sourceKey != null && effectiveSource == null) state.selectSecondarySource(VaultDestination.STEAM, null)
    }
    val showLocal = effectiveSource == null || effectiveSource == "local"
    LaunchedEffect(effectiveSource) {
        if (showLocal) return@LaunchedEffect
        selectedCategory = null
        selectedIds = emptySet()
    }
    var nativeRowCount by remember { mutableIntStateOf(0) }
    val allSteamItems = localSteamAccounts(state.secureItems)
    val steamItems = if (!showLocal) emptyList() else localSteamAccounts(state.secureItems, state.searchQuery, selectedCategory)
    fun clearSearch() { searchExpanded = false; state.searchQuery = "" }
    fun openDetail(item: VaultSecureItem) { clearSearch(); selectedIds = emptySet(); state.openSecondaryDetail(item.id) }
    LaunchedEffect(state.searchQuery) { selectedIds = emptySet() }
    LaunchedEffect(state.categoryRecords, selectedCategory) {
        if (selectedCategory != null && localSteamCategories(state.categoryRecords).none { it.id == selectedCategory }) {
            selectedCategory = null; clearSearch(); selectedIds = emptySet()
        }
    }
    LaunchedEffect(steamItems.map { it.id }) { selectedIds = selectedIds.intersect(steamItems.mapTo(mutableSetOf()) { it.id }) }
    val editorItem = state.secureItems.firstOrNull { it.id == state.secondaryEditorItemId && !it.isDeleted }
    val detail = state.secureItems.firstOrNull { it.id == state.secondaryDetailItemId && !it.isDeleted && it.authenticator?.otpType == VaultOtpType.STEAM }
    val route = if (state.isSecondaryEditorOpen) "editor:${editorItem?.id}" else detail?.let { "detail:${it.id}" } ?: "list"
    val embeddedOnDesktop = isDesktopUi && LocalDesktopDetailOnly.current
    val pageModifier = modifier.then(rememberCurrentPageMotion(
        route, enabled = !state.reduceAnimations && !embeddedOnDesktop,
    ))
    LocalSteamExchangeResult(state)
    if (state.isSecondaryEditorOpen) {
        AuthenticatorEditor(state, editorItem, state::closeSecondaryEditor, state::saveSecureItem,
            state::createItemId, pageModifier, VaultOtpType.STEAM)
        return
    }
    if (detail != null) {
        LocalSteamGuardDetail(state, detail, state::closeSecondaryDetail, pageModifier.testTag("steam_detail_page"))
        return
    }
    var showAdd by remember { mutableStateOf(false) }
    var onboarding by remember { mutableStateOf<SteamAuthenticationMode?>(null) }
    var resumeEnrollment by remember { mutableStateOf(false) }
    var showKeyOnly by remember { mutableStateOf(false) }
    var showEncryptedImport by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showMove by remember { mutableStateOf(false) }
    var deleteItem by remember { mutableStateOf<VaultSecureItem?>(null) }
    val clock = rememberAuthenticatorClock(state.uiCustomizationPreferences.validatorSmoothProgress)
    PlatformBackHandler(selectedIds.isNotEmpty()) { selectedIds = emptySet() }
    CatalogPageScaffold(state, modifier = pageModifier.testTag("steam_list_page"), topBar = {
        LocalSteamListTopBar(state, selectedCategory, searchExpanded, selectedIds.isNotEmpty(),
            onAdd = { showAdd = true },
            onSearch = { state.searchQuery = it; selectedIds = emptySet() },
            onExpand = { expanded -> searchExpanded = expanded; if (!expanded) { state.searchQuery = ""; selectedIds = emptySet() } },
            onCategory = {
                selectedCategory = it
                if (it != null && !showLocal) state.selectSecondarySource(VaultDestination.STEAM, "local")
                clearSearch(); selectedIds = emptySet(); state.closeSecondaryDetail()
            },
            onOnline = onOnline,
            sourceKey = effectiveSource,
            onSelectExternalSource = { selectedCategory = null })
    }, floatingActionButton = {
        if (!isDesktopUi && selectedIds.isEmpty()) FloatingActionButton(onClick = { showAdd = true }, modifier = Modifier.testTag("steam_add")) { Icon(MonicaIcons.Action.add, stringResource(Res.string.steam_add_account_title)) }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.fillMaxSize()) {
            if (isDesktopUi && selectedIds.isEmpty() && (sourceTiles.isNotEmpty() || effectiveSource != null)) {
                SecondaryQuickFilterBar(
                    state = state,
                    destination = VaultDestination.STEAM,
                    sourceKey = effectiveSource,
                    barTag = "steam_quick_shortcuts",
                    chipTag = "steam_quick_database",
                    menuTagPrefix = "steam_quick_source",
                    onSelectExternalSource = { selectedCategory = null },
                )
            }
            if (isDesktopUi && selectedIds.isEmpty() && effectiveSource != "local") {
                NativeCatalogItemsSection(
                    state = state,
                    page = NativeItemPage.STEAM,
                    sourceFilter = effectiveSource,
                    searchQuery = state.searchQuery,
                    onVisibleCountChange = { nativeRowCount = it },
                )
            } else LaunchedEffect(effectiveSource, selectedIds.isEmpty()) { nativeRowCount = 0 }
            if (steamItems.isNotEmpty() && state.uiCustomizationPreferences.validatorUnifiedProgressBar == UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED) {
                AuthenticatorUnifiedProgress(clock, state.uiCustomizationPreferences, timeOffsetSeconds = state.totpTimeOffsetSeconds)
            }
            if (steamItems.isEmpty()) {
                if (!isDesktopUi || nativeRowCount == 0) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SecondaryEmptyState(stringResource(if (showLocal && allSteamItems.isEmpty() && state.searchQuery.isBlank() && selectedCategory == null) Res.string.steam_empty_title else Res.string.no_results))
                }
            } else AuthenticatorItemsPane(state, steamItems, selectedIds,
                onSelect = { selectedIds = if (it in selectedIds) selectedIds - it else selectedIds + it },
                onDelete = { deleteItem = it }, modifier = Modifier.weight(1f), steam = true,
                interactionKey = selectedCategory to searchExpanded, reorderAllowed = !searchExpanded,
                steamListState = listState, onOpenSteam = ::openDetail,
                onSetSelection = { selectedIds = it },
                onMoveSelection = { selectedIds = it; showMove = true },
                onDeleteSelection = { showDelete = true })
        }
        if (selectedIds.isNotEmpty()) VaultSelectionBar(
            tag = "steam", count = selectedIds.size, allSelected = selectedIds.size == steamItems.size,
            allFavorite = steamItems.none { it.id in selectedIds && !it.isFavorite },
            onFavorite = { state.toggleSecureItemsFavorite(selectedIds); selectedIds = emptySet() },
            onClose = { selectedIds = emptySet() },
            onAll = { val visible = steamItems.mapTo(linkedSetOf()) { it.id }; selectedIds = if (selectedIds.containsAll(visible)) emptySet() else visible },
            onMove = { showMove = true }, onDelete = { showDelete = true }, modifier = Modifier.align(Alignment.BottomStart).padding(16.dp))
        }
    }
    if (showAdd) AlertDialog(
        onDismissRequest = { showAdd = false },
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        icon = { Icon(MonicaIcons.Navigation.steam, null) },
        title = { Text(stringResource(Res.string.steam_add_account_title), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.steamAuthenticationAvailable) {
                    if (state.steamEnrollments.isNotEmpty() || state.steamEnrollmentUnsaved != null) Button(
                        onClick = { showAdd = false; resumeEnrollment = true; onboarding = SteamAuthenticationMode.CREDENTIALS },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().testTag("steam_resume_enrollment"),
                    ) { Text(stringResource(Res.string.pc_steam_enroll_resume)) }
                    FilledTonalButton(
                        onClick = { showAdd = false; resumeEnrollment = false; state.cancelSteamAuthentication(); onboarding = SteamAuthenticationMode.CREDENTIALS },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().testTag("steam_choose_login"),
                    ) { Text(stringResource(Res.string.steam_add_method_login)) }
                    FilledTonalButton(
                        onClick = { showAdd = false; resumeEnrollment = false; state.cancelSteamAuthentication(); onboarding = SteamAuthenticationMode.QR
                            state.beginSteamNewAccountLogin("", "", qr = true)
                        },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.steam_add_method_qr_login)) }
                }
                OutlinedButton(onClick = { showAdd = false; state.importSteamMaFile() }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.steam_add_method_mafile)) }
                OutlinedButton(onClick = { showAdd = false; showEncryptedImport = true }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.migration_auth_encrypted_mafile)) }
                OutlinedButton(onClick = { showAdd = false; showKeyOnly = true }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().testTag("steam_choose_key_only")) { Text(stringResource(Res.string.steam_add_method_key_only)) }
            }
        },
        confirmButton = { TextButton(onClick = { showAdd = false }) { Text(stringResource(Res.string.cancel)) } },
    )
    onboarding?.let { mode -> SteamOnboardingDialog(state, mode, resumeEnrollment) { state.cancelSteamAuthentication(); onboarding = null } }
    if (showKeyOnly) LocalSteamKeyOnlyDialog(state) { showKeyOnly = false }
    if (showEncryptedImport) LocalSteamEncryptedImportDialog(state) { showEncryptedImport = false }
    if (showDelete) AuthenticatorDeleteDialog(state, steamItems.filter { it.id in selectedIds }, { showDelete = false }, { selectedIds = emptySet() })
    if (showMove) LocalSteamMoveSheet(state, selectedIds, onDismiss = { showMove = false }, onSaved = { showMove = false; selectedIds = emptySet() })
    deleteItem?.let { AuthenticatorDeleteDialog(state, listOf(it), { deleteItem = null }) }
}

@Composable
private fun LocalSteamEncryptedImportDialog(state: VaultAppState, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.migration_auth_encrypted_mafile)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.migration_auth_mafile_help))
                OutlinedTextField(
                    password,
                    { password = it },
                    label = { Text(stringResource(Res.string.password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = password.isNotEmpty() && !state.exchangeBusy,
                shape = androidx.compose.foundation.shape.CircleShape,
                onClick = {
                    state.importSteamMaFile(password = password, useManifest = true); password = ""; onDismiss()
                },
            ) { Text(stringResource(Res.string.steam_add_method_mafile)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
