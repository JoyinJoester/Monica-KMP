package com.monicapass.kmp.ui.password

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.QrImportPreview
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.parseQrImport
import com.monicapass.kmp.presentation.PasswordSourceFilter
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.delay

@Composable
fun PasswordListPane(
    state: VaultAppState,
    onEntrySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchExpanded by remember { mutableStateOf(false) }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var actionsMenuExpanded by remember { mutableStateOf(false) }
    var expandedStackKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var aggregateTypeFilter by remember { mutableStateOf<String?>(null) }
    var nowSeconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    val customization = state.uiCustomizationPreferences

    LaunchedEffect(customization.passwordCardShowAuthenticator) {
        if (!customization.passwordCardShowAuthenticator) return@LaunchedEffect
        while (true) {
            nowSeconds = System.currentTimeMillis() / 1_000
            delay(1_000)
        }
    }
    LaunchedEffect(
        customization.passwordPageAggregateEnabled,
        customization.passwordPageVisibleContentTypes,
        customization.passwordListQuickFiltersEnabled,
        customization.passwordListQuickFilterItems,
        state.selectedPasswordSource,
    ) {
        aggregateTypeFilter = retainedAggregateTypeFilter(
            current = aggregateTypeFilter,
            customization = customization,
            sourceFilter = state.selectedPasswordSource,
        )
    }
    LaunchedEffect(
        customization.passwordListQuickFiltersEnabled,
        customization.passwordListQuickFilterItems,
    ) {
        val visibleQuickFilters = customization.passwordListQuickFilterItems
            .takeIf { customization.passwordListQuickFiltersEnabled }
            .orEmpty()
            .toSet()
        if (UiCustomizationPreferences.QUICK_FILTER_FAVORITE !in visibleQuickFilters) state.favoriteOnly = false
        if (UiCustomizationPreferences.QUICK_FILTER_TWO_FA !in visibleQuickFilters) state.authenticatorOnly = false
        if (UiCustomizationPreferences.QUICK_FILTER_NOTES !in visibleQuickFilters) state.notesOnly = false
        if (UiCustomizationPreferences.QUICK_FILTER_ATTACHMENTS !in visibleQuickFilters) state.attachmentsOnly = false
    }

    Column(modifier.fillMaxSize()) {
        ExpressiveTopBar(
            title = passwordListTitle(state),
            searchQuery = state.searchQuery,
            onSearchQueryChange = { state.searchQuery = it },
            searchExpanded = searchExpanded,
            onSearchExpandedChange = { searchExpanded = it },
        ) {
            Box {
                IconButton(onClick = { categoryMenuExpanded = true }) {
                    Icon(MonicaIcons.Action.folder, contentDescription = "分类")
                }
                DropdownMenu(
                    expanded = categoryMenuExpanded,
                    onDismissRequest = { categoryMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("全部") },
                        onClick = {
                            state.selectedCategory = null
                            state.selectedPasswordSource = PasswordSourceFilter.ALL
                            categoryMenuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Monica") },
                        onClick = {
                            state.selectedCategory = null
                            state.selectedPasswordSource = PasswordSourceFilter.LOCAL
                            categoryMenuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("KeePass") },
                        onClick = {
                            state.selectedCategory = null
                            state.selectedPasswordSource = PasswordSourceFilter.KEEPASS
                            categoryMenuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Bitwarden") },
                        onClick = {
                            state.selectedCategory = null
                            state.selectedPasswordSource = PasswordSourceFilter.BITWARDEN
                            categoryMenuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("MDBX") },
                        onClick = {
                            state.selectedCategory = null
                            state.selectedPasswordSource = PasswordSourceFilter.MDBX
                            categoryMenuExpanded = false
                        },
                    )
                    state.categories.forEach { category ->
                        DropdownMenuItem(
                            text = { Text(category) },
                            onClick = {
                                state.selectedCategory = category
                                state.selectedPasswordSource = PasswordSourceFilter.ALL
                                categoryMenuExpanded = false
                            },
                        )
                    }
                }
            }
            IconButton(onClick = { searchExpanded = true }) {
                Icon(MonicaIcons.Action.search, contentDescription = "搜索")
            }
            Box {
                IconButton(onClick = { actionsMenuExpanded = true }) {
                    Icon(MonicaIcons.Action.more, contentDescription = "更多选项")
                }
                DropdownMenu(
                    expanded = actionsMenuExpanded,
                    onDismissRequest = { actionsMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("清除筛选") },
                        onClick = {
                            state.clearFilters()
                            aggregateTypeFilter = null
                            actionsMenuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("设置") },
                        onClick = {
                            state.selectDestination(VaultDestination.SETTINGS)
                            actionsMenuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("锁定保险库") },
                        onClick = {
                            state.lock()
                            actionsMenuExpanded = false
                        },
                    )
                }
            }
        }

        if (customization.passwordListQuickFiltersEnabled) {
            PasswordQuickFilters(
                state = state,
                customization = customization,
                aggregateTypeFilter = aggregateTypeFilter,
                onAggregateTypeFilterChange = { aggregateTypeFilter = it },
            )
        }
        if (customization.passwordListCategoryQuickFiltersEnabled) {
            PasswordCategoryQuickFilters(state)
        }
        Spacer(Modifier.height(8.dp))

        val entryGroups = remember(
            state.visibleEntries,
            customization.passwordGroupMode,
            customization.passwordWebsiteStackMatchMode,
        ) {
            groupPasswordEntries(
                state.visibleEntries,
                customization.passwordGroupMode,
                customization.passwordWebsiteStackMatchMode,
            )
        }
        val supplementalItems = remember(
            state.secureItems,
            state.passkeys,
            state.categoryRecords,
            state.searchQuery,
            state.favoriteOnly,
            state.notesOnly,
            state.authenticatorOnly,
            state.attachmentsOnly,
            state.selectedCategory,
            state.selectedPasswordSource,
            customization.passwordPageAggregateEnabled,
            customization.passwordPageVisibleContentTypes,
            aggregateTypeFilter,
        ) {
            buildPasswordSupplementalItems(state, customization, aggregateTypeFilter)
        }
        val showPasswordEntries = aggregateTypeFilter == null
        val totalItemCount = (if (showPasswordEntries) state.visibleEntries.size else 0) + supplementalItems.size
        if (totalItemCount == 0) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        MonicaIcons.Action.search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "没有匹配的项目",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("count") {
                    Text(
                        text = "$totalItemCount 个项目",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (showPasswordEntries) items(entryGroups, key = PasswordEntryGroup::key) { group ->
                    val expanded = customization.stackCardMode ==
                        UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED || group.key in expandedStackKeys
                    val visibleGroupEntries = if (expanded) group.entries else group.entries.take(1)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        visibleGroupEntries.forEachIndexed { index, entry ->
                            PasswordEntryCard(
                                entry = entry,
                                selected = entry.id == state.selectedEntryId,
                                onClick = { onEntrySelected(entry.id) },
                                onToggleFavorite = {
                                    state.select(entry.id)
                                    state.toggleFavorite()
                                },
                                customization = customization,
                                authenticatorCode = entry.authenticatorCardCode(nowSeconds),
                                stackCount = if (!expanded && index == 0) group.entries.size else 1,
                            )
                        }
                        if (group.entries.size > 1 &&
                            customization.stackCardMode != UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED
                        ) {
                            TextButton(
                                onClick = {
                                    expandedStackKeys = if (expanded) {
                                        expandedStackKeys - group.key
                                    } else {
                                        expandedStackKeys + group.key
                                    }
                                },
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text(if (expanded) "收起堆叠" else "展开 ${group.entries.size} 项")
                            }
                        }
                    }
                }
                items(supplementalItems, key = PasswordSupplementalItem::stableId) { item ->
                    PasswordSupplementalCard(
                        item = item,
                        onClick = { item.open(state) },
                        customization = customization,
                        nowSeconds = nowSeconds,
                    )
                }
            }
        }
    }
}

@Composable
private fun PasswordQuickFilters(
    state: VaultAppState,
    customization: UiCustomizationPreferences,
    aggregateTypeFilter: String?,
    onAggregateTypeFilterChange: (String?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        customization.passwordListQuickFilterItems.forEach { item ->
            when (item) {
                UiCustomizationPreferences.QUICK_FILTER_FAVORITE -> FilterChip(
                    selected = state.favoriteOnly,
                    onClick = { state.favoriteOnly = !state.favoriteOnly },
                    label = { Text("收藏") },
                    leadingIcon = { Icon(MonicaIcons.Action.favorite, contentDescription = null) },
                )
                UiCustomizationPreferences.QUICK_FILTER_TWO_FA -> FilterChip(
                    selected = state.authenticatorOnly,
                    onClick = {
                        state.authenticatorOnly = !state.authenticatorOnly
                        onAggregateTypeFilterChange(null)
                    },
                    label = { Text("2FA") },
                    leadingIcon = { Icon(MonicaIcons.Field.security, contentDescription = null) },
                )
                UiCustomizationPreferences.QUICK_FILTER_NOTES -> FilterChip(
                    selected = state.notesOnly,
                    onClick = {
                        state.notesOnly = !state.notesOnly
                        onAggregateTypeFilterChange(null)
                    },
                    label = { Text("备注") },
                    leadingIcon = { Icon(MonicaIcons.Field.notes, contentDescription = null) },
                )
                UiCustomizationPreferences.QUICK_FILTER_UNCATEGORIZED -> FilterChip(
                    selected = state.selectedCategory == "未分类",
                    onClick = {
                        state.selectedCategory = if (state.selectedCategory == "未分类") null else "未分类"
                        state.selectedPasswordSource = PasswordSourceFilter.ALL
                    },
                    label = { Text("未分类") },
                )
                UiCustomizationPreferences.QUICK_FILTER_LOCAL_ONLY -> FilterChip(
                    selected = state.selectedPasswordSource == PasswordSourceFilter.LOCAL,
                    onClick = {
                        state.selectedPasswordSource = if (state.selectedPasswordSource == PasswordSourceFilter.LOCAL) {
                            PasswordSourceFilter.ALL
                        } else {
                            PasswordSourceFilter.LOCAL
                        }
                        state.selectedCategory = null
                    },
                    label = { Text("本地") },
                )
                UiCustomizationPreferences.QUICK_FILTER_ATTACHMENTS -> FilterChip(
                    selected = state.attachmentsOnly,
                    onClick = { state.attachmentsOnly = !state.attachmentsOnly },
                    label = { Text("附件") },
                    leadingIcon = { Icon(MonicaIcons.Action.image, contentDescription = null) },
                )
                UiCustomizationPreferences.QUICK_FILTER_CARD_WALLET -> if (
                    customization.passwordPageAggregateEnabled &&
                    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET in customization.passwordPageVisibleContentTypes
                ) {
                    AggregateFilterChip(
                        selected = aggregateTypeFilter == UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET,
                        label = "卡包",
                        icon = MonicaIcons.Navigation.wallet,
                        onClick = {
                            onAggregateTypeFilterChange(
                                UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET
                                    .takeUnless { it == aggregateTypeFilter },
                            )
                        },
                    )
                }
                UiCustomizationPreferences.QUICK_FILTER_PASSKEY -> if (
                    customization.passwordPageAggregateEnabled &&
                    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY in customization.passwordPageVisibleContentTypes
                ) {
                    AggregateFilterChip(
                        selected = aggregateTypeFilter == UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
                        label = "Passkey",
                        icon = MonicaIcons.Navigation.passkey,
                        onClick = {
                            onAggregateTypeFilterChange(
                                UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY
                                    .takeUnless { it == aggregateTypeFilter },
                            )
                        },
                    )
                }
                UiCustomizationPreferences.QUICK_FILTER_NOTE -> if (
                    customization.passwordPageAggregateEnabled &&
                    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE in customization.passwordPageVisibleContentTypes
                ) {
                    AggregateFilterChip(
                        selected = aggregateTypeFilter == UiCustomizationPreferences.PASSWORD_CONTENT_NOTE,
                        label = "笔记",
                        icon = MonicaIcons.Navigation.notes,
                        onClick = {
                            onAggregateTypeFilterChange(
                                UiCustomizationPreferences.PASSWORD_CONTENT_NOTE
                                    .takeUnless { it == aggregateTypeFilter },
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AggregateFilterChip(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
    )
}

@Composable
private fun PasswordCategoryQuickFilters(state: VaultAppState) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = state.selectedCategory == null && state.selectedPasswordSource == PasswordSourceFilter.ALL,
            onClick = {
                state.selectedCategory = null
                state.selectedPasswordSource = PasswordSourceFilter.ALL
            },
            label = { Text("全部分类") },
            leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
        )
        state.categories.forEach { category ->
            FilterChip(
                selected = state.selectedCategory == category,
                onClick = {
                    state.selectedCategory = if (state.selectedCategory == category) null else category
                    state.selectedPasswordSource = PasswordSourceFilter.ALL
                },
                label = { Text(category) },
            )
        }
    }
}

internal data class PasswordEntryGroup(val key: String, val entries: List<VaultEntry>)

private sealed interface PasswordSupplementalItem {
    val stableId: String
    val title: String
    val subtitle: String
    val isFavorite: Boolean
    val updatedAtEpochMillis: Long

    data class Secure(val value: VaultSecureItem) : PasswordSupplementalItem {
        override val stableId = "secure:${value.id}"
        override val title = value.title
        override val subtitle = when (value.itemType) {
            VaultSecureItemType.AUTHENTICATOR -> listOf(value.authenticator?.issuer, value.authenticator?.accountName)
            VaultSecureItemType.NOTE -> listOf(value.note?.tags?.joinToString(" · "), value.note?.content)
            VaultSecureItemType.BANK_CARD -> listOf(value.bankCard?.bankName, value.bankCard?.cardholderName)
            VaultSecureItemType.DOCUMENT -> listOf(value.document?.fullName, value.document?.documentNumber)
            VaultSecureItemType.BILLING_ADDRESS -> listOf(value.billingAddress?.fullName, value.billingAddress?.city)
            VaultSecureItemType.PAYMENT_ACCOUNT -> listOf(value.paymentAccount?.provider, value.paymentAccount?.accountName)
        }.filterNotNull().filter(String::isNotBlank).joinToString(" · ")
        override val isFavorite = value.isFavorite
        override val updatedAtEpochMillis = value.updatedAtEpochMillis
    }

    data class Passkey(val value: VaultPasskey) : PasswordSupplementalItem {
        override val stableId = "passkey:${value.id}"
        override val title = value.displayTitle()
        override val subtitle = listOf(value.rpName.ifBlank { value.rpId }, value.userName)
            .filter(String::isNotBlank).joinToString(" · ")
        override val isFavorite = value.isFavorite
        override val updatedAtEpochMillis = value.lastUsedAtEpochMillis
    }
}

private fun buildPasswordSupplementalItems(
    state: VaultAppState,
    customization: UiCustomizationPreferences,
    aggregateTypeFilter: String?,
): List<PasswordSupplementalItem> {
    if (!customization.passwordPageAggregateEnabled || state.selectedPasswordSource != PasswordSourceFilter.ALL) {
        return emptyList()
    }
    val enabledTypes = customization.passwordPageVisibleContentTypes.toSet()
    val selectedCategoryId = state.selectedCategory
        ?.takeUnless { it == "未分类" }
        ?.let { selectedName -> state.categoryRecords.firstOrNull { it.name == selectedName }?.id }
    fun matchesCategory(categoryId: String?): Boolean = when (state.selectedCategory) {
        null -> true
        "未分类" -> categoryId == null
        else -> categoryId == selectedCategoryId
    }
    fun secureContentType(type: VaultSecureItemType): String = when (type) {
        VaultSecureItemType.AUTHENTICATOR -> UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR
        VaultSecureItemType.NOTE -> UiCustomizationPreferences.PASSWORD_CONTENT_NOTE
        else -> UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET
    }

    val secureItems = state.visibleSecureItems()
        .asSequence()
        .filter(VaultSecureItem::isStandalonePasswordSupplemental)
        .filter { secureContentType(it.itemType) in enabledTypes }
        .filter { aggregateTypeFilter == null || secureContentType(it.itemType) == aggregateTypeFilter }
        .filter { matchesCategory(it.categoryId) }
        .filter { !state.favoriteOnly || it.isFavorite }
        .filter { !state.authenticatorOnly || it.itemType == VaultSecureItemType.AUTHENTICATOR }
        .filter { !state.notesOnly || it.itemType == VaultSecureItemType.NOTE }
        .filter {
            !state.attachmentsOnly || it.attachments.any { attachment -> !attachment.isDeleted } ||
                it.imageReferences.isNotEmpty()
        }
        .map { PasswordSupplementalItem.Secure(it) }

    val passkeyItems = if (
        UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY in enabledTypes &&
        (aggregateTypeFilter == null || aggregateTypeFilter == UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY) &&
        !state.authenticatorOnly && !state.notesOnly && !state.attachmentsOnly
    ) {
        state.visiblePasskeys.asSequence()
            .filter(VaultPasskey::isStandalonePasswordSupplemental)
            .filter { matchesCategory(it.categoryId) }
            .filter { !state.favoriteOnly || it.isFavorite }
            .map { PasswordSupplementalItem.Passkey(it) }
    } else {
        emptySequence()
    }
    return (secureItems + passkeyItems)
        .sortedWith(
            compareByDescending<PasswordSupplementalItem> { it.isFavorite }
                .thenByDescending(PasswordSupplementalItem::updatedAtEpochMillis)
                .thenBy { it.title.lowercase() },
        )
        .toList()
}

@Composable
private fun PasswordSupplementalCard(
    item: PasswordSupplementalItem,
    onClick: () -> Unit,
    customization: UiCustomizationPreferences,
    nowSeconds: Long,
) {
    val authenticatorData = item.authenticatorData()
    val authenticatorCode = if (customization.passwordCardShowAuthenticator && authenticatorData != null) {
        generateVaultOtp(authenticatorData, nowSeconds)
    } else {
        null
    }
    val displayValues = visiblePasswordCardFields(
        customization = customization,
        hasAuthenticator = authenticatorCode != null,
    ).mapNotNull { field -> item.passwordCardFieldValue(field)?.let { field to it } }
    val hasSourceIcon = item.hasSourceIcon()
    val showIcon = shouldShowPasswordPageCardIcon(customization, hasSourceIcon)
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcon) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    if (!hasSourceIcon &&
                        customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL
                    ) {
                        Text(
                            text = item.iconInitial(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Icon(
                            imageVector = item.typeIcon(),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                displayValues.forEach { (field, value) ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (field == UiCustomizationPreferences.PASSWORD_FIELD_USERNAME) {
                                MonicaIcons.Field.account
                            } else {
                                MonicaIcons.Field.website
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                authenticatorCode?.let { code ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            MonicaIcons.Field.security,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = formatSupplementalAuthenticatorCode(code),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            if (item.isFavorite) {
                Icon(
                    MonicaIcons.Action.favorite,
                    contentDescription = "已收藏",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Icon(
                MonicaIcons.Navigation.forward,
                contentDescription = "打开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

private fun PasswordSupplementalItem.passwordCardFieldValue(field: String): String? = when (field) {
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> when (this) {
        is PasswordSupplementalItem.Passkey -> value.userDisplayName.ifBlank { value.userName }
        is PasswordSupplementalItem.Secure -> when (value.itemType) {
            VaultSecureItemType.NOTE -> ""
            else -> subtitle
        }
    }
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> when (this) {
        is PasswordSupplementalItem.Passkey -> value.rpId
        is PasswordSupplementalItem.Secure -> value.authenticator?.issuer.orEmpty()
            .takeIf { value.itemType == VaultSecureItemType.AUTHENTICATOR }
            .orEmpty()
    }
    else -> ""
}.takeIf(String::isNotBlank)

private fun PasswordSupplementalItem.authenticatorData(): VaultAuthenticatorData? =
    (this as? PasswordSupplementalItem.Secure)?.value?.authenticator

private fun PasswordSupplementalItem.hasSourceIcon(): Boolean = when (this) {
    is PasswordSupplementalItem.Passkey -> !value.iconUrl.isNullOrBlank()
    is PasswordSupplementalItem.Secure -> value.authenticator?.let { data ->
        data.customIconType != VaultEntry.ICON_TYPE_NONE && !data.customIconValue.isNullOrBlank()
    } == true
}

private fun PasswordSupplementalItem.typeIcon() = when (this) {
    is PasswordSupplementalItem.Passkey -> MonicaIcons.Navigation.passkey
    is PasswordSupplementalItem.Secure -> when (value.itemType) {
        VaultSecureItemType.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
        VaultSecureItemType.NOTE -> MonicaIcons.Navigation.notes
        else -> MonicaIcons.Navigation.wallet
    }
}

private fun PasswordSupplementalItem.iconInitial(): String = sequenceOf(
    when (this) {
        is PasswordSupplementalItem.Passkey -> value.rpId
        is PasswordSupplementalItem.Secure -> value.authenticator?.issuer
    },
    title,
).mapNotNull { source -> source?.trim()?.firstOrNull { !it.isWhitespace() } }
    .firstOrNull()
    ?.uppercaseChar()
    ?.toString()
    ?: "#"

private fun formatSupplementalAuthenticatorCode(code: String): String {
    val compact = code.replace(" ", "")
    if (compact.length <= 4) return compact
    return if (compact.length % 2 == 0) {
        compact.chunked(compact.length / 2).joinToString(" ")
    } else {
        compact.chunked(3).joinToString(" ")
    }
}

private fun PasswordSupplementalItem.open(state: VaultAppState) {
    when (this) {
        is PasswordSupplementalItem.Passkey -> {
            state.selectDestination(VaultDestination.PASSKEY)
            state.openPasskeyDetail(value.id)
        }
        is PasswordSupplementalItem.Secure -> {
            val destination = when (value.itemType) {
                VaultSecureItemType.AUTHENTICATOR -> VaultDestination.AUTHENTICATOR
                VaultSecureItemType.NOTE -> VaultDestination.NOTES
                else -> VaultDestination.WALLET
            }
            state.selectDestination(destination)
            if (value.itemType == VaultSecureItemType.AUTHENTICATOR) {
                state.openSecondaryEditor(value.id)
            } else {
                state.openSecondaryDetail(value.id)
            }
        }
    }
}

internal fun groupPasswordEntries(
    entries: List<VaultEntry>,
    groupMode: String,
    websiteMatchMode: String,
): List<PasswordEntryGroup> {
    val order = entries.mapIndexed { index, entry -> entry.id to index }.toMap()
    return entries
        .groupBy { entry -> passwordGroupKey(entry, groupMode, websiteMatchMode) }
        .map { (key, values) ->
            PasswordEntryGroup(
                key,
                values.sortedWith(compareByDescending<VaultEntry> { it.isGroupCover }.thenBy { order[it.id] }),
            )
        }
        .sortedBy { group -> group.entries.minOfOrNull { order[it.id] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE }
}

internal fun passwordGroupKey(entry: VaultEntry, groupMode: String, websiteMatchMode: String): String {
    if (entry.customFields.any {
            it.title == VaultCustomField.NO_STACK_FIELD_TITLE && it.value != "0"
        }
    ) {
        return "entry:${entry.id}"
    }
    entry.customFields.firstOrNull { it.title == VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE }
        ?.value
        ?.trim()
        ?.takeIf(String::isNotBlank)
        ?.let { return "manual:$it" }
    val note = entry.notes.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    val website = passwordGroupWebsite(entry.website, websiteMatchMode)
    val app = entry.appName.ifBlank { entry.appPackageName }.trim()
    val title = entry.title.trim()
    val value = when (groupMode) {
        UiCustomizationPreferences.PASSWORD_GROUP_NOTE -> note
        UiCustomizationPreferences.PASSWORD_GROUP_WEBSITE -> website
        UiCustomizationPreferences.PASSWORD_GROUP_APP -> app
        UiCustomizationPreferences.PASSWORD_GROUP_TITLE -> title
        else -> note.ifBlank { website }.ifBlank { app }.ifBlank { title }
    }
    return if (value.isBlank()) "entry:${entry.id}" else "$groupMode:$value"
}

internal fun passwordGroupWebsite(value: String, matchMode: String): String {
    val host = value.trim().lowercase()
        .substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .removePrefix("www.")
        .substringBefore(':')
    if (matchMode != UiCustomizationPreferences.WEBSITE_MATCH_RELAXED) return host
    val labels = host.split('.').filter(String::isNotBlank)
    if (labels.size <= 2) return host
    val commonSecondLevelDomains = setOf("ac", "co", "com", "edu", "gov", "mil", "net", "nom", "org")
    val tld = labels.last()
    val secondLevel = labels[labels.lastIndex - 1]
    return if (
        tld.length == 2 && tld.all { it in 'a'..'z' } &&
        secondLevel in commonSecondLevelDomains && labels.size >= 3
    ) {
        labels.takeLast(3).joinToString(".")
    } else {
        labels.takeLast(2).joinToString(".")
    }
}

internal fun VaultEntry.authenticatorCardCode(nowSeconds: Long): String? {
    val secret = authenticatorKey.trim()
    if (!hasAuthenticator || secret.isBlank()) return null
    return runCatching {
        val data = if (secret.startsWith("otpauth://", ignoreCase = true)) {
            (parseQrImport(secret, createId = { "password-card" }, nowEpochMillis = 0) as QrImportPreview.Authenticator)
                .item.authenticator
                ?: return@runCatching null
        } else {
            VaultAuthenticatorData(secret = secret)
        }
        generateVaultOtp(data, nowSeconds)
    }.getOrNull()
}

internal fun retainedAggregateTypeFilter(
    current: String?,
    customization: UiCustomizationPreferences,
    sourceFilter: PasswordSourceFilter,
): String? {
    if (current == null || !customization.passwordPageAggregateEnabled ||
        sourceFilter != PasswordSourceFilter.ALL || !customization.passwordListQuickFiltersEnabled ||
        current !in customization.passwordPageVisibleContentTypes
    ) {
        return null
    }
    val requiredQuickFilter = when (current) {
        UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET ->
            UiCustomizationPreferences.QUICK_FILTER_CARD_WALLET
        UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY -> UiCustomizationPreferences.QUICK_FILTER_PASSKEY
        UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> UiCustomizationPreferences.QUICK_FILTER_NOTE
        else -> return null
    }
    return current.takeIf { requiredQuickFilter in customization.passwordListQuickFilterItems }
}

internal fun VaultSecureItem.isStandalonePasswordSupplemental(): Boolean =
    itemType != VaultSecureItemType.AUTHENTICATOR || authenticator?.boundPasswordId.isNullOrBlank()

internal fun VaultPasskey.isStandalonePasswordSupplemental(): Boolean = boundPasswordId.isNullOrBlank()

private fun passwordListTitle(state: VaultAppState): String = state.selectedCategory ?: when (state.selectedPasswordSource) {
    PasswordSourceFilter.ALL -> "ALL"
    PasswordSourceFilter.LOCAL -> "Monica"
    PasswordSourceFilter.KEEPASS -> "KeePass"
    PasswordSourceFilter.BITWARDEN -> "Bitwarden"
    PasswordSourceFilter.MDBX -> "MDBX"
}
