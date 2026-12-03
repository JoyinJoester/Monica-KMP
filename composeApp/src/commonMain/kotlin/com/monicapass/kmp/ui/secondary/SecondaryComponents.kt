package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.ui.components.ExpressiveEmptyState
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SecondarySearchField(state: VaultAppState) {
    OutlinedTextField(
        value = state.searchQuery,
        onValueChange = { state.searchQuery = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(Res.string.search)) },
        singleLine = true,
    )
}

@Composable
internal fun SecondaryExpressiveTopBar(
    state: VaultAppState,
    title: String,
    searchHint: String = stringResource(Res.string.search),
    onSearchSubmit: (() -> Unit)? = null,
    searchSubmitLabel: String? = null,
    leadingActions: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    var searchExpanded by remember { mutableStateOf(state.searchQuery.isNotBlank()) }
    ExpressiveTopBar(
        title = title,
        searchQuery = state.searchQuery,
        onSearchQueryChange = { state.searchQuery = it },
        searchExpanded = searchExpanded,
        onSearchExpandedChange = { searchExpanded = it },
        searchHint = searchHint,
        onSearchSubmit = onSearchSubmit,
        searchSubmitLabel = searchSubmitLabel,
        actions = {
            leadingActions()
            val searchLabel = stringResource(Res.string.search)
            DesktopTooltip(searchLabel) {
                IconButton(onClick = { searchExpanded = true }, modifier = Modifier.testTag("secondary_search_action").desktopPointerHand()) {
                    Icon(MonicaIcons.Action.search, contentDescription = searchLabel)
                }
            }
            actions()
        },
    )
}

@Composable
internal fun SecondaryCategoryAction(
    categories: List<VaultCategory>,
    selectedCategoryId: String?,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        val catLabel = stringResource(Res.string.category)
        DesktopTooltip(catLabel) {
            IconButton(onClick = { expanded = true }, modifier = Modifier.desktopPointerHand()) {
                Icon(MonicaIcons.Action.folder, contentDescription = catLabel)
            }
        }
        MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            style = MonicaMenuStyle.CHOICE) {
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.filter_all)) },
                leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
                trailingIcon = if (selectedCategoryId == null) {
                    { Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.steam_selected_account_marker)) }
                } else null,
                onClick = {
                    onSelect(null)
                    expanded = false
                },
                selected = selectedCategoryId == null)
            categories.forEach { category ->
                MonicaDropdownMenuItem(
                    text = { Text(category.name) },
                    trailingIcon = if (selectedCategoryId == category.id) {
                        { Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.steam_selected_account_marker)) }
                    } else null,
                    onClick = {
                        onSelect(category.id)
                        expanded = false
                    },
                    selected = selectedCategoryId == category.id,
                    leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) })
            }
        }
    }
}

@Composable
internal fun SecondaryEmptyState(text: String) {
    ExpressiveEmptyState(
        icon = MonicaIcons.Field.document,
        title = text,
        polygon = ExpressiveShapeTokens.Cookie6,
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 24.dp),
    )
}

@Composable
internal fun SecondaryTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = minLines == 1,
        minLines = minLines,
        maxLines = if (minLines == 1) 1 else 12,
    )
}

@Composable
internal fun SecondaryEditorSection(
    title: String,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}
