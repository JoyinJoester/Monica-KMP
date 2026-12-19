package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Scaffold
import com.monicapass.kmp.ui.desktop.DesktopMasterDetail
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.providers.MonicaNativeRecordPane
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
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
import com.monicapass.kmp.ui.components.ExpressiveTopBar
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
        shape = if (com.monicapass.kmp.ui.desktop.isDesktopUi) androidx.compose.foundation.shape.RoundedCornerShape(14.dp) else androidx.compose.material3.OutlinedTextFieldDefaults.shape,
        label = { Text(stringResource(Res.string.search)) },
        singleLine = true,
    )
}

@Composable
internal fun nativeCatalogDetail(state: VaultAppState): (@Composable (Modifier) -> Unit)? {
    if (!isDesktopUi) return null
    val record = state.currentNativeRecord ?: return null
    return { pane -> MonicaNativeRecordPane(state, record, pane) }
}

// Keep filters and search in the page scope when an external record opens beside the list.
@Composable
internal fun CatalogPageScaffold(
    state: VaultAppState,
    modifier: Modifier,
    topBar: @Composable () -> Unit,
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    hasInternalSplit: Boolean = false,
    localDetail: (@Composable (Modifier) -> Unit)? = null,
    emptyDetail: (@Composable (Modifier) -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    if (!isDesktopUi || hasInternalSplit) {
        Scaffold(modifier, topBar = topBar, snackbarHost = snackbarHost, floatingActionButton = floatingActionButton, content = content)
        return
    }
    DesktopMasterDetail(
        modifier = modifier,
        listToolbar = topBar,
        list = { pane -> Scaffold(pane, snackbarHost = snackbarHost, content = content) },
        detail = localDetail ?: nativeCatalogDetail(state),
        emptyDetail = emptyDetail,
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
            if (!com.monicapass.kmp.ui.desktop.isDesktopUi) {
                IconButton(onClick = { searchExpanded = true }, modifier = Modifier.testTag("secondary_search_action")) {
                    Icon(MonicaIcons.Action.search, contentDescription = stringResource(Res.string.search))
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
    extraMenuContent: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(MonicaIcons.Action.folder, contentDescription = stringResource(Res.string.category))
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
            extraMenuContent { expanded = false }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SecondaryEmptyState(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    if (com.monicapass.kmp.ui.desktop.isDesktopUi) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 64.dp, bottom = 32.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier.size(64.dp),
                shape = androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape(),
                color = colors.surfaceContainerHigh,
                contentColor = colors.primary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon ?: MonicaIcons.Field.document,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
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
        shape = if (com.monicapass.kmp.ui.desktop.isDesktopUi) androidx.compose.foundation.shape.RoundedCornerShape(14.dp) else androidx.compose.material3.OutlinedTextFieldDefaults.shape,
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
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = if (desktop) 0.dp else 1.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(if (desktop) 20.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}
