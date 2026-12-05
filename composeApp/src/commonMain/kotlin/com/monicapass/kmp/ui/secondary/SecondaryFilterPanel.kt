package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.FilterEmptyResults
import com.monicapass.kmp.ui.components.FilterUnlockBadge
import com.monicapass.kmp.ui.components.filterTextMatches
import com.monicapass.kmp.ui.components.requestOpenProviderManager
import com.monicapass.kmp.ui.components.requestOpenProviderSource
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SecondaryFilterOption(
    state: VaultAppState,
    selected: Boolean,
    label: String,
    tag: String,
    icon: ImageVector? = null,
    role: Role = Role.RadioButton,
    enabled: Boolean = true,
    trailingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    ExpressiveFilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        animated = !state.reduceAnimations,
        selectionRole = role,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = icon?.let { vector ->
            { Icon(vector, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        },
        trailingIcon = trailingIcon,
        modifier = Modifier.testTag(tag),
    )
}

internal fun requestSecondaryFilterSourceChange(
    state: VaultAppState,
    onDismiss: () -> Unit,
    change: () -> Unit,
) {
    fun canChange() = state.isUnlocked && !state.editorSaveBusy && !state.providers.busy && !state.providers.mdbx.busy
    if (!canChange()) return
    val session = state.desktopSessionVersion
    val destination = state.currentDestination
    // The focusable filter popup must yield to the workspace confirmation.
    if (state.desktopWorkspace.hasUnsavedChanges) onDismiss()
    state.desktopWorkspace.requestLeave {
        if (canChange() && state.desktopSessionVersion == session && state.currentDestination == destination) change()
    }
}

/** Shared searchable database selector for unified desktop secondary filter panels. */
@Composable
internal fun SecondaryFilterDatabasesContent(
    state: VaultAppState,
    destination: VaultDestination,
    sourceKey: String?,
    query: String,
    tagPrefix: String,
    onDismiss: () -> Unit,
    onSelectExternalSource: () -> Unit = {},
) {
    val allLabel = stringResource(Res.string.password_picker_all_databases)
    val localLabel = stringResource(Res.string.category_selection_menu_local_database)
    val allTiles = state.providers.sourceTiles()
    val matching = allTiles.filter { filterTextMatches(it.name, query) }
    val showAll = filterTextMatches(allLabel, query)
    val showLocal = filterTextMatches(localLabel, query)

    fun switchSource(action: () -> Unit) = requestSecondaryFilterSourceChange(state, onDismiss, action)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showAll) {
            SecondaryFilterOption(
                state = state,
                selected = sourceKey == null,
                label = allLabel,
                tag = "$tagPrefix-all",
                icon = MonicaIcons.Action.folder,
            ) { switchSource { state.selectSecondarySource(destination, null) } }
        }
        if (showLocal) {
            SecondaryFilterOption(
                state = state,
                selected = sourceKey == "local",
                label = localLabel,
                tag = "$tagPrefix-local",
                icon = MonicaIcons.Action.folder,
            ) { switchSource { state.selectSecondarySource(destination, "local") } }
        }
        matching.forEach { tile ->
            SecondaryFilterOption(
                state = state,
                selected = sourceKey == tile.key,
                label = tile.name,
                tag = "$tagPrefix-${tile.key}",
                icon = if (tile.open) MonicaIcons.Action.folder else MonicaIcons.Navigation.passwords,
                enabled = !state.providers.busy,
                trailingIcon = if (!tile.open) ({ FilterUnlockBadge() }) else null,
            ) {
                if (tile.open) {
                    switchSource {
                        onSelectExternalSource()
                        state.selectSecondarySource(destination, tile.key)
                    }
                } else {
                    onDismiss()
                    requestOpenProviderSource(state, tile) {
                        onSelectExternalSource()
                        state.selectSecondarySource(destination, tile.key)
                    }
                }
            }
        }
    }
    if (!showAll && !showLocal && matching.isEmpty()) {
        FilterEmptyResults()
    }
    if (allTiles.isNotEmpty() && state.providers.available) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            TextButton(
                onClick = { onDismiss(); requestOpenProviderManager(state) },
                enabled = !state.providers.busy,
                modifier = Modifier.testTag("$tagPrefix-manage"),
            ) {
                Text(stringResource(Res.string.providers_title))
            }
        }
    }
}

/** Shared searchable category selector for unified desktop secondary filter panels. */
@Composable
internal fun SecondaryFilterCategoriesContent(
    state: VaultAppState,
    categories: List<VaultCategory>,
    selectedCategoryId: String?,
    query: String,
    allLabel: String,
    allTag: String,
    itemTagPrefix: String,
    onSelectAll: () -> Unit,
    onSelectCategory: (VaultCategory) -> Unit,
) {
    val showAll = filterTextMatches(allLabel, query)
    val matching = categories.filter { filterTextMatches(it.name, query) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showAll) {
            SecondaryFilterOption(
                state = state,
                selected = selectedCategoryId == null,
                label = allLabel,
                tag = allTag,
                icon = MonicaIcons.Action.folder,
                onClick = onSelectAll,
            )
        }
        matching.forEach { category ->
            SecondaryFilterOption(
                state = state,
                selected = selectedCategoryId == category.id,
                label = category.name,
                tag = "$itemTagPrefix${category.id}",
                icon = MonicaIcons.Action.folder,
                onClick = { onSelectCategory(category) },
            )
        }
    }
    if (!showAll && matching.isEmpty()) {
        FilterEmptyResults()
    }
}
