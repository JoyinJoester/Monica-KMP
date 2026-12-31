package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.monicapass.kmp.ui.desktop.DesktopItemContextMenu
import com.monicapass.kmp.ui.desktop.DesktopMenuAction
import com.monicapass.kmp.ui.desktop.DesktopMenuGroup
import com.monicapass.kmp.ui.desktop.DesktopMenuShortcut
import com.monicapass.kmp.ui.desktop.desktopRangeSelection
import com.monicapass.kmp.ui.desktop.desktopItemClickable
import com.monicapass.kmp.ui.desktop.desktopListKeyboardNavigation
import com.monicapass.kmp.ui.desktop.keyboardPageSize
import com.monicapass.kmp.ui.desktop.revealKeyboardItem
import com.monicapass.kmp.ui.desktop.withDesktopSelectionScope
import com.monicapass.kmp.ui.components.VaultSelectionBar
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.selectionBadgeShape
import com.monicapass.kmp.ui.desktop.hasDatabaseSidebar
import com.monicapass.kmp.ui.components.DesktopToolbarAdd
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.components.DisclosureIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.monicapass.kmp.ui.components.rowAction
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.QrImportPreview
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.evaluateVaultOtp
import com.monicapass.kmp.domain.vaultOtpPeriodSeconds
import com.monicapass.kmp.domain.supportsOtpAuthExport
import androidx.compose.material3.SmallFloatingActionButton
import com.monicapass.kmp.domain.buildOtpAuthUri
import com.monicapass.kmp.domain.parseQrImport
import com.monicapass.kmp.domain.vaultOtpRemainingSeconds
import com.monicapass.kmp.domain.vaultOtpCodeForCopy
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.providers.NativeItemPage
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.DesktopFilterFooter
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.FilterGroupCard
import com.monicapass.kmp.ui.components.FilterMenuButton
import com.monicapass.kmp.ui.components.FilterMenuList
import com.monicapass.kmp.ui.components.FilterMenuPanel
import com.monicapass.kmp.ui.components.SecondaryDatabaseMenuItems
import com.monicapass.kmp.ui.components.SecondaryQuickFilterBar
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.components.vaultRowColor
import com.monicapass.kmp.ui.components.vaultRowShape
import com.monicapass.kmp.ui.components.vaultSelectionMark
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.components.SensitiveDetailField
import com.monicapass.kmp.ui.password.PasswordDetailSurface
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.icons.EntryIconContent
import com.monicapass.kmp.ui.icons.EntryIconPicker
import com.monicapass.kmp.ui.icons.resolveEntryIcon
import com.monicapass.kmp.ui.navigation.NativeCatalogItemsSection
import com.monicapass.kmp.ui.password.PasswordEditorAppPicker
import com.monicapass.kmp.platform.decodeImageBitmap
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthenticatorVaultScreen(
    state: VaultAppState,
    modifier: Modifier = Modifier,
    sectionHeader: @Composable () -> Unit = {},
) {
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.AUTHENTICATOR }
    }
    val detailItem = state.secondaryDetailItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.AUTHENTICATOR }
    }

    val shellExpanded = com.monicapass.kmp.ui.desktop.LocalDesktopShellExpanded.current
    var desktopListWidth by rememberSaveable { mutableStateOf(420f) }
    BoxWithConstraints(modifier) {
        val availableWidth = maxWidth
        val useWidePane = !com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly.current &&
            com.monicapass.kmp.ui.desktop.isDesktopMasterDetailWide(maxWidth, shellExpanded) &&
            state.isSecondaryEditorOpen
        if (!useWidePane) {
            AuthenticatorListScaffold(
                state = state,
                modifier = if (state.isSecondaryEditorOpen || detailItem != null) Modifier.fillMaxSize().testTag("desktop_master_detail")
                    else Modifier.fillMaxSize(),
                sectionHeader = sectionHeader,
            )
            return@BoxWithConstraints
        }

        val splitWidth = com.monicapass.kmp.ui.desktop.desktopSplitWidth(desktopListWidth.dp, availableWidth)
        AuthenticatorListScaffold(
            state = state,
            modifier = Modifier.fillMaxSize(),
            sectionHeader = sectionHeader,
            splitListWidth = splitWidth,
            editorPane = {
                com.monicapass.kmp.ui.desktop.DesktopSplitHandle(splitWidth, availableWidth, { desktopListWidth = it.value })
                AuthenticatorEditor(
                    state = state,
                    item = editorItem,
                    onBack = state::closeSecondaryEditor,
                    onSave = { state.saveSecureItem(it) },
                    createId = state::createItemId,
                    modifier = Modifier.weight(1f).fillMaxHeight().testTag("desktop_master_detail"),
                )
            },
        )
    }
}

private val BASE32_EDITOR_TYPES = setOf(VaultOtpType.TOTP, VaultOtpType.HOTP, VaultOtpType.YANDEX)

private enum class AuthenticatorListFilter {
    ALL,
    LOCAL,
    FAVORITES,
    UNCATEGORIZED,
    KEEPASS,
    MDBX,
    BITWARDEN,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthenticatorListFilterAction(
    state: VaultAppState,
    items: List<VaultSecureItem>,
    categories: List<VaultCategory>,
    selectedFilter: AuthenticatorListFilter,
    selectedCategoryId: String?,
    sourceKey: String?,
    onFilterSelected: (AuthenticatorListFilter) -> Unit,
    onCategorySelected: (String?) -> Unit,
    onSelectExternalSource: () -> Unit,
    extraMenuContent: @Composable androidx.compose.foundation.layout.ColumnScope.(dismiss: () -> Unit) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    val desktop = isDesktopUi
    val sidebar = hasDatabaseSidebar
    val filters = listOf(
        AuthenticatorListFilter.ALL to stringResource(Res.string.filter_all),
        AuthenticatorListFilter.LOCAL to stringResource(Res.string.filter_monica),
        AuthenticatorListFilter.FAVORITES to stringResource(Res.string.filter_starred),
        AuthenticatorListFilter.UNCATEGORIZED to stringResource(Res.string.filter_uncategorized),
    ).filterNot { sidebar && it.first == AuthenticatorListFilter.LOCAL }
    if (desktop) {
        if (sidebar && sourceKey != null && sourceKey != "local") return
        val activeFilters = listOf(
            selectedFilter != AuthenticatorListFilter.ALL && !(selectedFilter == AuthenticatorListFilter.LOCAL && sourceKey == "local"),
            selectedCategoryId != null,
            !sidebar && sourceKey != null,
        ).count { it }
        val hasDatabases = !sidebar && (state.providers.sourceTiles().isNotEmpty() || sourceKey != null)
        val sections = if (hasDatabases) listOf("databases", "folders", "quick") else listOf("folders", "quick")
        val activeSections = buildSet {
            if (!sidebar && sourceKey != null) add("databases")
            if (selectedCategoryId != null) add("folders")
            if (selectedCategoryId == null && selectedFilter != AuthenticatorListFilter.ALL) add("quick")
        }
        Box {
            FilterMenuButton(activeFilters, "authenticator_filter_open") { expanded = true }
            if (expanded) FilterMenuPanel(
                width = 360.dp,
                tag = "authenticator_filter_menu",
                order = sections,
                editing = false,
                sectionPrefix = "authenticator_filter_section_",
                closeTag = "authenticator_filter_close",
                dismiss = { expanded = false },
                activeCount = activeFilters,
                activeSections = activeSections,
                footer = {
                    DesktopFilterFooter(
                        clearTag = "authenticator_filter_clear",
                        clear = {
                            requestSecondaryFilterSourceChange(state, { expanded = false }) {
                                onFilterSelected(AuthenticatorListFilter.ALL)
                                if (!sidebar) state.selectSecondarySource(VaultDestination.AUTHENTICATOR, null)
                            }
                        },
                        done = { expanded = false },
                    )
                },
            ) { tab, query ->
                FilterMenuList {
                    when (tab) {
                        "databases" -> SecondaryFilterDatabasesContent(
                            state = state,
                            destination = VaultDestination.AUTHENTICATOR,
                            sourceKey = sourceKey,
                            query = query,
                            tagPrefix = "authenticator_menu_source",
                            onDismiss = { expanded = false },
                            onSelectExternalSource = onSelectExternalSource,
                        )

                        "folders" -> SecondaryFilterCategoriesContent(
                            state = state,
                            categories = categories.sortedBy { it.sortOrder },
                            selectedCategoryId = selectedCategoryId,
                            query = query,
                            allLabel = stringResource(Res.string.kmp_ui_all_categories),
                            allTag = "authenticator_filter_category_all",
                            itemTagPrefix = "authenticator_filter_category_",
                            onSelectAll = { onCategorySelected(null) },
                            onSelectCategory = { category ->
                                if (sourceKey == null || sourceKey == "local") onCategorySelected(category.id)
                                else requestSecondaryFilterSourceChange(state, { expanded = false }) { onCategorySelected(category.id) }
                            },
                        )

                        else -> {
                            FilterGroupCard(stringResource(Res.string.category_selection_menu_quick_filters)) {
                                FlowRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    filters.forEach { (filter, label) ->
                                        val isSelected = selectedCategoryId == null && selectedFilter == filter
                                        SecondaryFilterOption(
                                            state = state,
                                            selected = isSelected,
                                            label = label,
                                            tag = "authenticator_filter_${filter.name.lowercase()}",
                                            icon = when (filter) {
                                                AuthenticatorListFilter.FAVORITES ->
                                                    if (isSelected) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder
                                                AuthenticatorListFilter.LOCAL -> MonicaIcons.Field.security
                                                else -> MonicaIcons.Action.folder
                                            },
                                        ) {
                                            val externalSourceSelected = sourceKey != null && sourceKey != "local"
                                            if (filter == AuthenticatorListFilter.LOCAL || externalSourceSelected) {
                                                requestSecondaryFilterSourceChange(state, { expanded = false }) { onFilterSelected(filter) }
                                            } else onFilterSelected(filter)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else Box {
        IconButton(onClick = { expanded = true }) {
            Icon(MonicaIcons.Action.folder, contentDescription = stringResource(Res.string.kmp_ui_authenticator_source_and_category))
        }
        MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            style = MonicaMenuStyle.CHOICE) {
            filters.forEach { (filter, label) ->
                MonicaDropdownMenuItem(
                    text = { Text(label) },
                    trailingIcon = if (selectedCategoryId == null && selectedFilter == filter) {
                        { Icon(MonicaIcons.Action.check, contentDescription = null) }
                    } else null,
                    onClick = { onFilterSelected(filter); expanded = false },
                    selected = selectedCategoryId == null && selectedFilter == filter)
            }
            if (categories.isNotEmpty()) {
                HorizontalDivider()
                categories.forEach { category ->
                    MonicaDropdownMenuItem(
                        text = { Text(category.name) },
                        leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
                        trailingIcon = if (selectedCategoryId == category.id) {
                            { Icon(MonicaIcons.Action.check, contentDescription = null) }
                        } else null,
                        onClick = { onCategorySelected(category.id); expanded = false },
                        selected = selectedCategoryId == category.id)
                }
            }
            extraMenuContent { expanded = false }
        }
    }
}

private fun matchesAuthenticatorFilter(
    item: VaultSecureItem,
    filter: AuthenticatorListFilter,
    categoryId: String?,
): Boolean {
    if (categoryId != null) return item.categoryId == categoryId
    return when (filter) {
        AuthenticatorListFilter.ALL -> true
        AuthenticatorListFilter.LOCAL -> item.keepassDatabaseId == null && item.mdbxDatabaseId == null && item.bitwardenVaultId == null
        AuthenticatorListFilter.FAVORITES -> item.isFavorite
        AuthenticatorListFilter.UNCATEGORIZED -> item.categoryId == null && item.keepassGroupPath.isNullOrBlank() && item.bitwardenFolderId.isNullOrBlank()
        AuthenticatorListFilter.KEEPASS -> item.keepassDatabaseId != null
        AuthenticatorListFilter.MDBX -> item.mdbxDatabaseId != null
        AuthenticatorListFilter.BITWARDEN -> item.bitwardenVaultId != null
    }
}

@Composable
private fun authenticatorFilterTitle(
    filter: AuthenticatorListFilter,
    categoryId: String?,
    categories: List<VaultCategory>,
): String = categoryId?.let { selected -> categories.firstOrNull { it.id == selected }?.name }
    ?: when (filter) {
        AuthenticatorListFilter.ALL -> stringResource(Res.string.nav_authenticator)
        AuthenticatorListFilter.LOCAL -> "Monica"
        AuthenticatorListFilter.FAVORITES -> stringResource(Res.string.filter_starred)
        AuthenticatorListFilter.UNCATEGORIZED -> stringResource(Res.string.filter_uncategorized)
        AuthenticatorListFilter.KEEPASS -> "KeePass"
        AuthenticatorListFilter.MDBX -> "MDBX"
        AuthenticatorListFilter.BITWARDEN -> "Bitwarden"
    }

@Composable
private fun AuthenticatorStorageCard(
    item: VaultSecureItem?,
    categories: List<VaultCategory>,
    selectedCategoryId: String?,
    onCategorySelected: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val categoryName = categories.firstOrNull { it.id == selectedCategoryId }?.name ?: stringResource(Res.string.category_none)
    Box {
        Surface(onClick = { expanded = !expanded }, modifier = Modifier.testTag("item_editor_storage"),
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Navigation.authenticator, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondary)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.storage_location), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text("${authenticatorStorageLabel(item)} · $categoryName", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = .78f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(androidx.compose.material.icons.Icons.Default.UnfoldMore, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            style = MonicaMenuStyle.CHOICE) {
                MonicaDropdownMenuItem(
                    text = { Text(stringResource(Res.string.password_list_quick_filter_uncategorized)) },
                    trailingIcon = if (selectedCategoryId == null) {
                        { Icon(MonicaIcons.Action.check, contentDescription = null) }
                    } else null,
                    onClick = { onCategorySelected(null); expanded = false },
                    selected = selectedCategoryId == null,
                    leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) })
                categories.forEach { category ->
                    MonicaDropdownMenuItem(
                        text = { Text(category.name) },
                        trailingIcon = if (selectedCategoryId == category.id) {
                            { Icon(MonicaIcons.Action.check, contentDescription = null) }
                        } else null,
                        onClick = { onCategorySelected(category.id); expanded = false },
                        selected = selectedCategoryId == category.id,
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) })
                }
        }
    }
}

@Composable
private fun AuthenticatorInlinePreview(data: VaultAuthenticatorData, nowSeconds: Long) {
    val code = generateVaultOtp(data, nowSeconds)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            tonalElevation = 1.dp,
        ) {
            Text(
                if (code.isEmpty()) otpUnavailableText(data) else formatAuthenticatorCode(code),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        if (code.isNotEmpty()) {
            val isHotp = data.otpType == VaultOtpType.HOTP
            Surface(
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                color = if (isHotp) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        if (isHotp) data.counter.toString() else vaultOtpRemainingSeconds(data, nowSeconds).toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isHotp) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthenticatorCollapsibleSection(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f,
        animationSpec = if (reduceAnimations) snap() else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(interactionSource = interactions, indication = null, role = Role.Button) { onExpandedChange(!expanded) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                DisclosureIcon(interactions, MonicaIcons.Action.expandMore,
                    Modifier.size(24.dp).graphicsLayer { rotationZ = rotation },
                    stringResource(if (expanded) Res.string.collapse else Res.string.expand))
            }
            AuthenticatorExpandableContent(expanded, reduceAnimations) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun <T> AuthenticatorDropdownField(
    label: String,
    value: String,
    icon: ImageVector,
    options: List<Pair<T, String>>,
    onSelected: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        ) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge)
            }
            Icon(MonicaIcons.Action.expandMore, contentDescription = null)
        }
        MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            style = MonicaMenuStyle.CHOICE) {
            options.forEach { (option, optionLabel) ->
                MonicaDropdownMenuItem(
                    text = { Text(optionLabel) },
                    trailingIcon = if (optionLabel == value) {
                        { Icon(MonicaIcons.Action.check, contentDescription = null) }
                    } else null,
                    onClick = { onSelected(option); expanded = false },
                    selected = optionLabel == value)
            }
        }
    }
}

@Composable
private fun AuthenticatorNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    supporting: String,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.filter(Char::isDigit)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        supportingText = { Text(supporting) },
        enabled = enabled,
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
    )
}

@Composable
internal fun SensitiveEditorField(value: String, onValueChange: (String) -> Unit, label: String) {
    var visible by remember(com.monicapass.kmp.ui.platform.LocalAppResumed.current, androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused) { mutableStateOf(false) }
    AuthenticatorEditorTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                    contentDescription = if (visible) stringResource(Res.string.migration_wallet_hide) else stringResource(Res.string.migration_wallet_show),
                )
            }
        },
        shape = RoundedCornerShape(12.dp),
    )
}

@Composable
private fun AuthenticatorIconPickerDialog(
    currentType: String,
    currentValue: String?,
    otpType: VaultOtpType,
    onSelect: (String, String?) -> Unit,
    onDismiss: () -> Unit,
) = EntryIconPicker(currentType, currentValue, allowEmoji = false, onSelect = onSelect, onDismiss = onDismiss)

@Composable
internal fun AuthenticatorPasswordPickerDialog(
    entries: List<VaultEntry>,
    selectedId: String?,
    onSelect: (VaultEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        title = {
            Text(
                stringResource(Res.string.select_password_to_bind),
                style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            if (entries.isEmpty()) {
                Text(stringResource(Res.string.kmp_ui_no_password_entries_are_available_to_link), color = colors.onSurfaceVariant)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(entries, key = VaultEntry::id) { entry ->
                        val isSelected = entry.id == selectedId
                        Surface(
                            modifier = Modifier.fillMaxWidth().rowAction { onSelect(entry) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
                            border = if (isSelected) BorderStroke(1.5.dp, colors.primary) else null,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(MonicaIcons.Navigation.passwords, contentDescription = null, tint = if (isSelected) colors.onSecondaryContainer else colors.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.title, fontWeight = FontWeight.SemiBold, color = if (isSelected) colors.onSecondaryContainer else colors.onSurface)
                                    Text(
                                        listOf(entry.username, entry.website).filter(String::isNotBlank).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isSelected) colors.onSecondaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (isSelected) Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.local_settings_selected), tint = colors.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
    )
}

@Composable
internal fun otpTypeLabel(type: VaultOtpType): String = stringResource(when (type) {
    VaultOtpType.TOTP -> Res.string.otp_type_totp
    VaultOtpType.HOTP -> Res.string.otp_type_hotp
    VaultOtpType.STEAM -> Res.string.otp_type_steam
    VaultOtpType.YANDEX -> Res.string.otp_type_yandex
    VaultOtpType.MOTP -> Res.string.otp_type_motp
})

private fun authenticatorIconFor(type: String, value: String?, otpType: VaultOtpType): ImageVector = when {
    type == VaultEntry.ICON_TYPE_SIMPLE -> when (value?.lowercase()) {
        "key" -> MonicaIcons.Navigation.passkey
        "account" -> MonicaIcons.Field.account
        "website" -> MonicaIcons.Field.website
        "lock" -> MonicaIcons.Navigation.passwords
        "steam" -> MonicaIcons.Navigation.steam
        else -> MonicaIcons.Navigation.authenticator
    }
    type == VaultEntry.ICON_TYPE_UPLOADED -> MonicaIcons.Action.image
    type == VaultEntry.ICON_TYPE_FAVICON -> MonicaIcons.Field.website
    otpType == VaultOtpType.STEAM -> MonicaIcons.Navigation.steam
    else -> MonicaIcons.Navigation.authenticator
}

@Composable
internal fun AuthenticatorLeadingIcon(
    item: VaultSecureItem,
    data: VaultAuthenticatorData,
    customization: UiCustomizationPreferences,
    compact: Boolean = false,
    active: Boolean = false,
) {
    if (!customization.iconCardsEnabled || !customization.authenticatorPageIconEnabled) return
    val fallback = "steam".takeIf { data.otpType == VaultOtpType.STEAM }
    val hasMatchedIcon = resolveEntryIcon(data.customIconType, data.customIconValue, data.link,
        data.issuer.ifBlank { item.title }, data.associatedApp, fallback).matched
    if (!hasMatchedIcon && customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_HIDE) return
    Surface(modifier = Modifier.size(if (compact) 30.dp else 40.dp),
        shape = if (isDesktopUi) selectionBadgeShape(active) else CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            EntryIconContent(data.customIconType, data.customIconValue, data.link, data.issuer.ifBlank { item.title }, data.associatedApp,
                fallbackBrand = fallback, defaultIcon = authenticatorIconFor(data.customIconType, data.customIconValue, data.otpType),
                size = if (compact) 22.dp else 26.dp,
                initialWhenUnmatched = customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL)
        }
    }
    Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
}

@Composable
private fun PasskeyLeadingIcon(
    passkey: VaultPasskey,
    active: Boolean,
    customization: UiCustomizationPreferences,
) {
    if (!customization.iconCardsEnabled || !customization.passkeyPageIconEnabled) return
    val hasMatchedIcon = !passkey.iconUrl.isNullOrBlank()
    if (!hasMatchedIcon && customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_HIDE) {
        return
    }
    Surface(
        modifier = Modifier.size(40.dp),
        shape = if (isDesktopUi) selectionBadgeShape(active) else CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (!hasMatchedIcon &&
                customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL
            ) {
                Text(
                    text = resolveIconInitial(passkey.rpId, passkey.displayTitle()),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Icon(
                    if (hasMatchedIcon) MonicaIcons.Field.website else MonicaIcons.Navigation.passkey,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
    Spacer(Modifier.width(12.dp))
}

private fun resolveIconInitial(primary: String?, secondary: String?): String =
    sequenceOf(primary, secondary)
        .mapNotNull { source -> source?.trim()?.firstOrNull { !it.isWhitespace() } }
        .firstOrNull()
        ?.uppercaseChar()
        ?.toString()
        ?: "#"

private fun authenticatorStorageLabel(item: VaultSecureItem?): String = when {
    item?.bitwardenVaultId != null -> "Bitwarden"
    item?.keepassDatabaseId != null -> "KeePass"
    item?.mdbxDatabaseId != null -> "MDBX"
    else -> "Monica"
}

@Composable
private fun authenticatorStorageDescription(item: VaultSecureItem?): String = when (authenticatorStorageLabel(item)) {
    "Bitwarden" -> stringResource(Res.string.kmp_ui_preserve_bitwarden_source_identifier_edit_results_are_written_to_the_curren)
    "KeePass" -> stringResource(Res.string.kmp_ui_retain_the_keepass_database_and_group_identification_write_the_editing_resu)
    "MDBX" -> stringResource(Res.string.kmp_ui_preserve_mdbx_database_identifier_edit_results_are_written_to_the_current_m)
    else -> stringResource(Res.string.kmp_auth_local_storage_description)
}

internal data class AuthenticatorEditorDraft(
    val title: String,
    val notes: String,
    val secret: String,
    val issuer: String,
    val accountName: String,
    val otpType: VaultOtpType,
    val period: String,
    val digits: String,
    val algorithm: String,
    val counter: String,
    val pin: String,
    val isFavorite: Boolean,
    val categoryId: String?,
    val link: String,
    val associatedApp: String,
    val boundPasswordId: String?,
    val customIconType: String,
    val customIconValue: String?,
    val customIconUpdatedAt: Long,
    val steamDeviceId: String,
    val steamSerialNumber: String,
    val steamRevocationCode: String,
    val steamSharedSecretBase64: String,
    val steamIdentitySecret: String,
    val steamFingerprint: String,
    val steamTokenGid: String,
    val steamId: String,
    val steamAccessToken: String,
    val steamRefreshToken: String,
    val steamLoginSecure: String,
    val steamSessionId: String,
    val yandexAndroidTotp: Boolean = false,
    val mobileOtpAndroidDigits: Boolean = false,
) {
    val resolvedSecret: String
        get() = if (otpType == VaultOtpType.STEAM && steamSharedSecretBase64.isNotBlank()) {
            "steam://${steamSharedSecretBase64.trim()}"
        } else {
            secret.trim()
        }

    fun credentialValidationMessage(): String? {
        if (otpType == VaultOtpType.YANDEX && (!yandexAndroidTotp || pin.isNotBlank())) return OTP_UNSUPPORTED_ERROR
        if (resolvedSecret.isBlank()) return "请输入验证器密钥"
        if (otpType == VaultOtpType.MOTP && (pin.length != 4 || pin.any { !it.isDigit() })) {
            return "mOTP PIN 必须是 4 位数字"
        }
        if (otpType == VaultOtpType.HOTP && (counter.toLongOrNull() ?: -1L) < 0L) {
            return "HOTP 计数器必须是非负整数"
        }
        if (otpType == VaultOtpType.TOTP || otpType == VaultOtpType.YANDEX) {
            val parsedPeriod = period.toIntOrNull()
            if (parsedPeriod == null || parsedPeriod <= 0) return "otp:period"
        }
        if (otpType != VaultOtpType.STEAM && otpType != VaultOtpType.MOTP) {
            val parsedDigits = digits.toIntOrNull()
            if (parsedDigits == null || parsedDigits !in com.monicapass.kmp.domain.numericOtpDigits) return "otp:digits"
        }
        if (algorithm.uppercase() !in SUPPORTED_ALGORITHMS) return "请选择受支持的算法"
        // Android allows saving a numeric OTP secret even when the preview cannot derive a code.
        if (otpType !in BASE32_EDITOR_TYPES &&
            evaluateVaultOtp(buildAuthenticatorData(VaultAuthenticatorData("")), 0).code == null
        ) return OTP_INVALID_ERROR
        return null
    }

    fun saveValidationMessage(): String? = when {
        title.isBlank() -> "请输入验证器名称"
        else -> credentialValidationMessage()
    }

    val canSave: Boolean
        get() = saveValidationMessage() == null

    fun previewData(base: VaultAuthenticatorData): VaultAuthenticatorData? =
        if (credentialValidationMessage() == null) buildAuthenticatorData(base) else null

    fun buildAuthenticatorData(base: VaultAuthenticatorData): VaultAuthenticatorData = base.copy(
        secret = resolvedSecret,
        issuer = issuer,
        accountName = accountName,
        otpType = otpType,
        yandexAndroidTotp = otpType == VaultOtpType.YANDEX && yandexAndroidTotp,
        mobileOtpAndroidDigits = otpType == VaultOtpType.MOTP && mobileOtpAndroidDigits,
        period = when (otpType) { VaultOtpType.STEAM -> 30; VaultOtpType.MOTP -> 10; else -> period.toIntOrNull() ?: 30 },
        digits = when (otpType) { VaultOtpType.STEAM -> 5; VaultOtpType.MOTP -> 6; else -> digits.toIntOrNull() ?: 6 },
        algorithm = algorithm,
        counter = counter.toLongOrNull() ?: 0,
        pin = pin,
        link = link.trim(),
        associatedApp = associatedApp.trim(),
        customIconType = customIconType,
        customIconValue = customIconValue,
        customIconUpdatedAt = customIconUpdatedAt,
        boundPasswordId = boundPasswordId,
        steamDeviceId = steamDeviceId,
        steamSerialNumber = steamSerialNumber,
        steamRevocationCode = steamRevocationCode,
        steamSharedSecretBase64 = steamSharedSecretBase64,
        steamIdentitySecret = steamIdentitySecret,
        steamFingerprint = steamFingerprint,
        steamTokenGid = steamTokenGid,
        steamId = steamId,
        steamAccessToken = steamAccessToken,
        steamRefreshToken = steamRefreshToken,
        steamLoginSecure = steamLoginSecure,
        steamSessionId = steamSessionId,
    ).normalized()

    fun toItem(existing: VaultSecureItem?, createId: () -> String, newSortOrder: Int = 0): VaultSecureItem {
        require(canSave) { saveValidationMessage().orEmpty() }
        val data = buildAuthenticatorData(existing?.authenticator ?: VaultAuthenticatorData(""))
        return existing?.copy(
            title = title,
            notes = notes,
            isFavorite = isFavorite,
            categoryId = categoryId,
            authenticator = data,
        ) ?: VaultSecureItem(
            id = createId(),
            itemType = VaultSecureItemType.AUTHENTICATOR,
            title = title,
            notes = notes,
            isFavorite = isFavorite,
            sortOrder = newSortOrder,
            categoryId = categoryId,
            authenticator = data,
        )
    }

    fun applyImported(imported: VaultSecureItem): AuthenticatorEditorDraft {
        val data = imported.authenticator ?: return this
        return copy(
            title = title.ifBlank { imported.title },
            secret = data.secret,
            issuer = data.issuer,
            accountName = data.accountName,
            otpType = data.otpType,
            yandexAndroidTotp = data.yandexAndroidTotp,
            mobileOtpAndroidDigits = data.mobileOtpAndroidDigits,
            period = data.period.toString(),
            digits = data.digits.toString(),
            algorithm = data.algorithm,
            counter = data.counter.toString(),
            pin = data.pin,
            link = data.link.ifBlank { link },
            associatedApp = data.associatedApp.ifBlank { associatedApp },
            steamDeviceId = data.steamDeviceId,
            steamSerialNumber = data.steamSerialNumber,
            steamRevocationCode = data.steamRevocationCode,
            steamSharedSecretBase64 = data.steamSharedSecretBase64,
            steamIdentitySecret = data.steamIdentitySecret,
            steamFingerprint = data.steamFingerprint,
            steamTokenGid = data.steamTokenGid,
            steamId = data.steamId,
            steamAccessToken = data.steamAccessToken,
            steamRefreshToken = data.steamRefreshToken,
            steamLoginSecure = data.steamLoginSecure,
            steamSessionId = data.steamSessionId,
        )
    }

    companion object {
        private val SUPPORTED_ALGORITHMS = setOf("SHA1", "SHA256", "SHA512")

        fun from(item: VaultSecureItem?, initialOtpType: VaultOtpType?): AuthenticatorEditorDraft {
            val initial = item?.authenticator ?: VaultAuthenticatorData("")
            val resolvedType = initialOtpType ?: initial.otpType
            return AuthenticatorEditorDraft(
                title = item?.title.orEmpty(),
                notes = item?.notes.orEmpty(),
                secret = initial.secret,
                issuer = initial.issuer,
                accountName = initial.accountName,
                otpType = resolvedType,
                yandexAndroidTotp = initial.yandexAndroidTotp || (item == null && initialOtpType == VaultOtpType.YANDEX),
                mobileOtpAndroidDigits = initial.mobileOtpAndroidDigits || (item == null && initialOtpType == VaultOtpType.MOTP),
                period = when (resolvedType) { VaultOtpType.STEAM -> "30"; VaultOtpType.MOTP -> "10"; else -> initial.period.toString() },
                digits = when (resolvedType) { VaultOtpType.STEAM -> "5"; VaultOtpType.MOTP -> "6"; else -> initial.digits.toString() },
                algorithm = initial.algorithm,
                counter = initial.counter.toString(),
                pin = initial.pin,
                isFavorite = item?.isFavorite == true,
                categoryId = item?.categoryId,
                link = initial.link,
                associatedApp = initial.associatedApp,
                boundPasswordId = initial.boundPasswordId,
                customIconType = initial.customIconType,
                customIconValue = initial.customIconValue,
                customIconUpdatedAt = initial.customIconUpdatedAt,
                steamDeviceId = initial.steamDeviceId,
                steamSerialNumber = initial.steamSerialNumber,
                steamRevocationCode = initial.steamRevocationCode,
                steamSharedSecretBase64 = initial.steamSharedSecretBase64,
                steamIdentitySecret = initial.steamIdentitySecret,
                steamFingerprint = initial.steamFingerprint,
                steamTokenGid = initial.steamTokenGid,
                steamId = initial.steamId,
                steamAccessToken = initial.steamAccessToken,
                steamRefreshToken = initial.steamRefreshToken,
                steamLoginSecure = initial.steamLoginSecure,
                steamSessionId = initial.steamSessionId,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatorListScaffold(
    state: VaultAppState,
    modifier: Modifier = Modifier,
    sectionHeader: @Composable () -> Unit,
    splitListWidth: androidx.compose.ui.unit.Dp? = null,
    editorPane: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    var showManualImport by remember { mutableStateOf(false) }
    var manualPayload by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionMode by remember { mutableStateOf(false) }
    fun exitSelection() { selectionMode = false; selectedIds = emptySet() }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var selectedFilter by remember { mutableStateOf(AuthenticatorListFilter.ALL) }
    var itemToDelete by remember { mutableStateOf<VaultSecureItem?>(null) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var showTopActionsMenu by remember { mutableStateOf(false) }
    val customization = state.uiCustomizationPreferences
    val progressMillisState = rememberAuthenticatorClock(customization.validatorSmoothProgress)
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id }
    }

    if (splitListWidth == null && state.isSecondaryEditorOpen) {
        AuthenticatorEditor(
            state = state,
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
    if (splitListWidth == null && detailItem != null) {
        AuthenticatorDetailPage(
            item = detailItem,
            state = state,
            onBack = state::closeSecondaryDetail,
            modifier = modifier,
        )
        return
    }

    val sourceKey = state.secondarySourceKey(VaultDestination.AUTHENTICATOR)
    val sourceTiles = state.providers.sourceTiles()
    val effectiveSource = sourceKey?.takeIf { it == "local" || sourceTiles.any { tile -> tile.key == it } }
    LaunchedEffect(sourceKey, sourceTiles) {
        if (sourceKey != null && effectiveSource == null) state.selectSecondarySource(VaultDestination.AUTHENTICATOR, null)
    }
    val showLocal = effectiveSource == null || effectiveSource == "local"
    LaunchedEffect(effectiveSource) {
        if (showLocal) return@LaunchedEffect
        selectedCategoryId = null
        selectedFilter = AuthenticatorListFilter.ALL
        selectedIds = emptySet()
    }
    var nativeRowCount by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val filteredItems = if (!showLocal) emptyList() else state.visibleSecureItems(VaultSecureItemType.AUTHENTICATOR)
        .filter { item -> matchesAuthenticatorFilter(item, selectedFilter, selectedCategoryId) }
        .sortedWith(compareBy<VaultSecureItem>({ it.sortOrder }, { it.title.lowercase() }, { it.id }))
    val hasUnifiedTimedItems = filteredItems.any { item ->
        val data = item.authenticator
        data != null && data.otpType != VaultOtpType.HOTP && vaultOtpPeriodSeconds(data) in setOf(30, 60)
    }
    val unifiedProgressEnabled = customization.validatorUnifiedProgressBar ==
        UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED && hasUnifiedTimedItems
    com.monicapass.kmp.ui.platform.PlatformBackHandler(selectionMode) { exitSelection() }
    LaunchedEffect(filteredItems.map { it.id }) {
        selectedIds = selectedIds.intersect(filteredItems.mapTo(mutableSetOf()) { it.id })
        if (selectedIds.isEmpty()) selectionMode = false
    }
    val selectedTile = sourceTiles.firstOrNull { it.key == effectiveSource }
    val topBarTitle = if (!hasDatabaseSidebar && selectedCategoryId == null && selectedFilter == AuthenticatorListFilter.ALL && selectedTile != null) {
        selectedTile.name
    } else authenticatorFilterTitle(selectedFilter, selectedCategoryId, state.categoryRecords)
    val clipboard = LocalSensitiveClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val session = state.desktopSessionVersion
    val resumed by androidx.compose.runtime.rememberUpdatedState(com.monicapass.kmp.ui.platform.LocalAppResumed.current)
    val snackbar = remember(session, resumed) { SnackbarHostState() }
    var noticeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val copiedMessage = stringResource(Res.string.verification_code_copied)
    val failedMessage = stringResource(Res.string.authenticator_clipboard_failed)
    fun copyCode(code: String) {
        clipboardScope.launch {
            fun current() = state.isUnlocked && resumed && state.desktopSessionVersion == session
            val copied = try { clipboard.copySensitiveIfCurrent(code, current = ::current) }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_: Exception) { false }
            if (current()) {
                noticeJob?.cancel()
                noticeJob = clipboardScope.launch { snackbar.showSnackbar(if (copied) copiedMessage else failedMessage) }
            }
        }
    }
    CatalogPageScaffold(state,
        modifier = modifier,
        hasInternalSplit = splitListWidth != null,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text(stringResource(Res.string.selected_items, selectedIds.size), Modifier.testTag("authenticator_selection_count")) },
                    navigationIcon = {
                        IconButton(onClick = { exitSelection() }, modifier = Modifier.testTag("authenticator_selection_exit")) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.cancel))
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            val visibleIds = filteredItems.mapTo(linkedSetOf(), VaultSecureItem::id)
                            if (selectedIds.containsAll(visibleIds)) exitSelection() else selectedIds = visibleIds
                        }, modifier = Modifier.testTag("authenticator_selection_all")) { Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.multi_del_select_all)) }
                        IconButton(onClick = {
                            state.toggleSecureItemsFavorite(selectedIds)
                            exitSelection()
                        }, enabled = selectedIds.isNotEmpty(), modifier = Modifier.testTag("authenticator_selection_favorite")) { Icon(MonicaIcons.Action.favorite, contentDescription = stringResource(Res.string.add_to_favorites)) }
                        IconButton(onClick = { showCategoryPicker = true }, enabled = selectedIds.isNotEmpty(), modifier = Modifier.testTag("authenticator_selection_move")) {
                            Icon(MonicaIcons.Action.folder, contentDescription = stringResource(Res.string.move_to_category))
                        }
                        IconButton(onClick = { showBatchDelete = true }, enabled = selectedIds.isNotEmpty(), modifier = Modifier.testTag("authenticator_selection_delete")) {
                            Icon(MonicaIcons.Action.delete, contentDescription = stringResource(Res.string.delete))
                        }
                    },
                )
            } else {
                SecondaryExpressiveTopBar(
                    state = state,
                    title = topBarTitle,
                    searchHint = stringResource(Res.string.search_authenticator),
                    leadingActions = {
                        AuthenticatorListFilterAction(
                            state = state,
                            items = state.secureItems.filter { it.itemType == VaultSecureItemType.AUTHENTICATOR && !it.isDeleted },
                            categories = state.categoryRecords,
                            selectedFilter = selectedFilter,
                            selectedCategoryId = selectedCategoryId,
                            sourceKey = effectiveSource,
                            onFilterSelected = {
                                selectedFilter = it
                                selectedCategoryId = null
                                if (it == AuthenticatorListFilter.LOCAL) state.selectSecondarySource(VaultDestination.AUTHENTICATOR, "local")
                                else if (!showLocal) state.selectSecondarySource(VaultDestination.AUTHENTICATOR, null)
                                exitSelection()
                            },
                            onCategorySelected = {
                                selectedFilter = AuthenticatorListFilter.ALL
                                selectedCategoryId = it
                                if (it != null && !showLocal) state.selectSecondarySource(VaultDestination.AUTHENTICATOR, "local")
                                exitSelection()
                            },
                            onSelectExternalSource = {
                                selectedCategoryId = null
                                if (selectedFilter == AuthenticatorListFilter.LOCAL) selectedFilter = AuthenticatorListFilter.ALL
                            },
                            extraMenuContent = { dismiss ->
                                SecondaryDatabaseMenuItems(
                                    state = state,
                                    destination = VaultDestination.AUTHENTICATOR,
                                    sourceKey = effectiveSource,
                                    menuTagPrefix = "authenticator_menu_source",
                                    onDismiss = dismiss,
                                    onSelectExternalSource = {
                                        selectedCategoryId = null
                                        if (selectedFilter == AuthenticatorListFilter.LOCAL) selectedFilter = AuthenticatorListFilter.ALL
                                    },
                                )
                            },
                        )
                    },
                    actions = {
                        if (isDesktopUi) DesktopToolbarAdd(stringResource(Res.string.add_totp_title)) {
                            state.openSecondaryEditor(null)
                        }
                        Box {
                            IconButton(onClick = { showTopActionsMenu = true }, modifier = Modifier.testTag("authenticator_list_more")) {
                                Icon(MonicaIcons.Action.more, contentDescription = stringResource(Res.string.kmp_ui_more_options))
                            }
                            MonicaDropdownMenu(
                                expanded = showTopActionsMenu,
                                onDismissRequest = { showTopActionsMenu = false }) {
                                if (!com.monicapass.kmp.ui.desktop.isDesktopUi) MonicaDropdownMenuItem(
                                    text = { Text(stringResource(if (state.authenticatorLayoutMode == "TILE") Res.string.migration_auth_list_layout else Res.string.migration_auth_tile_layout)) },
                                    leadingIcon = { Icon(if (state.authenticatorLayoutMode == "TILE") MonicaIcons.Action.list else MonicaIcons.Action.grid, null) },
                                    onClick = { state.updateAuthenticatorLayoutMode(if (state.authenticatorLayoutMode == "TILE") "LIST" else "TILE"); showTopActionsMenu = false })
                                if (state.qrScanAvailable) {
                                    MonicaDropdownMenuItem(
                                        text = { Text(stringResource(Res.string.quick_action_scan_qr)) },
                                        modifier = Modifier.testTag("authenticator_list_scan"),
                                        leadingIcon = { Icon(MonicaIcons.Action.scan, contentDescription = null) },
                                        onClick = { showTopActionsMenu = false; state.scanQrCode(selectedCategoryId) })
                                }
                                MonicaDropdownMenuItem(
                                    text = { Text(stringResource(Res.string.auth_backup_import)) },
                                    modifier = Modifier.testTag("authenticator_list_backup"),
                                    leadingIcon = { Icon(MonicaIcons.Action.importFile, contentDescription = null) },
                                    onClick = { showTopActionsMenu = false; state.chooseAuthenticatorBackup(selectedCategoryId) })
                                MonicaDropdownMenuItem(
                                    text = { Text(stringResource(Res.string.totp_import_uri_action)) },
                                    modifier = Modifier.testTag("authenticator_list_import"),
                                    leadingIcon = { Icon(MonicaIcons.Action.add, contentDescription = null) },
                                    onClick = { showTopActionsMenu = false; manualPayload = ""; showManualImport = true })
                                MonicaDropdownMenuItem(
                                    text = { Text(stringResource(if (state.shouldAutoHideBottomNavigation) Res.string.nav_settings else Res.string.extensions_totp_settings)) },
                                    leadingIcon = { Icon(MonicaIcons.Navigation.settings, contentDescription = null) },
                                    onClick = {
                                        showTopActionsMenu = false
                                        state.selectDestination(com.monicapass.kmp.presentation.VaultDestination.SETTINGS)
                                    })
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!isDesktopUi && !selectionMode) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FloatingActionButton(onClick = { state.openSecondaryEditor(null) }) {
                    Icon(MonicaIcons.Action.add, contentDescription = stringResource(Res.string.add_totp_title))
                }
            }
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            val listModifier = splitListWidth?.let { Modifier.width(it).fillMaxHeight().testTag("desktop_master_list") }
                ?: Modifier.fillMaxSize()
            Column(listModifier) {
                if (!selectionMode) sectionHeader()
                if (isDesktopUi && !selectionMode && (sourceTiles.isNotEmpty() || effectiveSource != null)) {
                    SecondaryQuickFilterBar(
                        state = state,
                        destination = VaultDestination.AUTHENTICATOR,
                        sourceKey = effectiveSource,
                        barTag = "authenticator_quick_shortcuts",
                        chipTag = "authenticator_quick_database",
                        menuTagPrefix = "authenticator_quick_source",
                        onSelectExternalSource = {
                            selectedCategoryId = null
                            if (selectedFilter == AuthenticatorListFilter.LOCAL) selectedFilter = AuthenticatorListFilter.ALL
                        },
                    ) {
                        ExpressiveFilterChip(
                            selected = selectedCategoryId == null && selectedFilter == AuthenticatorListFilter.FAVORITES,
                            onClick = {
                                selectedCategoryId = null
                                selectedFilter = if (selectedFilter == AuthenticatorListFilter.FAVORITES) AuthenticatorListFilter.ALL else AuthenticatorListFilter.FAVORITES
                                if (!showLocal) state.selectSecondarySource(VaultDestination.AUTHENTICATOR, null)
                            },
                            label = { Text(stringResource(Res.string.filter_starred)) },
                            animated = !state.reduceAnimations,
                            leadingIcon = {
                                Icon(
                                    if (selectedCategoryId == null && selectedFilter == AuthenticatorListFilter.FAVORITES) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                    contentDescription = null,
                                    modifier = Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize),
                                )
                            },
                            modifier = Modifier.testTag("authenticator_quick_starred"),
                        )
                        ExpressiveFilterChip(
                            selected = selectedCategoryId == null && selectedFilter == AuthenticatorListFilter.UNCATEGORIZED,
                            onClick = {
                                selectedCategoryId = null
                                selectedFilter = if (selectedFilter == AuthenticatorListFilter.UNCATEGORIZED) AuthenticatorListFilter.ALL else AuthenticatorListFilter.UNCATEGORIZED
                                if (!showLocal) state.selectSecondarySource(VaultDestination.AUTHENTICATOR, null)
                            },
                            label = { Text(stringResource(Res.string.filter_uncategorized)) },
                            animated = !state.reduceAnimations,
                            leadingIcon = {
                                Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize))
                            },
                            modifier = Modifier.testTag("authenticator_quick_uncategorized"),
                        )
                    }
                }
                if (isDesktopUi && !selectionMode && effectiveSource != "local") {
                    NativeCatalogItemsSection(
                        state = state,
                        page = NativeItemPage.AUTHENTICATOR,
                        sourceFilter = effectiveSource,
                        searchQuery = state.searchQuery,
                        onVisibleCountChange = { nativeRowCount = it },
                    )
                } else LaunchedEffect(effectiveSource, selectionMode) { nativeRowCount = 0 }
                if (unifiedProgressEnabled) {
                    AuthenticatorUnifiedProgress(
                        nowMillisState = progressMillisState,
                        customization = customization,
                        modifier = Modifier.fillMaxWidth(),
                        timeOffsetSeconds = state.totpTimeOffsetSeconds,
                    )
                }
                if (filteredItems.isEmpty()) {
                    val emptyModifier = Modifier.weight(1f).fillMaxWidth()
                    if (isDesktopUi && nativeRowCount == 0 && state.searchQuery.isNotBlank()) {
                        Box(emptyModifier, contentAlignment = Alignment.Center) { SecondaryEmptyState(stringResource(Res.string.no_results)) }
                    } else if (!isDesktopUi || nativeRowCount == 0) {
                        AuthenticatorEmptyState(emptyModifier) { state.openSecondaryEditor(null) }
                    }
                } else {
                    AuthenticatorItemsPane(
                        state = state,
                        items = filteredItems,
                        selectedIds = selectedIds,
                        onSelect = { id ->
                            selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                            selectionMode = selectedIds.isNotEmpty()
                        },
                        onMoveSelection = { selectedIds = it; selectionMode = true; showCategoryPicker = true },
                        onDeleteSelection = { showBatchDelete = true },
                        onSetSelection = { ids -> selectedIds = ids; selectionMode = ids.isNotEmpty() },
                        onDelete = { itemToDelete = it },
                        onCopyCode = if (com.monicapass.kmp.ui.desktop.isDesktopUi) ::copyCode else null,
                        selectionMode = selectionMode,
                        pendingDeleteId = itemToDelete?.id,
                        interactionKey = selectedFilter to selectedCategoryId,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
            editorPane()
        }
    }

    itemToDelete?.let { item ->
        AuthenticatorDeleteDialog(state, listOf(item), onDismiss = { itemToDelete = null })
    }
    if (showBatchDelete) {
        AuthenticatorDeleteDialog(state, filteredItems.filter { it.id in selectedIds },
            onDismiss = { showBatchDelete = false }, onDeleted = { exitSelection() })
    }

    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.move_to_category)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        state.moveSecureItemsToCategory(selectedIds, null)
                        exitSelection()
                        showCategoryPicker = false
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.password_list_quick_filter_uncategorized), Modifier.fillMaxWidth()) }
                    state.categoryRecords.forEach { category ->
                        TextButton(onClick = {
                            state.moveSecureItemsToCategory(selectedIds, category.id)
                            exitSelection()
                            showCategoryPicker = false
                        }, modifier = Modifier.fillMaxWidth()) { Text(category.name, Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }

    if (showManualImport) {
        AlertDialog(
            onDismissRequest = { showManualImport = false },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.totp_import_uri_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(Res.string.google_migration_uri_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = manualPayload,
                        onValueChange = { manualPayload = it },
                        modifier = Modifier.fillMaxWidth().testTag("authenticator_list_import_uri"),
                        label = { Text(stringResource(Res.string.totp_import_uri_dialog_label)) },
                        shape = RoundedCornerShape(14.dp),
                        minLines = 3,
                        maxLines = 8,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.previewQrPayload(manualPayload, selectedCategoryId)
                        manualPayload = ""
                        showManualImport = false
                    },
                    enabled = manualPayload.isNotBlank(),
                    shape = CircleShape,
                ) { Text(stringResource(Res.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { showManualImport = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }
}

@Composable
internal fun AuthenticatorUnifiedProgress(
    nowMillisState: State<Long>,
    customization: UiCustomizationPreferences,
    modifier: Modifier = Modifier,
    timeOffsetSeconds: Int = 0,
) {
    val nowMillis = nowMillisState.value + timeOffsetSeconds * 1_000L
    val period = 30
    val progress = authenticatorProgress(period, nowMillis, customization.validatorSmoothProgress)
    val effectiveMillis = if (customization.validatorSmoothProgress) nowMillis else (nowMillis / 1_000L) * 1_000L
    val remaining = remainingSecondsForPeriod(effectiveMillis, period)
    val progressColor = if (remaining <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.weight(1f).height(12.dp),
        ) {
            AuthenticatorProgressBar(
                progress = progress,
                style = customization.validatorProgressBarStyle,
                activeColor = progressColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            "${remaining}s",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = progressColor,
        )
    }
}

@Composable
internal fun AuthenticatorProgressRow(
    data: VaultAuthenticatorData,
    nowMillisState: State<Long>,
    customization: UiCustomizationPreferences,
    timeOffsetSeconds: Int = 0,
) {
    val nowMillis = nowMillisState.value + timeOffsetSeconds * 1_000L
    val remaining = vaultOtpRemainingSeconds(data, nowMillis / 1_000)
    val progress = authenticatorProgress(vaultOtpPeriodSeconds(data), nowMillis, customization.validatorSmoothProgress)
    val progressColor = if (remaining <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            AuthenticatorProgressBar(
                progress = progress,
                style = customization.validatorProgressBarStyle,
                activeColor = progressColor,
            )
        }
        Text(
            "${remaining}s",
            modifier = Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (remaining <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AuthenticatorProgressBar(
    progress: Float,
    style: String,
    activeColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
    trackColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
) {
    val normalized = progress.coerceIn(0f, 1f)
    if (style == UiCustomizationPreferences.PROGRESS_STYLE_LINEAR) {
        LinearProgressIndicator(
            progress = { normalized },
            modifier = Modifier.fillMaxWidth(),
            color = activeColor,
            trackColor = trackColor,
        )
        return
    }
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val centerY = size.height / 2f
        drawLine(
            color = trackColor,
            start = androidx.compose.ui.geometry.Offset(0f, centerY),
            end = androidx.compose.ui.geometry.Offset(size.width, centerY),
            strokeWidth = 3f,
            cap = StrokeCap.Round,
        )
        val endX = size.width * normalized
        if (endX <= 0f) return@Canvas
        val path = Path().apply {
            moveTo(0f, centerY)
            var x = 0f
            while (x <= endX) {
                val y = centerY + sin((x / 18f) * PI).toFloat() * size.height * 0.28f
                lineTo(x, y)
                x += 2f
            }
        }
        drawPath(path, color = activeColor, style = Stroke(width = 3f, cap = StrokeCap.Round))
    }
}

private fun authenticatorProgress(
    periodSeconds: Int,
    nowMillis: Long,
    smooth: Boolean,
): Float {
    val periodMillis = periodSeconds.coerceAtLeast(1) * 1_000L
    val timestamp = if (smooth) nowMillis else (nowMillis / 1_000L) * 1_000L
    val elapsed = ((timestamp % periodMillis) + periodMillis) % periodMillis
    return elapsed.toFloat() / periodMillis.toFloat()
}

private fun remainingSecondsForPeriod(nowMillis: Long, periodSeconds: Int): Int {
    val periodMillis = periodSeconds.coerceAtLeast(1) * 1_000L
    val elapsed = ((nowMillis % periodMillis) + periodMillis) % periodMillis
    return ((periodMillis - elapsed + 999L) / 1_000L).toInt()
}

internal fun formatAuthenticatorCode(code: String): String = when (code.length) {
    5 -> "${code.take(2)} ${code.drop(2)}"
    6 -> "${code.take(3)} ${code.drop(3)}"
    8 -> "${code.take(4)} ${code.drop(4)}"
    else -> code
}

internal fun maskAuthenticatorCode(code: String): String = formatAuthenticatorCode("•".repeat(code.length))

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun AuthenticatorDetailPage(
    item: VaultSecureItem,
    state: VaultAppState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val data = item.authenticator ?: return
    var showDelete by remember(item.id) { mutableStateOf(false) }
    val nowSeconds = rememberAuthenticatorClock().value / 1_000L + state.totpTimeOffsetSeconds
    val active = com.monicapass.kmp.ui.platform.LocalAppResumed.current && androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var secretVisible by remember(item.id, data.secret, active) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val code = remember(data, nowSeconds) { generateVaultOtp(data, nowSeconds) }
    val linkedPassword = remember(state.entries, data.boundPasswordId) {
        state.entries.firstOrNull { it.id == data.boundPasswordId && !it.isDeleted && !it.isArchived }
    }
    val otpAuthUri = if (supportsOtpAuthExport(data)) buildOtpAuthUri(data) else null
    val remaining = remember(data, nowSeconds) { vaultOtpRemainingSeconds(data, nowSeconds) }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val embedded = desktop && com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly.current
    val editAction = ActionStripItem(MonicaIcons.Action.edit, stringResource(Res.string.edit), { state.openSecondaryEditor(item.id) })
    val desktopActions = listOf(
        ActionStripItem(if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
            stringResource(if (item.isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
            { state.toggleSecureItemFavorite(item.id) }),
        editAction,
        ActionStripItem(MonicaIcons.Action.delete, stringResource(Res.string.kmp_move_to_trash), { showDelete = true }, colors.error),
    )
    val copyCode: () -> Unit = {
        val copiedCode = vaultOtpCodeForCopy(
            data = data,
            currentSeconds = System.currentTimeMillis() / 1_000L + state.totpTimeOffsetSeconds,
            copyNextCodeWhenExpiring = state.uiCustomizationPreferences.copyNextCodeWhenExpiring,
        )
        if (copiedCode.isNotEmpty()) scope.launch { clipboard.copySensitive(copiedCode) }
    }
    val detailScroll = rememberScrollState()
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        topBar = {
            if (!embedded) Column(Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
                    ),
                    title = {
                        Text(
                            item.title,
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.developer_settings_back)) }
                    },
                    actions = { if (!desktop) {
                        IconButton(onClick = { state.toggleSecureItemFavorite(item.id) }) {
                            Icon(
                                if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                contentDescription = if (item.isFavorite) stringResource(Res.string.migration_notes_remove_from_favorites) else stringResource(Res.string.desktop_note_favorite),
                            )
                        }
                        IconButton(onClick = { state.openSecondaryEditor(item.id) }) {
                            Icon(MonicaIcons.Action.edit, contentDescription = stringResource(Res.string.timeline_op_update))
                        }
                        IconButton(onClick = { showDelete = true }) { Icon(MonicaIcons.Action.delete, contentDescription = stringResource(Res.string.kmp_move_to_trash)) }
                    } },
                )
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
            }
        },
        bottomBar = { if (desktop) com.monicapass.kmp.ui.components.DesktopDetailActionBar(desktopActions, editAction) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(detailScroll)
                    .padding(horizontal = if (desktop) 24.dp else 20.dp, vertical = if (desktop) 20.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier.then(if (desktop) Modifier.widthIn(max = 760.dp) else Modifier).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (!desktop) Text(item.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    if (desktop) {
                        DesktopAuthenticatorCode(item, data, state.uiCustomizationPreferences, embedded, code, remaining, copyCode)
                    } else {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = colors.primaryContainer),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(if (code.isEmpty()) otpUnavailableText(data) else code, style = MaterialTheme.typography.displaySmall, color = colors.onPrimaryContainer, fontWeight = FontWeight.Bold)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (remaining > 0) stringResource(Res.string.kmp_ui_refresh_in_value_s, remaining) else stringResource(Res.string.kmp_ui_counter_value, data.counter), modifier = Modifier.weight(1f), color = colors.onPrimaryContainer)
                                    IconButton(enabled = code.isNotEmpty(), onClick = copyCode) {
                                        Icon(MonicaIcons.Action.copy, contentDescription = stringResource(Res.string.copy_verification_code), tint = colors.onPrimaryContainer)
                                    }
                                }
                            }
                        }
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = if (desktop) DesktopExpressive.pane else MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceContainerHigh),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(if (desktop) 20.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (data.issuer.isNotBlank()) SensitiveDetailField(stringResource(Res.string.issuer), data.issuer)
                            if (data.accountName.isNotBlank()) SensitiveDetailField(stringResource(Res.string.field_account), data.accountName)
                            DetailField(stringResource(Res.string.common_account_template_type), data.otpType.name)
                            DetailField(stringResource(Res.string.migration_content_block_algorithm), if (data.otpType == VaultOtpType.MOTP) "MD5" else if (data.otpType == VaultOtpType.STEAM) "SHA1" else data.algorithm)
                            DetailField(stringResource(Res.string.kmp_ui_number_of_digits), data.digits.toString())
                            DetailField(stringResource(Res.string.kmp_ui_period), if (data.otpType != VaultOtpType.HOTP) stringResource(Res.string.kmp_ui_value_seconds, vaultOtpPeriodSeconds(data)) else stringResource(Res.string.kmp_ui_hotp_counter_value, data.counter))
                            if (desktop) {
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = colors.surfaceContainerLowest,
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(stringResource(Res.string.totp_secret), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                            Text(
                                                if (secretVisible) data.secret else "••••••••••••",
                                                fontFamily = FontFamily.Monospace,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(onClick = { secretVisible = !secretVisible }) {
                                            Icon(if (secretVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = stringResource(Res.string.migration_api_key_show))
                                        }
                                    }
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(Res.string.totp_secret), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
                                    Text(if (secretVisible) data.secret else "••••••••••••", maxLines = 1)
                                    IconButton(onClick = { secretVisible = !secretVisible }) {
                                        Icon(if (secretVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = stringResource(Res.string.migration_api_key_show))
                                    }
                                }
                            }
                        }
                    }
                    if (data.link.isNotBlank() || data.associatedApp.isNotBlank() || linkedPassword != null) {
                        PasswordDetailSurface(stringResource(Res.string.association_options)) {
                            if (data.link.isNotBlank()) SensitiveDetailField(stringResource(Res.string.associated_link), data.link)
                            if (data.associatedApp.isNotBlank()) SensitiveDetailField(stringResource(Res.string.associated_app), data.associatedApp)
                            if (linkedPassword != null) {
                                FilledTonalButton(onClick = { state.openLinkedPassword(linkedPassword.id) },
                                    modifier = Modifier.testTag("authenticator_open_password"), shapes = ButtonDefaults.shapes()) {
                                    Icon(MonicaIcons.Action.link, stringResource(Res.string.kmp_ui_view_linked_password))
                                    Spacer(Modifier.width(8.dp))
                                    Text(listOf(linkedPassword.title, linkedPassword.username).filter(String::isNotBlank).joinToString(" · "))
                                }
                            }
                        }
                    }
                    if (otpAuthUri == null) {
                        Text(stringResource(Res.string.kmp_otp_export_unavailable), color = colors.onSurfaceVariant)
                    }
                    if (desktop) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = { otpAuthUri?.let { uri -> scope.launch { clipboard.copySensitive(uri) } } },
                                enabled = otpAuthUri != null,
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Icon(MonicaIcons.Action.copy, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.kmp_ui_copy_otpauth_export_link))
                            }
                            OutlinedButton(
                                onClick = { state.exportAuthenticatorQr(item.id) },
                                enabled = otpAuthUri != null,
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Icon(MonicaIcons.Action.exportFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.kmp_ui_export_qr_code_png))
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { otpAuthUri?.let { uri -> scope.launch { clipboard.copySensitive(uri) } } },
                            enabled = otpAuthUri != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(MonicaIcons.Action.copy, contentDescription = null)
                            Text(stringResource(Res.string.kmp_ui_copy_otpauth_export_link))
                        }
                        OutlinedButton(
                            onClick = { state.exportAuthenticatorQr(item.id) },
                            enabled = otpAuthUri != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(MonicaIcons.Action.exportFile, contentDescription = null)
                            Text(stringResource(Res.string.kmp_ui_export_qr_code_png))
                        }
                    }
                    if (item.notes.isNotBlank()) {
                        if (desktop) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = DesktopExpressive.pane,
                                color = colors.surfaceContainerLow,
                            ) {
                                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(Res.string.passkey_remark), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colors.primary)
                                    Text(item.notes, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                }
                            }
                        } else {
                            HorizontalDivider()
                            Text(stringResource(Res.string.passkey_remark), style = MaterialTheme.typography.titleMedium)
                            Text(item.notes, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            if (desktop) {
                DesktopContentScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
    if (showDelete) AuthenticatorDeleteDialog(state, listOf(item),
        onDismiss = { showDelete = false }, onDeleted = onBack)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesktopAuthenticatorCode(
    item: VaultSecureItem,
    data: VaultAuthenticatorData,
    customization: UiCustomizationPreferences,
    embedded: Boolean,
    code: String,
    remaining: Int,
    onCopy: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val expiring = remaining in 1..5
    val subtitle = listOf(data.issuer, data.accountName).filter { it.isNotBlank() && it != item.title }.distinct().joinToString(" · ")
    if (embedded || subtitle.isNotBlank()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AuthenticatorLeadingIcon(item, data, customization, active = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (embedded) Text(item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
    Surface(modifier = Modifier.fillMaxWidth(), shape = DesktopExpressive.identity,
        color = if (expiring) colors.errorContainer else colors.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (code.isEmpty()) otpUnavailableText(data) else formatAuthenticatorCode(code),
                    modifier = Modifier.weight(1f).testTag("authenticator-detail-code"),
                    style = if (code.isEmpty()) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.displayMedium,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                    maxLines = if (code.isEmpty()) Int.MAX_VALUE else 1,
                    autoSize = if (code.isEmpty()) null else TextAutoSize.StepBased(12.sp, 44.sp, 1.sp),
                )
                FilledTonalIconButton(enabled = code.isNotEmpty(), onClick = onCopy, modifier = Modifier.size(48.dp)) {
                    Icon(MonicaIcons.Action.copy, stringResource(Res.string.copy_verification_code))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (remaining > 0) stringResource(Res.string.kmp_ui_refresh_in_value_s, remaining)
                    else stringResource(Res.string.kmp_ui_counter_value, data.counter), style = MaterialTheme.typography.labelLarge)
                if (remaining > 0) LinearProgressIndicator(
                    progress = { remaining.toFloat() / vaultOtpPeriodSeconds(data).coerceAtLeast(1) },
                    modifier = Modifier.weight(1f), color = if (expiring) colors.error else colors.primary,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasskeyVaultScreen(
    state: VaultAppState,
    modifier: Modifier = Modifier,
    sectionHeader: @Composable () -> Unit = {},
) {
    var favoritesOnly by remember { mutableStateOf(false) }
    var recentFirst by remember { mutableStateOf(false) }
    var showPhysicalKey by remember { mutableStateOf(false) }
    var showPasskeyActionsMenu by remember { mutableStateOf(false) }
    var showPasskeyDiagnostics by remember { mutableStateOf(false) }
    val resumed = com.monicapass.kmp.ui.platform.LocalAppResumed.current
    val session = remember { state.desktopSessionVersion }
    if (showPhysicalKey) {
        com.monicapass.kmp.passkey.PhysicalKeyPage(
            isCurrent = { resumed && state.isUnlocked && state.desktopSessionVersion == session && state.currentDestination == VaultDestination.PASSKEY },
            onBack = { showPhysicalKey = false })
        return
    }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    val sourceKey = state.secondarySourceKey(VaultDestination.PASSKEY)
    val sourceTiles = state.providers.sourceTiles()
    val effectiveSource = sourceKey?.takeIf { it == "local" || sourceTiles.any { tile -> tile.key == it } }
    LaunchedEffect(sourceKey, sourceTiles) {
        if (sourceKey != null && effectiveSource == null) state.selectSecondarySource(VaultDestination.PASSKEY, null)
    }
    val showLocal = effectiveSource == null || effectiveSource == "local"
    LaunchedEffect(effectiveSource) {
        if (showLocal) return@LaunchedEffect
        selectedCategoryId = null
        favoritesOnly = false
        recentFirst = false
    }
    var nativeRowCount by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val selectedTile = sourceTiles.firstOrNull { it.key == effectiveSource }
    val topBarTitle = state.categoryRecords.firstOrNull { it.id == selectedCategoryId }?.name
        ?: (if (hasDatabaseSidebar) null else selectedTile?.name)
        ?: stringResource(Res.string.nav_passkey)
    if (showPasskeyDiagnostics) {
        com.monicapass.kmp.ui.TrackDesktopModal()
        AlertDialog(
            onDismissRequest = { showPasskeyDiagnostics = false },
            shape = DesktopExpressive.dialog,
            title = {
                Text(
                    stringResource(Res.string.kmp_ui_passkey_metadata),
                    style = if (isDesktopUi) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(
                    Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    com.monicapass.kmp.ui.settings.PasskeyDiagnosticsContent(state, showManageAction = false)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showPasskeyDiagnostics = false },
                    modifier = Modifier.testTag("passkey_metadata_close"),
                ) { Text(stringResource(Res.string.close)) }
            },
        )
    }
    val detailItem = state.passkeyDetailItemId?.let { id -> state.passkeys.firstOrNull { it.id == id } }
    val detail: (@Composable (Modifier) -> Unit)? = detailItem?.let { passkey ->
        { pane ->
            androidx.compose.runtime.key(passkey.id) {
                PasskeyDetailPage(passkey, state, state::closeSecondaryDetail, pane)
            }
        }
    }
    if (!isDesktopUi && detail != null) {
        detail(modifier)
        return
    }
    CatalogPageScaffold(state,
        modifier = modifier.testTag("passkey_page"),
        localDetail = detail,
        emptyDetail = if (showLocal && state.passkeys.isNotEmpty()) { pane ->
            Box(pane, contentAlignment = Alignment.Center) {
                com.monicapass.kmp.ui.components.DesktopEmptyDetailPane(
                    icon = MonicaIcons.Navigation.passkey,
                    title = stringResource(Res.string.desktop_select_item),
                )
            }
        } else null,
        topBar = {
            SecondaryExpressiveTopBar(
                state = state,
                title = topBarTitle,
                searchHint = stringResource(Res.string.kmp_search_passkeys),
                leadingActions = {
                    if (isDesktopUi) {
                        var passkeyFilterOpen by remember { mutableStateOf(false) }
                        val sidebar = hasDatabaseSidebar
                        val passkeyActiveFilters = listOf(favoritesOnly, recentFirst, selectedCategoryId != null, !sidebar && effectiveSource != null).count { it }
                        val hasDatabases = !sidebar && (sourceTiles.isNotEmpty() || effectiveSource != null)
                        val sections = listOfNotNull(if (showLocal) "quick" else null, if (hasDatabases) "databases" else null, "folders")
                        val activeSections = buildSet {
                            if (!sidebar && effectiveSource != null) add("databases")
                            if (selectedCategoryId != null) add("folders")
                            if (favoritesOnly || recentFirst) add("quick")
                        }
                        if (!sidebar || effectiveSource == null || effectiveSource == "local") Box {
                            FilterMenuButton(passkeyActiveFilters, "passkey_filter_open") { passkeyFilterOpen = true }
                            if (passkeyFilterOpen) FilterMenuPanel(
                                width = 360.dp,
                                tag = "passkey_filter_menu",
                                order = sections,
                                editing = false,
                                sectionPrefix = "passkey_filter_section_",
                                closeTag = "passkey_filter_close",
                                dismiss = { passkeyFilterOpen = false },
                                initialSection = "folders",
                                activeCount = passkeyActiveFilters,
                                activeSections = activeSections,
                                footer = {
                                    DesktopFilterFooter(
                                        clearTag = "passkey_filter_clear",
                                        clear = {
                                            requestSecondaryFilterSourceChange(state, { passkeyFilterOpen = false }) {
                                                selectedCategoryId = null
                                                favoritesOnly = false
                                                recentFirst = false
                                                if (!sidebar) state.selectSecondarySource(VaultDestination.PASSKEY, null)
                                            }
                                        },
                                        done = { passkeyFilterOpen = false },
                                    )
                                },
                            ) { tab, query ->
                                FilterMenuList {
                                    when (tab) {
                                        "quick" -> {
                                            SecondaryFilterOption(state, favoritesOnly,
                                                stringResource(Res.string.password_list_quick_filter_favorite), "passkey_filter_favorites",
                                                icon = MonicaIcons.Action.favorite, role = Role.Checkbox) { favoritesOnly = !favoritesOnly }
                                            FilterGroupCard(title = stringResource(Res.string.migration_sort)) {
                                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    SecondaryFilterOption(state, !recentFirst, stringResource(Res.string.ime_sort_alphabetical),
                                                        "passkey_sort_name") { recentFirst = false }
                                                    SecondaryFilterOption(state, recentFirst, stringResource(Res.string.passkey_last_used),
                                                        "passkey_sort_recent") { recentFirst = true }
                                                }
                                            }
                                        }
                                        "databases" -> SecondaryFilterDatabasesContent(
                                            state = state,
                                            destination = VaultDestination.PASSKEY,
                                            sourceKey = effectiveSource,
                                            query = query,
                                            tagPrefix = "passkey_menu_source",
                                            onDismiss = { passkeyFilterOpen = false },
                                            onSelectExternalSource = { selectedCategoryId = null },
                                        )

                                        else -> SecondaryFilterCategoriesContent(
                                            state = state,
                                            categories = state.categoryRecords.sortedBy { it.sortOrder },
                                            selectedCategoryId = selectedCategoryId,
                                            query = query,
                                            allLabel = stringResource(Res.string.kmp_ui_all_categories),
                                            allTag = "passkey_filter_category_all",
                                            itemTagPrefix = "passkey_filter_category_",
                                            onSelectAll = { selectedCategoryId = null },
                                            onSelectCategory = { category ->
                                                val selectCategory = {
                                                    selectedCategoryId = category.id
                                                    if (!showLocal) state.selectSecondarySource(VaultDestination.PASSKEY, "local")
                                                }
                                                if (showLocal) selectCategory()
                                                else requestSecondaryFilterSourceChange(state, { passkeyFilterOpen = false }, selectCategory)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    } else SecondaryCategoryAction(
                        categories = state.categoryRecords,
                        selectedCategoryId = selectedCategoryId,
                        onSelect = {
                            selectedCategoryId = it
                            if (it != null && !showLocal) state.selectSecondarySource(VaultDestination.PASSKEY, "local")
                        },
                        extraMenuContent = { dismiss ->
                            SecondaryDatabaseMenuItems(
                                state = state,
                                destination = VaultDestination.PASSKEY,
                                sourceKey = effectiveSource,
                                menuTagPrefix = "passkey_menu_source",
                                onDismiss = dismiss,
                                onSelectExternalSource = { selectedCategoryId = null },
                            )
                        },
                    )
                },
                actions = {
                    Box {
                        IconButton(onClick = { showPasskeyActionsMenu = true }, modifier = Modifier.testTag("passkey_more")) {
                            Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options))
                        }
                        MonicaDropdownMenu(showPasskeyActionsMenu, { showPasskeyActionsMenu = false }) {
                            MonicaDropdownMenuItem(
                                text = { Text(stringResource(Res.string.hardware_key_title)) },
                                leadingIcon = { Icon(MonicaIcons.Navigation.passkey, null) },
                                modifier = Modifier.testTag("passkey_physical_key"),
                                onClick = { showPasskeyActionsMenu = false; showPhysicalKey = true })
                            if (isDesktopUi) MonicaDropdownMenuItem(
                                text = { Text(stringResource(Res.string.kmp_ui_passkey_metadata)) },
                                leadingIcon = { Icon(MonicaIcons.Field.security, null) },
                                modifier = Modifier.testTag("passkey_metadata_open"),
                                onClick = { showPasskeyActionsMenu = false; showPasskeyDiagnostics = true },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            sectionHeader()
            if (isDesktopUi && (sourceTiles.isNotEmpty() || effectiveSource != null)) {
                SecondaryQuickFilterBar(
                    state = state,
                    destination = VaultDestination.PASSKEY,
                    sourceKey = effectiveSource,
                    barTag = "passkey_quick_shortcuts",
                    chipTag = "passkey_quick_database",
                    menuTagPrefix = "passkey_quick_source",
                    onSelectExternalSource = { selectedCategoryId = null },
                )
            }
            if (isDesktopUi && effectiveSource != "local" && !favoritesOnly && selectedCategoryId == null) {
                NativeCatalogItemsSection(
                    state = state,
                    page = NativeItemPage.PASSKEY,
                    sourceFilter = effectiveSource,
                    searchQuery = state.searchQuery,
                    onVisibleCountChange = { nativeRowCount = it },
                )
            } else LaunchedEffect(effectiveSource) { nativeRowCount = 0 }
            PasskeyListContent(
                state = state,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                selectedCategoryId = selectedCategoryId,
                favoritesOnly = favoritesOnly,
                recentFirst = recentFirst,
                showLocal = showLocal,
                hasNativeRows = isDesktopUi && nativeRowCount > 0,
            )
        }
    }
}

@Composable
private fun PasskeyListContent(
    state: VaultAppState,
    modifier: Modifier = Modifier,
    selectedCategoryId: String? = null,
    favoritesOnly: Boolean,
    recentFirst: Boolean,
    showLocal: Boolean = true,
    hasNativeRows: Boolean = false,
) {
    val other = stringResource(Res.string.payment_account_type_other)
    val passkeys = if (!showLocal) emptyList() else state.visiblePasskeys.filter {
        (selectedCategoryId == null || it.categoryId == selectedCategoryId) && (!favoritesOnly || it.isFavorite)
    }
    val groups = remember(passkeys, recentFirst, other) {
        val sorted = if (recentFirst) passkeys.sortedByDescending { it.lastUsedAtEpochMillis } else passkeys
        val grouped = sorted.groupBy { it.rpId.ifBlank { it.rpName.ifBlank { other } } }.entries.toList()
        if (recentFirst) grouped else grouped.sortedBy { it.key.lowercase() }
    }
    // Each relying party contributes one header before its rows in the lazy list.
    val rowIndices = remember(groups) {
        buildMap {
            groups.forEachIndexed { groupIndex, group ->
                group.value.forEach { put(it.id, size + groupIndex + 1) }
            }
        }
    }
    val orderedIds = remember(rowIndices) { rowIndices.keys.toList() }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    val selectedIds = selection.intersect(rowIndices.keys)
    var anchor by remember { mutableStateOf<String?>(null) }
    var activeRow by remember { mutableStateOf<String?>(null) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val passkeyListState = rememberLazyListState()
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(orderedIds) {
        if (selectedIds != selection) {
            showBatchDelete = false
            showCategoryPicker = false
            selection = selectedIds
        }
        anchor = anchor?.takeIf { it in rowIndices }
        activeRow = activeRow?.takeIf { it in rowIndices }
    }
    fun modify(id: String, control: Boolean, shift: Boolean) {
        val next = desktopRangeSelection(orderedIds, selectedIds, anchor, id, control, shift)
        selection = next.ids
        anchor = next.anchor
        activeRow = id
        if (desktop) focus.requestFocus()
    }
    fun open(id: String) {
        selection = emptySet()
        anchor = id
        activeRow = id
        state.openPasskeyDetail(id)
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(selectedIds.isNotEmpty()) { selection = emptySet() }
    val keyboard = if (!desktop) Modifier else Modifier.focusRequester(focus).desktopListKeyboardNavigation(
        orderedIds, activeRow ?: state.passkeyDetailItemId,
        onActiveChange = { id ->
            activeRow = id
            scope.launch { passkeyListState.revealKeyboardItem(rowIndices.getValue(id), state.reduceAnimations) }
        },
        onOpen = ::open,
        onSelectAll = { selection = rowIndices.keys },
        onToggleSelection = { modify(it, true, false) },
        onRangeSelection = { start, id ->
            if (anchor == null) anchor = start
            modify(id, false, true)
        },
        pageSize = { passkeyListState.keyboardPageSize() },
    )
    val allFavorite = passkeys.none { it.id in selectedIds && !it.isFavorite }
    Box(modifier = modifier.then(keyboard)) {
        LazyColumn(
            state = passkeyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = if (selectedIds.isEmpty()) 16.dp else 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (passkeys.isEmpty() && !hasNativeRows) {
                item("empty") { SecondaryEmptyState(stringResource(Res.string.kmp_ui_no_passkey_yet)) }
            }
            groups.forEach { (rpId, groupItems) ->
                item("group:$rpId") {
                    PasskeyGroupHeader(
                        rpId = rpId,
                        rpName = groupItems.firstOrNull()?.rpName?.ifBlank { rpId } ?: rpId,
                        count = groupItems.size,
                    )
                }
                items(groupItems, key = { it.id }) { passkey ->
                    val interactions = remember { MutableInteractionSource() }
                    val hovered by interactions.collectIsHoveredAsState()
                    val selected = passkey.id in selectedIds
                    val highlighted = selected || (desktop && selectedIds.isEmpty() && (activeRow ?: state.passkeyDetailItemId) == passkey.id)
                    val ids = if (selected) selectedIds else setOf(passkey.id)
                    val favorite = if (selected) allFavorite else passkey.isFavorite
                    val actions = if (!desktop) emptyList() else listOf(
                        DesktopMenuAction(stringResource(Res.string.desktop_open_details), MonicaIcons.Field.document,
                            shortcut = DesktopMenuShortcut.OPEN, singleItemOnly = true) { open(passkey.id) },
                        DesktopMenuAction(stringResource(Res.string.desktop_select_item), MonicaIcons.Action.checklist,
                            group = DesktopMenuGroup.SELECTION, shortcut = DesktopMenuShortcut.SELECT) { modify(passkey.id, true, false) },
                        DesktopMenuAction(stringResource(if (favorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
                            MonicaIcons.Action.favorite, group = DesktopMenuGroup.ORGANIZE) { state.togglePasskeysFavorite(ids) },
                        DesktopMenuAction(stringResource(Res.string.move_to_category), MonicaIcons.Action.folder,
                            group = DesktopMenuGroup.ORGANIZE) { selection = ids; showCategoryPicker = true },
                        DesktopMenuAction(stringResource(Res.string.delete), MonicaIcons.Action.delete, destructive = true) {
                            selection = ids
                            showBatchDelete = true
                        },
                    ).withDesktopSelectionScope(ids.size)
                    DesktopItemContextMenu(actions) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().then(if (desktop) Modifier.hoverable(interactions) else Modifier),
                            shape = if (desktop) vaultRowShape(highlighted) else MaterialTheme.shapes.large,
                            color = if (desktop) vaultRowColor(highlighted, hovered) else if (selected) colors.primaryContainer else colors.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .then(if (desktop) Modifier.vaultSelectionMark(highlighted) else Modifier)
                                    .testTag("passkey-row-${passkey.id}")
                                    .rowMarker(interactions)
                                    .desktopItemClickable(
                                        desktopInteractionSource = interactions,
                                        onClick = {
                                            if (selectedIds.isNotEmpty()) modify(passkey.id, true, false) else open(passkey.id)
                                        },
                                        onLongClick = { modify(passkey.id, true, false) },
                                        onModifiedClick = { control, shift -> modify(passkey.id, control, shift) },
                                    ).padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PasskeyLeadingIcon(passkey, highlighted || hovered, state.uiCustomizationPreferences)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        passkey.displayTitle(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (desktop && highlighted) colors.onSecondaryContainer else colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val subtitle = if (desktop) listOf(passkey.userName, passkey.userDisplayName)
                                        .firstOrNull { it.isNotBlank() && it != passkey.displayTitle() }
                                    else passkey.rpName.ifBlank { passkey.rpId }
                                    if (subtitle != null) Text(
                                        subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (desktop && highlighted) colors.onSecondaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (passkey.isFavorite) Icon(MonicaIcons.Action.favorite, stringResource(Res.string.favorite),
                                    Modifier.padding(horizontal = 8.dp).size(18.dp), tint = colors.primary)
                                if (selectedIds.isNotEmpty()) {
                                    Checkbox(
                                        checked = selected,
                                        onCheckedChange = { modify(passkey.id, true, false) },
                                    )
                                } else {
                                    Icon(MonicaIcons.Navigation.forward, contentDescription = stringResource(Res.string.attachment_move_dialog_details), tint = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (desktop) {
            DesktopListScrollbar(passkeyListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
        if (selectedIds.isNotEmpty()) VaultSelectionBar(
            tag = "passkey", count = selectedIds.size, allSelected = selectedIds.size == orderedIds.size,
            allFavorite = allFavorite,
            onAll = { selection = if (selectedIds.size == orderedIds.size) emptySet() else rowIndices.keys },
            onFavorite = { state.togglePasskeysFavorite(selectedIds); selection = emptySet() },
            onMove = { showCategoryPicker = true }, onDelete = { showBatchDelete = true },
            onClose = { selection = emptySet() }, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
        )
    }

    if (showBatchDelete && selectedIds == selection && selectedIds.isNotEmpty()) AuthenticatorPasskeyDeleteDialog(state, selectedIds,
        onDismiss = { showBatchDelete = false }, onDeleted = { selection = emptySet() })
    if (showCategoryPicker && selectedIds == selection && selectedIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.move_to_category), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        state.movePasskeysToCategory(selectedIds, null)
                        selection = emptySet()
                        showCategoryPicker = false
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.password_list_quick_filter_uncategorized), Modifier.fillMaxWidth()) }
                    state.categoryRecords.forEach { category ->
                        TextButton(onClick = {
                            state.movePasskeysToCategory(selectedIds, category.id)
                            selection = emptySet()
                            showCategoryPicker = false
                        }, modifier = Modifier.fillMaxWidth()) { Text(category.name, Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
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
    val boundPassword = state.entries.firstOrNull { it.id == passkey.boundPasswordId && !it.isDeleted && !it.isArchived }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val editRemark = ActionStripItem(MonicaIcons.Action.edit, stringResource(Res.string.passkey_edit_remark), {
        remarkInput = passkey.notes
        showRemarkDialog = true
    })
    val passkeyActions = buildList {
        add(ActionStripItem(if (passkey.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
            stringResource(if (passkey.isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
            onClick = { state.togglePasskeyFavorite(passkey.id) }, modifier = Modifier.testTag("passkey_detail_favorite")))
        if (desktop) add(editRemark)
        else if (boundPassword == null) {
            add(ActionStripItem(MonicaIcons.Action.link, stringResource(Res.string.bind_password), onClick = { showPasswordPicker = true }))
        } else {
            add(
                ActionStripItem(
                    MonicaIcons.Navigation.forward,
                    stringResource(Res.string.kmp_ui_view_linked_password),
                    onClick = { state.openLinkedPassword(boundPassword.id) },
                ),
            )
            add(ActionStripItem(MonicaIcons.Action.link, stringResource(Res.string.kmp_ui_change_linked_password), onClick = { showPasswordPicker = true }))
            add(
                ActionStripItem(
                    MonicaIcons.Action.linkOff,
                    stringResource(Res.string.migration_password_unlink),
                    onClick = { state.savePasskey(passkey.copy(boundPasswordId = null)) },
                ),
            )
        }
        add(
            ActionStripItem(
                icon = MonicaIcons.Action.delete,
                contentDescription = stringResource(Res.string.attachment_delete),
                onClick = { showDeleteConfirm = true },
                tint = colors.error,
            ),
        )
    }
    val detailScroll = rememberScrollState()
    val embedded = com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly.current
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        topBar = {
            if (!desktop && !embedded) TopAppBar(
                title = { Text(passkey.displayTitle(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.developer_settings_back)) }
                },
                actions = {
                    IconButton(onClick = editRemark.onClick) {
                        Icon(MonicaIcons.Action.edit, stringResource(Res.string.passkey_edit_remark))
                    }
                },
            )
        },
        bottomBar = {
            if (desktop) {
                com.monicapass.kmp.ui.components.DesktopDetailActionBar(
                    actions = passkeyActions,
                    primaryAction = editRemark,
                )
            }
        },
        floatingActionButton = {
            if (!desktop) ActionStrip(
                actions = passkeyActions,
                containerColor = colors.tertiaryContainer,
                contentColor = colors.onTertiaryContainer,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(detailScroll),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .then(if (desktop) Modifier.widthIn(max = 880.dp) else Modifier)
                        .fillMaxWidth()
                        .padding(horizontal = if (desktop) 24.dp else 16.dp, vertical = if (desktop) 20.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (desktop) 12.dp else 16.dp),
                ) {
                    PasskeyHeroCard(passkey, editRemark.onClick, onBack = if (embedded) null else onBack)
                    PasskeyBindingCard(
                        boundPasswordTitle = boundPassword?.title ?: stringResource(Res.string.kmp_ui_no_linked_password),
                        account = boundPassword?.username.orEmpty(),
                        hasBoundPassword = boundPassword != null,
                        onBind = { showPasswordPicker = true },
                        onOpen = { boundPassword?.let { state.openLinkedPassword(it.id) } },
                        onUnbind = { state.savePasskey(passkey.copy(boundPasswordId = null)) },
                    )
                    val activityCard: @Composable (Modifier) -> Unit = { cardMod ->
                        PasskeySectionCard(stringResource(Res.string.passkey_detail_activity), MonicaIcons.Action.history, cardMod) {
                            DetailField(stringResource(Res.string.passkey_detail_created), formatEpochDate(passkey.createdAtEpochMillis))
                            DetailField(stringResource(Res.string.kmp_ui_last_used), formatEpochDate(passkey.lastUsedAtEpochMillis))
                            DetailField(stringResource(Res.string.passkey_detail_use_count), passkey.useCount.toString())
                        }
                    }
                    val securityCard: @Composable (Modifier) -> Unit = { cardMod ->
                        PasskeySectionCard(stringResource(Res.string.settings_group_security), MonicaIcons.Field.security, cardMod) {
                            DetailField(stringResource(Res.string.kmp_ui_discoverable_credentials), if (passkey.isDiscoverable) stringResource(Res.string.yes) else stringResource(Res.string.no))
                            DetailField(stringResource(Res.string.kmp_ui_user_authentication_required), if (passkey.isUserVerificationRequired) stringResource(Res.string.yes) else stringResource(Res.string.no))
                            DetailField(stringResource(Res.string.kmp_ui_credential_storage), readablePasskeyMode(passkey.passkeyMode))
                            DetailField(stringResource(Res.string.kmp_ui_backup_status), stringResource(when {
                                passkey.isBackedUp -> Res.string.kmp_ui_backed_up
                                !passkey.hasBackupFlag("backupEligible") -> Res.string.permission_status_unknown
                                !passkey.isBackupEligible -> Res.string.kmp_ui_this_device_only
                                !passkey.hasBackupFlag("backupState") -> Res.string.permission_status_unknown
                                else -> Res.string.transfer_backup_pending
                            }))
                        }
                    }
                    if (desktop) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val twoColumn = maxWidth >= 600.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                            if (twoColumn) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    activityCard(Modifier.weight(1f))
                                    securityCard(Modifier.weight(1f))
                                }
                            } else {
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    activityCard(Modifier.fillMaxWidth())
                                    securityCard(Modifier.fillMaxWidth())
                                }
                            }
                        }
                    } else {
                        activityCard(Modifier.fillMaxWidth())
                        securityCard(Modifier.fillMaxWidth())
                    }
                    PasskeySectionCard(stringResource(Res.string.passkey_detail_technical), if (desktop) MonicaIcons.Action.code else MonicaIcons.Field.source,
                        collapsible = desktop, reduceAnimations = state.reduceAnimations) {
                        DetailField("RP ID", passkey.rpId)
                        DetailField(stringResource(Res.string.migration_content_block_algorithm), passkeyAlgorithmName(passkey.publicKeyAlgorithm))
                        DetailField(stringResource(Res.string.passkey_detail_transports), passkey.transports.joinToString(", ").ifBlank { "-" })
                        DetailField(stringResource(Res.string.keepass_remote_sync_status), readablePasskeySync(passkey.syncStatus))
                        if (desktop) {
                            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                            PasskeyTechnicalWell("User ID", passkey.userId.ifBlank { "-" })
                            PasskeyTechnicalWell("Credential ID", passkey.credentialId)
                            PasskeyTechnicalWell("AAGUID", passkey.aaguid)
                        } else {
                            DetailField("User ID", passkey.userId.ifBlank { "-" })
                            DetailField("Credential ID", passkey.credentialId)
                            DetailField("AAGUID", passkey.aaguid)
                        }
                        Text(stringResource(Res.string.migration_auth_storage_material), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (!desktop) Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = colors.errorContainer.copy(alpha = 0.65f),
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(MonicaIcons.Action.delete, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.error)
                                Text(stringResource(Res.string.attachment_delete), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.error)
                            }
                            Text(
                                stringResource(Res.string.migration_auth_passkey_delete, 1),
                                color = colors.onErrorContainer,
                            )
                            Button(
                                onClick = { showDeleteConfirm = true },
                                shapes = ButtonDefaults.shapes(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.error,
                                    contentColor = colors.onError,
                                ),
                            ) {
                                Text(stringResource(Res.string.passkey_delete_title))
                            }
                        }
                    }
                }
            }
            if (desktop) {
                DesktopContentScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }

    if (showPasswordPicker) {
        AlertDialog(
            onDismissRequest = { showPasswordPicker = false },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.select_password_to_bind), fontWeight = FontWeight.SemiBold) },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item("unbind") {
                        val isSelected = boundPassword == null
                        Surface(
                            modifier = Modifier.fillMaxWidth().rowAction {
                                state.savePasskey(passkey.copy(boundPasswordId = null))
                                showPasswordPicker = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
                            border = if (isSelected) BorderStroke(1.5.dp, colors.primary) else null,
                        ) { Text(stringResource(Res.string.kmp_ui_do_not_link_a_password), modifier = Modifier.padding(14.dp)) }
                    }
                    items(state.entries.filter { !it.isDeleted && !it.isArchived }, key = { "binding:${it.id}" }) { entry ->
                        val isSelected = entry.id == passkey.boundPasswordId
                        Surface(
                            modifier = Modifier.fillMaxWidth().rowAction {
                                state.savePasskey(passkey.copy(boundPasswordId = entry.id))
                                showPasswordPicker = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
                            border = if (isSelected) BorderStroke(1.5.dp, colors.primary) else null,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(entry.title, fontWeight = FontWeight.SemiBold)
                                Text(entry.username.ifBlank { entry.website }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPasswordPicker = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }
    if (showDeleteConfirm) AuthenticatorPasskeyDeleteDialog(state, setOf(passkey.id),
        onDismiss = { showDeleteConfirm = false }, onDeleted = onBack)
    if (showRemarkDialog) {
        AlertDialog(
            onDismissRequest = { showRemarkDialog = false },
            shape = DesktopExpressive.dialog,
            icon = { Icon(MonicaIcons.Action.edit, contentDescription = null) },
            title = { Text(stringResource(Res.string.passkey_edit_remark), fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = remarkInput,
                    onValueChange = { remarkInput = it.take(80) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text(stringResource(Res.string.passkey_remark)) },
                    supportingText = { Text(stringResource(Res.string.kmp_ui_use_the_note_as_the_passkey_title_when_available)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.savePasskey(passkey.copy(notes = remarkInput.trim()))
                        showRemarkDialog = false
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showRemarkDialog = false }) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
        )
    }
}

@Composable
private fun PasskeyHeroCard(passkey: VaultPasskey, onEditRemark: () -> Unit, onBack: (() -> Unit)?) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (desktop) {
        val site = passkey.rpName.ifBlank { passkey.rpId }.ifBlank { passkey.displayTitle() }
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MonicaMorphingMedallion(
                    icon = MonicaIcons.Navigation.passkey, active = true, rotationDegrees = 0f,
                    containerColor = colors.primary, contentColor = colors.onPrimary,
                    size = 60.dp, iconSize = 28.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(site, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    if (passkey.rpId.isNotBlank() && !site.equals(passkey.rpId, true)) {
                        Text(passkey.rpId, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
                if (onBack != null) IconButton(onClick = onBack) {
                    Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close))
                }
            }
            val account = listOf(passkey.userDisplayName, passkey.userName).filter(String::isNotBlank).distinct().joinToString(" · ")
            if (account.isNotEmpty() || passkey.notes.isNotBlank()) {
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
                DetailField(stringResource(Res.string.passkey_detail_account), account)
                DetailField(stringResource(Res.string.passkey_remark), passkey.notes)
            }
        }
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Navigation.passkey, contentDescription = null, modifier = Modifier.size(26.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        passkey.displayTitle(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    val title = passkey.displayTitle().trim()
                    listOf(passkey.userName.ifBlank { passkey.userDisplayName }, passkey.rpName)
                        .map { it.trim() }.filter { it.isNotEmpty() && !it.equals(title, true) && !it.equals(passkey.rpId, true) }
                        .distinctBy { it.lowercase() }.forEach {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant) {
                    Text(passkey.rpId, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = onEditRemark) { Text(stringResource(Res.string.passkey_edit_remark)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun PasskeyBindingCard(
    boundPasswordTitle: String,
    account: String,
    hasBoundPassword: Boolean,
    onBind: () -> Unit,
    onOpen: () -> Unit,
    onUnbind: () -> Unit,
) {
    if (isDesktopUi) {
        val colors = MaterialTheme.colorScheme
        val action = stringResource(if (hasBoundPassword) Res.string.kmp_ui_view_linked_password else Res.string.bind_password)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = if (hasBoundPassword) colors.primaryContainer else colors.surfaceContainer,
        ) {
            Row(Modifier.fillMaxWidth().testTag("passkey-binding").clickable(onClickLabel = action, onClick = if (hasBoundPassword) onOpen else onBind)
                .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MonicaMorphingMedallion(
                    icon = MonicaIcons.Action.link, active = hasBoundPassword, rotationDegrees = 0f,
                    containerColor = if (hasBoundPassword) colors.primary else colors.surfaceContainerHighest,
                    contentColor = if (hasBoundPassword) colors.onPrimary else colors.primary,
                    size = 36.dp, iconSize = 20.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(if (hasBoundPassword) boundPasswordTitle else action, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(if (hasBoundPassword) account.ifBlank { action } else boundPasswordTitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (hasBoundPassword) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.testTag("passkey-binding-menu")) {
                            Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options))
                        }
                        MonicaDropdownMenu(menu, { menu = false }) {
                            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.kmp_ui_change_linked_password)) },
                                leadingIcon = { Icon(MonicaIcons.Action.link, null) }, onClick = { menu = false; onBind() })
                            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.unbind)) },
                                leadingIcon = { Icon(MonicaIcons.Action.linkOff, null) }, onClick = { menu = false; onUnbind() })
                        }
                    }
                } else Icon(MonicaIcons.Navigation.forward, null)
            }
        }
        return
    }
    PasskeySectionCard(stringResource(Res.string.bind_password), MonicaIcons.Action.link) {
        Text(stringResource(Res.string.kmp_ui_link_the_passkey_to_a_password_entry_for_this_account), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(boundPasswordTitle, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!hasBoundPassword) {
                FilledTonalButton(onClick = onBind, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.bind_password)) }
            } else {
                FilledTonalButton(onClick = onOpen, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.attachment_move_dialog_details)) }
                OutlinedButton(onClick = onBind, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.kmp_ui_change_linked_password)) }
                OutlinedButton(onClick = onUnbind, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.unbind)) }
            }
        }
    }
}

@Composable
private fun PasskeySectionCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    collapsible: Boolean = false,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit,
) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = if (desktop) 16.dp else 20.dp,
            vertical = if (collapsible) 6.dp else if (desktop) 14.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 10.dp else 16.dp)) {
            val header = if (collapsible) Modifier.fillMaxWidth().testTag("passkey-technical")
                .semantics {
                    if (expanded) collapse { expanded = false; true } else expand { expanded = true; true }
                }.clickable { expanded = !expanded }.padding(vertical = 6.dp) else Modifier
            Row(modifier = header, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(if (desktop) 18.dp else 24.dp), tint = colors.primary)
                Text(
                    title, Modifier.weight(1f),
                    style = if (desktop) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Bold,
                    color = colors.primary,
                )
                if (collapsible) MonicaMorphingMedallion(
                    icon = MonicaIcons.Action.expandMore, active = expanded, rotationDegrees = 180f,
                    containerColor = if (expanded) colors.primaryContainer else colors.surfaceContainerHigh,
                    contentColor = if (expanded) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    size = 32.dp, iconSize = 20.dp, reduceAnimations = reduceAnimations,
                )
            }
            if (collapsible) AuthenticatorExpandableContent(expanded, reduceAnimations) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
            } else content()
        }
    }
}

@Composable
private fun PasskeyTechnicalWell(label: String, value: String) {
    if (value.isBlank()) return
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceContainerLowest,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = colors.onSurface,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailField(label: String, value: String) {
    if (value.isBlank()) return
    if (isDesktopUi) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, Modifier.padding(end = 16.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

private fun passkeyAlgorithmName(value: Int): String = when (value) {
    -7 -> "ES256"
    -35 -> "ES384"
    -51 -> "ESP384"
    -48 -> "ML-DSA-44"
    -49 -> "ML-DSA-65"
    -50 -> "ML-DSA-87"
    -8 -> "EdDSA"
    -257 -> "RS256"
    else -> value.toString()
}

@Composable
private fun readablePasskeySync(value: String): String = when (value) {
    "SYNCED" -> stringResource(Res.string.keepass_remote_sync_status_in_sync)
    "SYNCING" -> stringResource(Res.string.keepass_remote_sync_status_syncing)
    "PENDING" -> stringResource(Res.string.sync_status_pending_short)
    "FAILED" -> stringResource(Res.string.keepass_remote_sync_status_failed)
    "CONFLICT" -> stringResource(Res.string.keepass_remote_sync_status_conflict)
    "REFERENCE" -> stringResource(Res.string.desktop_note_quote)
    else -> stringResource(Res.string.keepass_remote_sync_status_local_only)
}

@Composable
private fun readablePasskeyMode(value: String): String = when (value) {
    VaultPasskey.MODE_BITWARDEN -> "Bitwarden"
    VaultPasskey.MODE_KEEPASS -> "KeePass"
    VaultPasskey.MODE_ANDROID_KEYSTORE -> stringResource(Res.string.kmp_ui_platform_credentials_storage)
    else -> "Monica"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AuthenticatorEditor(
    state: VaultAppState,
    item: VaultSecureItem?,
    onBack: () -> Unit,
    onSave: (VaultSecureItem) -> Unit,
    createId: () -> String,
    modifier: Modifier = Modifier,
    initialOtpType: VaultOtpType? = null,
) {
    val baseData = item?.authenticator ?: VaultAuthenticatorData("")
    val originalDraft = com.monicapass.kmp.ui.platform.rememberDesktopEditorValue("authenticator.original", item?.id, initialOtpType) { AuthenticatorEditorDraft.from(item, initialOtpType) }
    val guardedBack = com.monicapass.kmp.ui.platform.rememberDesktopLeave(onBack)
    var draft by com.monicapass.kmp.ui.platform.rememberDesktopEditorValue("authenticator.draft", item?.id, initialOtpType) {
        mutableStateOf(AuthenticatorEditorDraft.from(item, initialOtpType))
    }
    val nowSeconds = rememberAuthenticatorClock().value / 1_000L + state.totpTimeOffsetSeconds
    var showAdvanced by remember(item?.id, initialOtpType) { mutableStateOf(draft.otpType != VaultOtpType.TOTP || baseData.period != 30 || baseData.digits != 6 || baseData.algorithm != "SHA1" || baseData.pin.isNotBlank() || baseData.counter != 0L) }
    var showNotes by remember(item?.id) { mutableStateOf(item?.notes?.isNotBlank() == true) }
    var showAddContent by remember { mutableStateOf(false) }
    var requestedSection by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var showAssociation by remember(item?.id) { mutableStateOf(baseData.link.isNotBlank() || baseData.associatedApp.isNotBlank() || baseData.boundPasswordId != null) }
    var showSteamDetails by remember(item?.id) { mutableStateOf(false) }
    var showIconPicker by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var showPasswordPicker by remember { mutableStateOf(false) }
    var showImportUri by remember { mutableStateOf(false) }
    var importUri by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    val editorListState = rememberLazyListState()

    LaunchedEffect(requestedSection) {
        val key = requestedSection?.first ?: return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        val index = 4 + when (key) {
            "notes" -> 0
            "advanced" -> if (showNotes) 1 else 0
            else -> (if (showNotes) 1 else 0) + (if (showAdvanced) 1 else 0)
        }
        if (state.reduceAnimations) editorListState.scrollToItem(index) else editorListState.animateScrollToItem(index)
    }

    LaunchedEffect(draft.otpType, draft.period, draft.digits, draft.algorithm, draft.pin, draft.counter) {
        if (draft.otpType != VaultOtpType.TOTP || draft.period != "30" || draft.digits != "6" ||
            draft.algorithm != "SHA1" || draft.pin.isNotBlank() || draft.counter != "0") showAdvanced = true
    }

    val previewData = draft.previewData(baseData)
    val saveValidation = localizedOtpValidation(draft.saveValidationMessage())
    val boundPassword = state.entries.firstOrNull { it.id == draft.boundPasswordId }
    val availablePasswords = state.entries.filter { !it.isDeleted && !it.isArchived }
    val nextSortOrder = (state.secureItems.maxOfOrNull(VaultSecureItem::sortOrder) ?: -1) + 1

    fun revealSection(key: String) {
        when (key) {
            "notes" -> showNotes = true
            "advanced" -> showAdvanced = true
            "association" -> showAssociation = true
        }
        requestedSection = key to ((requestedSection?.second ?: 0) + 1)
        showAddContent = false
    }

    fun applyImported(imported: VaultSecureItem) {
        draft = draft.applyImported(imported)
        importError = null
    }

    fun importFromUri() {
        if (state.previewAuthenticatorForEditor(importUri, draft.categoryId, ::applyImported)) {
            showImportUri = false
            importUri = ""
        }
    }

    fun save() {
        if (!draft.canSave || state.editorSaveBusy) return
        onSave(draft.toItem(item, createId, nextSortOrder))
    }

    com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges("authenticator", draft != originalDraft)
    com.monicapass.kmp.ui.desktop.RegisterDesktopCommand(com.monicapass.kmp.ui.desktop.DesktopCommand.SAVE, draft.canSave && !state.editorSaveBusy) { save() }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(!showIconPicker && !showAppPicker && !showPasswordPicker && !showImportUri && !showAddContent && !state.editorSaveBusy) { guardedBack() }

    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val editorCanvas = if (desktop) colors.surfaceContainerLowest else colors.surface
    Scaffold(
        modifier = modifier,
        containerColor = editorCanvas,
        topBar = {
            Column(Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = editorCanvas),
                    title = {
                        Text(
                            stringResource(if (item == null) Res.string.add_totp_title else Res.string.edit_totp_title),
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = guardedBack) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.back))
                        }
                    },
                    actions = {
                        IconButton(onClick = { draft = draft.copy(isFavorite = !draft.isFavorite) }) {
                            Icon(
                                if (draft.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                contentDescription = stringResource(if (draft.isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
                                tint = if (draft.isFavorite) colors.primary else colors.onSurfaceVariant,
                            )
                        }
                    },
                )
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
            }
        },
        bottomBar = {
            if (desktop) {
                Surface(color = colors.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = guardedBack, enabled = !state.editorSaveBusy) {
                                Text(stringResource(Res.string.cancel))
                            }
                            Button(
                                onClick = ::save,
                                enabled = draft.canSave && !state.editorSaveBusy,
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                if (state.editorSaveBusy) {
                                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.save), modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.save))
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!desktop) {
                FloatingActionButton(
                    onClick = ::save,
                    shape = FloatingActionButtonDefaults.shape,
                    containerColor = if (draft.canSave && !state.editorSaveBusy) colors.primaryContainer else colors.surfaceVariant,
                    contentColor = if (draft.canSave && !state.editorSaveBusy) colors.onPrimaryContainer else colors.onSurfaceVariant,
                ) {
                    if (state.editorSaveBusy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.save))
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxHeight()
                .then(if (desktop) Modifier.widthIn(max = 720.dp) else Modifier)
                .fillMaxWidth()
                .testTag("authenticator_editor_list"),
            state = editorListState,
            contentPadding = PaddingValues(start = if (desktop) 24.dp else 12.dp, top = if (desktop) 18.dp else 8.dp, end = if (desktop) 24.dp else 12.dp, bottom = if (desktop) 28.dp else 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                AuthenticatorStorageCard(
                    item = item,
                    categories = state.categoryRecords,
                    selectedCategoryId = draft.categoryId,
                    onCategorySelected = { draft = draft.copy(categoryId = it) },
                )
            }
            item("identity") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.uiCustomizationPreferences.iconCardsEnabled) FilledTonalIconButton(
                        onClick = { showIconPicker = true }, modifier = Modifier.size(56.dp).testTag("item_editor_icon"),
                    ) {
                        EntryIconContent(draft.customIconType, draft.customIconValue, draft.link, draft.issuer.ifBlank { draft.title }, draft.associatedApp,
                            fallbackBrand = "steam".takeIf { draft.otpType == VaultOtpType.STEAM },
                            defaultIcon = MonicaIcons.Action.image, contentDescription = stringResource(Res.string.custom_icon_button))
                    }
                    AuthenticatorEditorTextField(draft.title, { draft = draft.copy(title = it) },
                        modifier = Modifier.weight(1f).testTag("item_editor_title"),
                        label = { Text(stringResource(Res.string.totp_name_required)) }, singleLine = true)
                }
            }
            item("secret") {
                var showSecret by remember(item?.id, state.desktopSessionVersion, com.monicapass.kmp.ui.platform.LocalAppResumed.current,
                    androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuthenticatorEditorTextField(
                        value = draft.secret,
                        onValueChange = { value ->
                            draft = draft.copy(secret = if (draft.otpType in BASE32_EDITOR_TYPES) value.uppercase() else value)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("item_editor_secret"),
                        label = { Text(stringResource(Res.string.secret_key_required)) },
                        placeholder = { Text(stringResource(Res.string.secret_key_example)) },
                        leadingIcon = { Icon(Icons.Default.VpnKey, null) },
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Row {
                                IconButton({ showSecret = !showSecret }, Modifier.testTag("authenticator-toggle-secret")) {
                                    Icon(if (showSecret) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                        stringResource(if (showSecret) Res.string.migration_wallet_hide else Res.string.migration_wallet_show))
                                }
                                AuthenticatorAdvancedMenu { revealSection("advanced") }
                            }
                        },
                        singleLine = true,
                        isError = draft.secret.isNotBlank() && draft.credentialValidationMessage() != null,
                    )
                    Text(localizedOtpValidation(draft.credentialValidationMessage()).takeIf { draft.secret.isNotBlank() }
                        ?: stringResource(Res.string.secret_key_hint), style = MaterialTheme.typography.bodySmall,
                        color = if (draft.secret.isNotBlank() && draft.credentialValidationMessage() != null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp))
                    AuthenticatorExpandableContent(previewData != null, state.reduceAnimations) {
                        previewData?.let { data -> AuthenticatorInlinePreview(data, nowSeconds) }
                    }
                    if (item == null) {
                        if (state.qrScanAvailable) FilledTonalButton(onClick = { state.scanAuthenticatorForEditor(draft.categoryId, ::applyImported) },
                            modifier = Modifier.fillMaxWidth().testTag("authenticator_editor_scan")) {
                            Icon(MonicaIcons.Action.scan, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.scan_qr_code))
                        }
                        // Android Material3 1.5.0-alpha16 OutlinedButton tokens; CMP 1.8 defaults are older.
                        OutlinedButton(onClick = { importError = null; showImportUri = true }, modifier = Modifier.fillMaxWidth().testTag("authenticator_import_uri_open"),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                            Icon(MonicaIcons.Action.link, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.totp_import_uri_action), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            item("account") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    AuthenticatorEditorTextField(
                        value = draft.issuer,
                        onValueChange = { draft = draft.copy(issuer = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(Res.string.issuer)) },
                        placeholder = { Text(stringResource(Res.string.issuer_example)) },
                        leadingIcon = { Icon(Icons.Default.Business, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                    )
                    AuthenticatorEditorTextField(
                        value = draft.accountName,
                        onValueChange = { draft = draft.copy(accountName = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(Res.string.account_name)) },
                        placeholder = { Text(stringResource(Res.string.account_name_example)) },
                        leadingIcon = { Icon(MonicaIcons.Field.account, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                    )
                }
            }
            if (showNotes) item("notes") {
                AuthenticatorOptionalEditorSection("notes", requestedSection, stringResource(Res.string.section_notes)) {
                    AuthenticatorEditorTextField(
                        value = draft.notes,
                        onValueChange = { draft = draft.copy(notes = it) },
                        modifier = Modifier.fillMaxWidth().height(100.dp),
                        label = { Text(stringResource(Res.string.notes)) },
                        placeholder = { Text(stringResource(Res.string.notes_optional)) },
                        leadingIcon = { Icon(MonicaIcons.Field.notes, contentDescription = null) },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                    )
                }
            }
            if (showAdvanced) item("advanced") {
                AuthenticatorOptionalEditorSection("advanced", requestedSection, stringResource(Res.string.advanced_options)) {
                    AuthenticatorAdvancedFields(draft) { draft = it }
                }
            }
            if (showAssociation) item("association") {
                AuthenticatorOptionalEditorSection("association", requestedSection, stringResource(Res.string.association_options)) {
                    AuthenticatorEditorTextField(
                        value = draft.link,
                        onValueChange = { draft = draft.copy(link = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(Res.string.associated_link)) },
                        placeholder = { Text("https://example.com") },
                        leadingIcon = { Icon(Icons.Default.Language, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                    )
                    AuthenticatorEditorTextField(
                        value = draft.associatedApp,
                        onValueChange = { draft = draft.copy(associatedApp = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(Res.string.associated_app)) },
                        placeholder = { Text("com.example.app") },
                        leadingIcon = { Icon(Icons.Default.Apps, contentDescription = null) },
                        trailingIcon = { if (state.appDiscoveryAvailable) IconButton(onClick = { showAppPicker = true }) {
                            Icon(MonicaIcons.Action.search, stringResource(Res.string.select_app))
                        } },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                    )
                    boundPassword?.let { password ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(MonicaIcons.Navigation.passwords, contentDescription = null)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(password.title, fontWeight = FontWeight.Bold)
                                    Text(
                                        listOf(password.username, password.website).filter(String::isNotBlank).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { showPasswordPicker = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        Icon(MonicaIcons.Action.link, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (boundPassword == null) Res.string.bind_password else Res.string.bound_password_change))
                    }
                    if (draft.boundPasswordId != null) {
                        TextButton(
                            onClick = {
                                draft = draft.copy(boundPasswordId = null, link = "", associatedApp = "")
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(MonicaIcons.Action.linkOff, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.unbind), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (draft.otpType == VaultOtpType.STEAM) {
                item {
                    AuthenticatorCollapsibleSection(
                        title = stringResource(Res.string.kmp_ui_steam_guard_device_information),
                        icon = MonicaIcons.Navigation.steam,
                        expanded = showSteamDetails,
                        onExpandedChange = { showSteamDetails = it },
                        reduceAnimations = state.reduceAnimations,
                    ) {
                        Text(
                            stringResource(Res.string.kmp_ui_these_fields_are_used_in_the_steam_guard_migration_and_confirmation_process),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SensitiveEditorField(draft.steamDeviceId, { draft = draft.copy(steamDeviceId = it) }, stringResource(Res.string.import_type_steam_device_id_label))
                        SensitiveEditorField(draft.steamSerialNumber, { draft = draft.copy(steamSerialNumber = it) }, stringResource(Res.string.kmp_steam_serial_number))
                        SensitiveEditorField(draft.steamRevocationCode, { draft = draft.copy(steamRevocationCode = it) }, stringResource(Res.string.kmp_ui_revocation_code))
                        SensitiveEditorField(draft.steamSharedSecretBase64, { draft = draft.copy(steamSharedSecretBase64 = it) }, stringResource(Res.string.kmp_ui_shared_key_base64))
                        SensitiveEditorField(draft.steamIdentitySecret, { draft = draft.copy(steamIdentitySecret = it) }, stringResource(Res.string.kmp_steam_identity_secret))
                        SensitiveEditorField(draft.steamFingerprint, { draft = draft.copy(steamFingerprint = it) }, stringResource(Res.string.migration_content_block_fingerprint))
                        SensitiveEditorField(draft.steamTokenGid, { draft = draft.copy(steamTokenGid = it) }, "Token GID")
                        SensitiveEditorField(draft.steamId, { draft = draft.copy(steamId = it) }, "Steam ID")
                        SensitiveEditorField(draft.steamAccessToken, { draft = draft.copy(steamAccessToken = it) }, "Access Token")
                        SensitiveEditorField(draft.steamRefreshToken, { draft = draft.copy(steamRefreshToken = it) }, "Refresh Token")
                        SensitiveEditorField(draft.steamLoginSecure, { draft = draft.copy(steamLoginSecure = it) }, "steamLoginSecure Cookie")
                        SensitiveEditorField(draft.steamSessionId, { draft = draft.copy(steamSessionId = it) }, "Session ID")
                    }
                }
            }
            item("add-content") {
                FilledTonalButton(onClick = { showAddContent = true }, enabled = !state.editorSaveBusy,
                    modifier = Modifier.fillMaxWidth().testTag("item_editor_add_content")) {
                    Icon(MonicaIcons.Action.add, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.migration_auth_add_content))
                }
            }
            if (saveValidation != null && draft.secret.isNotBlank()) {
                item {
                    Text(
                        saveValidation,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
        }
        if (desktop) DesktopListScrollbar(editorListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }

    if (showAddContent) AuthenticatorAddContentSheet(showNotes, showAssociation, showAdvanced,
        onSelect = ::revealSection, onDismiss = { showAddContent = false })

    if (showAppPicker) PasswordEditorAppPicker(state::discoverApps, onDismiss = { showAppPicker = false }) { app ->
        draft = draft.copy(associatedApp = app.packageName)
        showAppPicker = false
    }
    if (showIconPicker) {
        AuthenticatorIconPickerDialog(
            currentType = draft.customIconType,
            currentValue = draft.customIconValue,
            otpType = draft.otpType,
            onSelect = { type, value ->
                draft = draft.copy(
                    customIconType = type,
                    customIconValue = value,
                    customIconUpdatedAt = if (draft.customIconType != type || draft.customIconValue != value) System.currentTimeMillis() else draft.customIconUpdatedAt,
                )
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false },
        )
    }
    if (showPasswordPicker) {
        AuthenticatorPasswordPickerDialog(
            entries = availablePasswords,
            selectedId = draft.boundPasswordId,
            onSelect = { selected ->
                draft = draft.copy(
                    boundPasswordId = selected.id,
                    link = selected.website,
                    associatedApp = selected.appPackageName,
                )
                showPasswordPicker = false
            },
            onDismiss = { showPasswordPicker = false },
        )
    }
    if (showImportUri) {
        AlertDialog(
            onDismissRequest = { showImportUri = false },
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.totp_import_uri_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.google_migration_uri_help), style = MaterialTheme.typography.bodySmall)
                    AuthenticatorEditorTextField(
                        value = importUri,
                        onValueChange = { importUri = it; importError = null },
                        modifier = Modifier.fillMaxWidth().testTag("authenticator_import_uri"),
                        label = { Text(stringResource(Res.string.totp_import_uri_dialog_label)) },
                        placeholder = { Text(stringResource(Res.string.totp_import_uri_dialog_hint)) },
                        minLines = 3,
                        maxLines = 8,
                        isError = importError != null,
                        supportingText = importError?.let { message -> { Text(message) } },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = ::importFromUri,
                    enabled = importUri.isNotBlank(),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("authenticator_import_uri_confirm"),
                ) { Text(stringResource(Res.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { showImportUri = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
