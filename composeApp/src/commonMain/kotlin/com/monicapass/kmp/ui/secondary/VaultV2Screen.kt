package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.desktop.desktopHorizontalWheelScroll
import org.jetbrains.compose.resources.stringResource
import monica_kmp.composeapp.generated.resources.*
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultV2UiPreferences
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.icons.MonicaIcons

private enum class VaultV2Filter(val label: org.jetbrains.compose.resources.StringResource) {
    ALL(Res.string.migration_notes_filter_all), PASSWORD(Res.string.global_fill_password), AUTHENTICATOR(Res.string.nav_authenticator), NOTE(Res.string.note_detail_title), WALLET(Res.string.kmp_ui_wallet), PASSKEY(Res.string.nav_passkey)
}

private sealed interface VaultV2Item {
    val id: String
    val title: String
    val subtitle: String
    val isFavorite: Boolean
    val kind: VaultV2Filter
    val categoryId: String?
}

private data class PasswordItem(val value: VaultEntry) : VaultV2Item {
    override val id = "password:${value.id}"
    override val title = value.title
    override val subtitle = listOf(value.username, value.website, value.category)
        .filter(String::isNotBlank).joinToString(" · ")
    override val isFavorite = value.isFavorite
    override val kind = VaultV2Filter.PASSWORD
    override val categoryId = value.categoryId
}

private data class SecureItem(val value: VaultSecureItem) : VaultV2Item {
    override val id = "secure:${value.id}"
    override val title = value.title
    override val subtitle = when (value.itemType) {
        VaultSecureItemType.AUTHENTICATOR -> listOf(value.authenticator?.issuer, value.authenticator?.accountName)
        VaultSecureItemType.NOTE -> listOf(value.note?.tags?.joinToString(" · "), value.note?.content)
        VaultSecureItemType.BANK_CARD -> listOf(value.bankCard?.bankName, value.bankCard?.cardholderName)
        VaultSecureItemType.DOCUMENT -> listOf(value.document?.fullName, value.document?.documentNumber?.let(::mask))
        VaultSecureItemType.BILLING_ADDRESS -> listOf(value.billingAddress?.fullName, value.billingAddress?.city)
        VaultSecureItemType.PAYMENT_ACCOUNT -> listOf(value.paymentAccount?.provider, value.paymentAccount?.accountName)
    }.filterNotNull().filter(String::isNotBlank).joinToString(" · ")
    override val isFavorite = value.isFavorite
    override val kind = when (value.itemType) {
        VaultSecureItemType.AUTHENTICATOR -> VaultV2Filter.AUTHENTICATOR
        VaultSecureItemType.NOTE -> VaultV2Filter.NOTE
        else -> VaultV2Filter.WALLET
    }
    override val categoryId = value.categoryId
}

private data class PasskeyItem(val value: VaultPasskey) : VaultV2Item {
    override val id = "passkey:${value.id}"
    override val title = value.displayTitle()
    override val subtitle = listOf(value.rpName.ifBlank { value.rpId }, value.userDisplayName, value.userName)
        .filter(String::isNotBlank).joinToString(" · ")
    override val isFavorite = value.isFavorite
    override val kind = VaultV2Filter.PASSKEY
    override val categoryId = value.categoryId
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultV2Screen(state: VaultAppState, modifier: Modifier = Modifier) {
    val savedPreferences = state.vaultV2Preferences
    var filter by remember(savedPreferences.filter) {
        mutableStateOf(runCatching { VaultV2Filter.valueOf(savedPreferences.filter) }.getOrDefault(VaultV2Filter.ALL))
    }
    var favoritesOnly by remember(savedPreferences.favoritesOnly) { mutableStateOf(savedPreferences.favoritesOnly) }
    var uncategorizedOnly by remember(savedPreferences.uncategorizedOnly) { mutableStateOf(savedPreferences.uncategorizedOnly) }
    var selectedCategoryId by remember(savedPreferences.categoryId) { mutableStateOf(savedPreferences.categoryId) }
    var moreMenuExpanded by remember { mutableStateOf(false) }

    fun persistPreferences(
        filterValue: VaultV2Filter = filter,
        favoritesOnlyValue: Boolean = favoritesOnly,
        uncategorizedOnlyValue: Boolean = uncategorizedOnly,
        categoryIdValue: String? = selectedCategoryId,
    ) {
        state.updateVaultV2Preferences(
            VaultV2UiPreferences(
                gridMode = false,
                filter = filterValue.name,
                favoritesOnly = favoritesOnlyValue,
                uncategorizedOnly = uncategorizedOnlyValue,
                categoryId = categoryIdValue,
            ),
        )
    }

    val allItems = remember(state.entries, state.secureItems, state.passkeys, state.searchQuery) {
        buildList<VaultV2Item> {
            state.visibleEntries.forEach { add(PasswordItem(it)) }
            state.visibleSecureItems().forEach { add(SecureItem(it)) }
            state.visiblePasskeys.forEach { add(PasskeyItem(it)) }
        }.sortedWith(compareByDescending<VaultV2Item> { it.isFavorite }.thenBy { it.title.lowercase() })
    }
    val items = allItems.filter {
        (filter == VaultV2Filter.ALL || it.kind == filter) &&
            (!favoritesOnly || it.isFavorite) &&
            (!uncategorizedOnly || it.categoryId == null) &&
            (selectedCategoryId == null || it.categoryId == selectedCategoryId)
    }
    val sections = remember(items) {
        items.groupBy { item -> vaultV2Section(item.title) }
            .toSortedMap(compareBy<String> { if (it == "#") 1 else 0 }.thenBy { it })
    }
    val locationTitle = when {
        favoritesOnly -> stringResource(Res.string.desktop_note_favorite)
        uncategorizedOnly -> stringResource(Res.string.migration_notes_filter_uncategorized)
        selectedCategoryId != null -> state.categoryRecords.firstOrNull { it.id == selectedCategoryId }?.name ?: stringResource(Res.string.migration_notes_filter_all)
        else -> stringResource(Res.string.migration_notes_filter_all)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            SecondaryExpressiveTopBar(
                state,
                locationTitle,
                stringResource(Res.string.kmp_ui_search_vault),
                leadingActions = {
                    SecondaryCategoryAction(
                        categories = state.categoryRecords,
                        selectedCategoryId = selectedCategoryId,
                        onSelect = {
                            selectedCategoryId = it
                            favoritesOnly = false
                            uncategorizedOnly = false
                            persistPreferences(
                                favoritesOnlyValue = false,
                                uncategorizedOnlyValue = false,
                                categoryIdValue = it,
                            )
                        },
                    )
                },
                actions = {
                    Box {
                        IconButton(onClick = { moreMenuExpanded = true }) {
                            Icon(MonicaIcons.Action.more, contentDescription = stringResource(Res.string.kmp_ui_more_options))
                        }
                        MonicaDropdownMenu(
                            expanded = moreMenuExpanded,
                            onDismissRequest = { moreMenuExpanded = false }) {
                            MonicaDropdownMenuItem(
                                text = { Text(stringResource(Res.string.migration_notes_nav_settings)) },
                                leadingIcon = { Icon(MonicaIcons.Navigation.settings, contentDescription = null) },
                                onClick = {
                                    moreMenuExpanded = false
                                    state.selectDestination(VaultDestination.SETTINGS)
                                })
                        }
                    }
                },
            )
        },
    ) { padding ->
        val openItem: (VaultV2Item) -> Unit = { item ->
            when (item) {
                is PasswordItem -> {
                    state.select(item.value.id)
                    state.selectDestination(VaultDestination.PASSWORDS)
                }
                is SecureItem -> {
                    val destination = when (item.value.itemType) {
                        VaultSecureItemType.AUTHENTICATOR -> VaultDestination.AUTHENTICATOR
                        VaultSecureItemType.NOTE -> VaultDestination.NOTES
                        else -> VaultDestination.WALLET
                    }
                    state.selectDestination(destination)
                    if (item.value.itemType == VaultSecureItemType.AUTHENTICATOR) {
                        state.openSecondaryEditor(item.value.id)
                    } else {
                        state.openSecondaryDetail(item.value.id)
                    }
                }
                is PasskeyItem -> {
                    state.selectDestination(VaultDestination.PASSKEY)
                    state.openPasskeyDetail(item.value.id)
                }
            }
        }
        val filtersContent: @Composable () -> Unit = {
            VaultV2FilterPanel(
                state = state,
                filter = filter,
                favoritesOnly = favoritesOnly,
                uncategorizedOnly = uncategorizedOnly,
                selectedCategoryId = selectedCategoryId,
                onFilterChange = {
                    filter = it
                    persistPreferences(filterValue = it)
                },
                onFavoritesChange = {
                    favoritesOnly = it
                    if (it) uncategorizedOnly = false
                    persistPreferences(favoritesOnlyValue = it, uncategorizedOnlyValue = if (it) false else uncategorizedOnly)
                },
                onUncategorizedChange = {
                    uncategorizedOnly = it
                    if (it) favoritesOnly = false
                    selectedCategoryId = null
                    persistPreferences(
                        favoritesOnlyValue = if (it) false else favoritesOnly,
                        uncategorizedOnlyValue = it,
                        categoryIdValue = null,
                    )
                },
                onCategoryChange = {
                    selectedCategoryId = it
                    uncategorizedOnly = false
                    persistPreferences(uncategorizedOnlyValue = false, categoryIdValue = it)
                },
            )
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
            VaultV2QuickStatusBar(
                currentSection = sections.keys.firstOrNull() ?: "#",
                pathLabel = locationTitle,
            )
            val v2ListState = rememberLazyListState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = v2ListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = if (isDesktopUi) 24.dp else 12.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item("filters") { filtersContent() }
                if (items.isEmpty()) {
                    item("empty") { SecondaryEmptyState(stringResource(Res.string.kmp_ui_no_matching_vault_item)) }
                }
                sections.forEach { (section, sectionItems) ->
                    item("header:$section") {
                        Text(
                            text = section,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    items(sectionItems, key = VaultV2Item::id) { item ->
                        VaultV2Card(item, { openItem(item) })
                    }
                }
            }
            DesktopListScrollbar(v2ListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }

}

@Composable
private fun VaultV2FilterPanel(
    state: VaultAppState,
    filter: VaultV2Filter,
    favoritesOnly: Boolean,
    uncategorizedOnly: Boolean,
    selectedCategoryId: String?,
    onFilterChange: (VaultV2Filter) -> Unit,
    onFavoritesChange: (Boolean) -> Unit,
    onUncategorizedChange: (Boolean) -> Unit,
    onCategoryChange: (String?) -> Unit,
) {
    val typeRow = rememberLazyListState()
    val catRow = rememberLazyListState()
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        LazyRow(state = typeRow, modifier = Modifier.desktopHorizontalWheelScroll(typeRow), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(VaultV2Filter.entries.size) { index ->
                val option = VaultV2Filter.entries[index]
                FilterChip(
                    selected = filter == option,
                    onClick = { onFilterChange(option) },
                    label = { Text(stringResource(option.label)) },
                )
            }
        }
        LazyRow(state = catRow, modifier = Modifier.desktopHorizontalWheelScroll(catRow), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = !favoritesOnly && !uncategorizedOnly && selectedCategoryId == null,
                    onClick = {
                        onFavoritesChange(false)
                        onUncategorizedChange(false)
                        onCategoryChange(null)
                    },
                    label = { Text(stringResource(Res.string.kmp_ui_all_locations)) },
                    leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
                )
            }
            item {
                FilterChip(
                    selected = favoritesOnly,
                    onClick = { onFavoritesChange(!favoritesOnly) },
                    label = { Text(stringResource(Res.string.desktop_note_favorite)) },
                    leadingIcon = { Icon(MonicaIcons.Action.favorite, contentDescription = null) },
                )
            }
            item {
                FilterChip(
                    selected = uncategorizedOnly,
                    onClick = { onUncategorizedChange(!uncategorizedOnly) },
                    label = { Text(stringResource(Res.string.migration_notes_filter_uncategorized)) },
                )
            }
            items(state.categoryRecords, key = { it.id }) { category ->
                FilterChip(
                    selected = selectedCategoryId == category.id,
                    onClick = { onCategoryChange(if (selectedCategoryId == category.id) null else category.id) },
                    label = { Text(category.name) },
                    leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
                )
            }
        }
    }
}

@Composable
private fun VaultV2QuickStatusBar(currentSection: String, pathLabel: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            modifier = Modifier.size(32.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            tonalElevation = 2.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(currentSection, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(
            modifier = Modifier.weight(1f).height(36.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(14.dp),
                )
                .padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier.background(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                ).padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = pathLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun VaultV2Card(item: VaultV2Item, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = when (item.kind) {
                    VaultV2Filter.PASSWORD -> MonicaIcons.Navigation.passwords
                    VaultV2Filter.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
                    VaultV2Filter.NOTE -> MonicaIcons.Navigation.notes
                    VaultV2Filter.WALLET -> MonicaIcons.Navigation.wallet
                    VaultV2Filter.PASSKEY -> MonicaIcons.Navigation.passkey
                    VaultV2Filter.ALL -> MonicaIcons.Navigation.dashboard
                },
                contentDescription = stringResource(item.kind.label),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 10.dp).size(40.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.subtitle.ifBlank { stringResource(item.kind.label) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (item.isFavorite) {
                Icon(
                    MonicaIcons.Action.favorite,
                    contentDescription = stringResource(Res.string.kmp_ui_favorited),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(2.dp))
            }
            Icon(MonicaIcons.Navigation.forward, contentDescription = stringResource(Res.string.passkey_view_details), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp).size(18.dp))
        }
    }
}

private fun vaultV2Section(title: String): String {
    val first = title.trim().firstOrNull()?.uppercaseChar() ?: return "#"
    return if (first in 'A'..'Z') first.toString() else "#"
}

private fun mask(value: String): String {
    if (value.isBlank()) return ""
    val tail = value.takeLast(4)
    return "•".repeat((value.length - tail.length).coerceAtLeast(4)) + tail
}
