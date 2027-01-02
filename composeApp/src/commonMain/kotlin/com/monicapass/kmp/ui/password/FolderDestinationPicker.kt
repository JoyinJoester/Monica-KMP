package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.ui.components.FilterEmptyResults
import com.monicapass.kmp.ui.components.FilterSearch
import com.monicapass.kmp.ui.components.filterTextMatches
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.cancel
import monica_kmp.composeapp.generated.resources.category_none
import monica_kmp.composeapp.generated.resources.move
import monica_kmp.composeapp.generated.resources.move_to_category
import monica_kmp.composeapp.generated.resources.v2_select_folder
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FolderDestinationPicker(
    folders: List<VaultCategory>,
    rootLabel: String,
    selectedId: String?,
    rootSelected: Boolean,
    onSelect: (VaultCategory?) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val matching = remember(folders, query) { folders.filter { filterTextMatches(it.name, query) } }
    val showRoot = filterTextMatches(rootLabel, query)
    FilterSearch(query, { query = it }, remember { FocusRequester() }, "folder-target-search", Modifier.fillMaxWidth())
    val scroll = rememberScrollState()
    LaunchedEffect(query) { scroll.scrollTo(0) }
    Column(Modifier.heightIn(max = 300.dp).verticalScroll(scroll)) {
        CategoryFilterTree(
            matching = matching, searching = query.isNotBlank(), selectedId = selectedId,
            allLabel = rootLabel.takeIf { showRoot }, allSelected = rootSelected,
            allTag = "folder-target-root", tagPrefix = "folder-target-item-",
            onAll = { onSelect(null) }, onSelect = onSelect,
        )
        if (!showRoot && matching.isEmpty()) FilterEmptyResults()
    }
}

@Composable
internal fun MoveToCategoryDialog(
    categories: List<VaultCategory>,
    onDismiss: () -> Unit,
    onMove: (String?) -> Unit,
) {
    val folders = remember(categories) { categories.sortedBy { it.sortOrder } }
    var target by remember(categories) { mutableStateOf<VaultCategory?>(null) }
    var rootSelected by remember(categories) { mutableStateOf(false) }
    val rootLabel = stringResource(Res.string.category_none)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("category-move-dialog"),
        shape = DesktopExpressive.dialog,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(stringResource(Res.string.move_to_category)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FolderDestinationPicker(folders, rootLabel, target?.id, rootSelected) {
                    target = it
                    rootSelected = it == null
                }
                Text(
                    target?.name ?: if (rootSelected) rootLabel else stringResource(Res.string.v2_select_folder),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("category-move-target"),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onMove(target?.id) }, enabled = target != null || rootSelected,
                modifier = Modifier.testTag("category-move-confirm")) { Text(stringResource(Res.string.move)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
