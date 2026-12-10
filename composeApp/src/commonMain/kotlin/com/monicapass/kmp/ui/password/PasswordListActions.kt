package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.AdaptiveModalPanel
import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.remember
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.localPasswordProjectIdentity
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.DesktopSectionHeader
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class PasswordListCollection { ARCHIVE, TRASH, TIMELINE }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordSelectionBar(
    state: VaultAppState, selectedIds: Set<String>, visibleIds: Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
) {
    var categoryPicker by remember { mutableStateOf(false) }
    var deleteConfirmation by remember { mutableStateOf(false) }
    var stackConfirmation by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val count = passwordProjectSelectionCount(selectedIds, state.entries)
    val allVisible = visibleIds.isNotEmpty() && visibleIds.all { it in selectedIds }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (desktop) colors.secondaryContainer else colors.primaryContainer,
        contentColor = if (desktop) colors.onSecondaryContainer else colors.onPrimaryContainer,
        shape = RoundedCornerShape(if (desktop) 18.dp else 24.dp),
        border = if (desktop) desktopCardBorder() else null,
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (desktop) 16.dp else 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DesktopTooltip(stringResource(Res.string.exit_selection_mode)) {
                    IconButton(onClick = { onSelectionChange(emptySet()) }) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.exit_selection_mode)) }
                }
                Text(stringResource(Res.string.selected_items, count), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = {
                    onSelectionChange(if (allVisible) selectedIds - visibleIds else selectedIds + visibleIds)
                }) { Text(stringResource(if (allVisible) Res.string.deselect_all else Res.string.select_all)) }
            }
            if (desktop) HorizontalDivider(color = desktopHairlineColor())
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.Center) {
                DesktopTooltip(stringResource(Res.string.favorite)) {
                    IconButton(onClick = { state.toggleEntriesFavorite(selectedIds) }) {
                        Icon(MonicaIcons.Action.favorite, stringResource(Res.string.favorite))
                    }
                }
                DesktopTooltip(stringResource(Res.string.move_to_category)) {
                    IconButton(onClick = { categoryPicker = true }) { Icon(MonicaIcons.Action.folder, stringResource(Res.string.move_to_category)) }
                }
                DesktopTooltip(stringResource(Res.string.batch_stack_mode_stack)) {
                    IconButton(onClick = { stackConfirmation = true }, enabled = count >= 2) {
                        Icon(MonicaIcons.Action.grid, stringResource(Res.string.batch_stack_mode_stack))
                    }
                }
                DesktopTooltip(stringResource(Res.string.archive_page_title)) {
                    IconButton(onClick = { state.setEntriesArchived(selectedIds, true); onSelectionChange(emptySet()) }) {
                        Icon(MonicaIcons.Action.archive, stringResource(Res.string.archive_page_title))
                    }
                }
                DesktopTooltip(stringResource(Res.string.delete)) {
                    IconButton(onClick = { deleteConfirmation = true }) {
                        Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete), tint = colors.error)
                    }
                }
                Box {
                    DesktopTooltip(stringResource(Res.string.more_options)) {
                        IconButton(onClick = { more = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                    }
                    MonicaDropdownMenu(more, onDismissRequest = { more = false }) {
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.batch_stack_mode_auto)) },
                            onClick = { state.unstackEntries(selectedIds); more = false; onSelectionChange(emptySet()) },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.grid, null) })
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.batch_stack_mode_never)) },
                            onClick = { state.setEntriesNeverStack(selectedIds); more = false; onSelectionChange(emptySet()) },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.grid, null) })
                        if (selectedIds.size == 1) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_password_set_cover)) },
                            onClick = { state.setEntryGroupCover(selectedIds.single()); more = false; onSelectionChange(emptySet()) },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.grid, null) })
                    }
                }
            }
        }
    }
    if (categoryPicker) AlertDialog(
        onDismissRequest = { categoryPicker = false },
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.move_to_category)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CategoryChoiceItem(stringResource(Res.string.category_none)) {
                    state.moveEntriesToCategory(selectedIds, null); categoryPicker = false; onSelectionChange(emptySet())
                }
                state.categoryRecords.sortedBy { it.sortOrder }.forEach { category ->
                    CategoryChoiceItem(category.name) {
                        state.moveEntriesToCategory(selectedIds, category.id); categoryPicker = false; onSelectionChange(emptySet())
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { categoryPicker = false }) { Text(stringResource(Res.string.cancel)) } },
    )
    if (deleteConfirmation) PasswordDestructiveDialog(
        stringResource(Res.string.vault_batch_delete_title, count), stringResource(Res.string.vault_batch_delete_message), stringResource(Res.string.delete),
        { deleteConfirmation = false }, { state.deleteEntries(selectedIds); deleteConfirmation = false; onSelectionChange(emptySet()) },
    )
    if (stackConfirmation) AlertDialog(
        onDismissRequest = { stackConfirmation = false },
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.batch_stack_mode_stack)) },
        text = { Text(stringResource(Res.string.batch_stack_mode_stack_desc)) },
        confirmButton = {
            if (desktop) Button(onClick = { state.stackEntries(selectedIds); stackConfirmation = false; onSelectionChange(emptySet()) }, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.confirm))
            } else TextButton(onClick = { state.stackEntries(selectedIds); stackConfirmation = false; onSelectionChange(emptySet()) }) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = { TextButton(onClick = { stackConfirmation = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
internal fun CategoryChoiceItem(label: String, onClick: () -> Unit) {
    if (isDesktopUi) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    } else {
        TextButton(onClick = onClick) { Text(label) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordDisplayOptionsSheet(preferences: UiCustomizationPreferences, onChange: (UiCustomizationPreferences) -> Unit, onDismiss: () -> Unit) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    AdaptiveModalPanel(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (desktop) colors.surfaceContainerLow else colors.surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 14.dp else 0.dp),
        ) {
            Text(
                stringResource(Res.string.display_options_menu_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (desktop) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.padding(top = 16.dp, bottom = if (desktop) 4.dp else 16.dp),
            )
            val optionGroups = listOf(
                Triple(
                    stringResource(Res.string.stack_mode_menu_title),
                    listOf(
                        UiCustomizationPreferences.STACK_CARD_AUTO to stringResource(Res.string.stack_mode_auto),
                        UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED to stringResource(Res.string.stack_mode_expand),
                    ),
                    { value: String -> onChange(preferences.copy(stackCardMode = value)); onDismiss() },
                ) to preferences.stackCardMode,
                Triple(
                    stringResource(Res.string.group_mode_menu_title),
                    listOf(
                        UiCustomizationPreferences.PASSWORD_GROUP_SMART to stringResource(Res.string.group_mode_smart),
                        UiCustomizationPreferences.PASSWORD_GROUP_NOTE to stringResource(Res.string.group_mode_note),
                        UiCustomizationPreferences.PASSWORD_GROUP_WEBSITE to stringResource(Res.string.group_mode_website),
                        UiCustomizationPreferences.PASSWORD_GROUP_APP to stringResource(Res.string.group_mode_app),
                        UiCustomizationPreferences.PASSWORD_GROUP_TITLE to stringResource(Res.string.group_mode_title),
                    ),
                    { value: String -> onChange(preferences.copy(passwordGroupMode = value)); onDismiss() },
                ) to preferences.passwordGroupMode,
                Triple(
                    stringResource(Res.string.password_card_display_mode_title),
                    listOf(
                        UiCustomizationPreferences.PASSWORD_CARD_SHOW_ALL to stringResource(Res.string.display_mode_all),
                        UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME to stringResource(Res.string.display_mode_title_username),
                        UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY to stringResource(Res.string.display_mode_title_only),
                    ),
                    { value: String -> onChange(preferences.withPasswordCardDisplayMode(value)); onDismiss() },
                ) to preferences.passwordCardDisplayMode,
            )
            if (desktop) {
                optionGroups.forEach { (group, currentValue) ->
                    val (title, options, onSelect) = group
                    Surface(
                        shape = DesktopExpressive.pane,
                        color = colors.surfaceContainerLowest,
                        border = desktopCardBorder(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp).selectableGroup(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            DesktopSectionHeader(title, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
                            options.forEach { (value, label) ->
                                PasswordOptionRow(label, currentValue == value) { onSelect(value) }
                            }
                        }
                    }
                }
            } else {
                optionGroups.forEachIndexed { index, (group, currentValue) ->
                    val (title, options, onSelect) = group
                    if (index > 0) HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text(title, color = colors.primary, style = MaterialTheme.typography.labelLarge)
                    options.forEach { (value, label) ->
                        PasswordOptionRow(label, currentValue == value) { onSelect(value) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (desktop && selected) colors.secondaryContainer.copy(alpha = 0.72f) else androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().rowMarker(source).selectable(selected, role = Role.RadioButton,
                interactionSource = source, indication = null, onClick = onClick)
                .heightIn(min = if (desktop) 44.dp else 48.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected, onClick = null)
            Text(
                label,
                Modifier.padding(start = 12.dp),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (desktop && selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (desktop && selected) colors.onSecondaryContainer else colors.onSurface,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordCollectionSheet(
    collection: PasswordListCollection, state: VaultAppState, onEntrySelected: (String) -> Unit, onDismiss: () -> Unit,
) {
    var permanentDelete by remember { mutableStateOf<VaultEntry?>(null) }
    val entries = when (collection) {
        PasswordListCollection.ARCHIVE -> state.entries.filter { it.isArchived && !it.isDeleted }.sortedByDescending { it.archivedAtEpochMillis }
        PasswordListCollection.TRASH -> state.entries.filter(VaultEntry::isDeleted).sortedByDescending { it.deletedAtEpochMillis }
        PasswordListCollection.TIMELINE -> state.entries.filterNot(VaultEntry::isDeleted).filter { it.passwordHistory.isNotEmpty() }.sortedByDescending { it.updatedAtEpochMillis }
    }
    val desktop = isDesktopUi
    AdaptiveModalPanel(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(when (collection) {
                    PasswordListCollection.ARCHIVE -> Res.string.archive_page_title
                    PasswordListCollection.TRASH -> Res.string.trash_bin
                    PasswordListCollection.TIMELINE -> Res.string.timeline_title
                }),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (desktop) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
            )
            if (desktop && entries.isNotEmpty()) {
                DesktopMetaPill(entries.size.toString())
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (entries.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.no_results), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (collection == PasswordListCollection.TRASH) {
                val groups = entries.groupBy { it.localPasswordProjectIdentity() }
                items(groups.keys.toList(), key = { it }) { key ->
                    DeletedPasswordProject(state, groups.getValue(key)) { permanentDelete = it }
                }
            } else items(entries, key = VaultEntry::id) { entry ->
                PasswordDetailSurface(entry.title) {
                    if (entry.username.isNotBlank()) {
                        Text(entry.username, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    when (collection) {
                        PasswordListCollection.TRASH -> Unit
                        PasswordListCollection.ARCHIVE -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (desktop) {
                                FilledTonalButton(onClick = { state.setEntriesArchived(setOf(entry.id), false) }, shapes = ButtonDefaults.shapes()) {
                                    Text(stringResource(Res.string.migration_password_restore))
                                }
                            } else {
                                TextButton(onClick = { state.setEntriesArchived(setOf(entry.id), false) }) { Text(stringResource(Res.string.migration_password_restore)) }
                            }
                            TextButton(onClick = { onDismiss(); onEntrySelected(entry.id) }) { Text(stringResource(Res.string.open_link)) }
                        }
                        PasswordListCollection.TIMELINE -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(passwordTimestampLabel(entry.updatedAtEpochMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                DesktopMetaPill(stringResource(Res.string.password_history_title) + " · ${entry.passwordHistory.size}")
                            }
                            TextButton(onClick = { onDismiss(); onEntrySelected(entry.id) }) { Text(stringResource(Res.string.password_history_title)) }
                        }
                    }
                }
            }
        }
    }
    permanentDelete?.let { entry -> PasswordDestructiveDialog(
        stringResource(Res.string.migration_password_permanent_delete), stringResource(Res.string.migration_password_permanent_warning), stringResource(Res.string.delete),
        { permanentDelete = null }, { state.permanentlyDeleteEntry(entry.id); permanentDelete = null },
    ) }
}

@Composable
internal fun DeletedPasswordProject(state: VaultAppState, members: List<VaultEntry>, delete: (VaultEntry) -> Unit) {
    val first = members.first()
    var expanded by remember(first.localPasswordProjectIdentity()) { mutableStateOf(false) }
    PasswordDetailSurface(first.title) {
        if (members.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ state.restoreDeletedProject(members.mapTo(mutableSetOf()) { it.id }) }) {
                    Text(stringResource(Res.string.ux_restore_project, members.size))
                }
                TextButton({ expanded = !expanded }) { Text(stringResource(if (expanded) Res.string.collapse else Res.string.expand)) }
            }
        }
        if (members.size == 1 || expanded) for (entry in members) {
            Text(entry.username.ifBlank { entry.website.ifBlank { entry.title } }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ state.restoreDeletedEntry(entry.id) }) { Text(stringResource(Res.string.migration_password_restore)) }
                TextButton({ delete(entry) }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
