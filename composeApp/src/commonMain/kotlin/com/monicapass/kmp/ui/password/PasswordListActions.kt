package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.ReferenceModalBottomSheet
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.VaultAppState
import androidx.compose.ui.window.Dialog
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopHorizontalWheelScroll
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class PasswordListCollection { ARCHIVE, TRASH, TIMELINE }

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
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            val exitSel = stringResource(Res.string.exit_selection_mode)
            val favSel = stringResource(Res.string.favorite)
            val moveSel = stringResource(Res.string.move_to_category)
            val stackSel = stringResource(Res.string.batch_stack_mode_stack)
            val archiveSel = stringResource(Res.string.archive_page_title)
            val deleteSel = stringResource(Res.string.delete)
            val moreSel = stringResource(Res.string.more_options)
            val barScroll = rememberScrollState()
            Row(verticalAlignment = Alignment.CenterVertically) {
                DesktopTooltip(exitSel) { IconButton(onClick = { onSelectionChange(emptySet()) }, modifier = Modifier.desktopPointerHand()) { Icon(MonicaIcons.Action.clear, exitSel) } }
                Text(stringResource(Res.string.selected_items, count), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onSelectionChange(if (allVisible) selectedIds - visibleIds else selectedIds + visibleIds) }, modifier = Modifier.desktopPointerHand()) {
                    Text(stringResource(if (allVisible) Res.string.deselect_all else Res.string.select_all))
                }
            }
            Row(Modifier.fillMaxWidth().desktopHorizontalWheelScroll(barScroll).horizontalScroll(barScroll), horizontalArrangement = Arrangement.Center) {
                DesktopTooltip(favSel) { IconButton(onClick = { state.toggleEntriesFavorite(selectedIds) }, modifier = Modifier.desktopPointerHand()) { Icon(MonicaIcons.Action.favorite, favSel) } }
                DesktopTooltip(moveSel) { IconButton(onClick = { categoryPicker = true }, modifier = Modifier.desktopPointerHand()) { Icon(MonicaIcons.Action.folder, moveSel) } }
                DesktopTooltip(stackSel) { IconButton(onClick = { stackConfirmation = true }, enabled = count >= 2, modifier = Modifier.desktopPointerHand(count >= 2)) { Icon(MonicaIcons.Action.grid, stackSel) } }
                DesktopTooltip(archiveSel) { IconButton(onClick = { state.setEntriesArchived(selectedIds, true); onSelectionChange(emptySet()) }, modifier = Modifier.desktopPointerHand()) { Icon(MonicaIcons.Action.archive, archiveSel) } }
                DesktopTooltip(deleteSel) { IconButton(onClick = { deleteConfirmation = true }, modifier = Modifier.desktopPointerHand()) { Icon(MonicaIcons.Action.delete, deleteSel, tint = MaterialTheme.colorScheme.error) } }
                Box {
                    DesktopTooltip(moreSel) { IconButton(onClick = { more = true }, modifier = Modifier.desktopPointerHand()) { Icon(MonicaIcons.Action.more, moreSel) } }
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
        onDismissRequest = { categoryPicker = false }, title = { Text(stringResource(Res.string.move_to_category)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                TextButton(onClick = { state.moveEntriesToCategory(selectedIds, null); categoryPicker = false; onSelectionChange(emptySet()) }) {
                    Text(stringResource(Res.string.category_none))
                }
                state.categoryRecords.sortedBy { it.sortOrder }.forEach { category ->
                    TextButton(onClick = { state.moveEntriesToCategory(selectedIds, category.id); categoryPicker = false; onSelectionChange(emptySet()) }) { Text(category.name) }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = { categoryPicker = false }) { Text(stringResource(Res.string.cancel)) } },
    )
    if (deleteConfirmation) PasswordDestructiveDialog(
        stringResource(Res.string.vault_batch_delete_title, count), stringResource(Res.string.vault_batch_delete_message), stringResource(Res.string.delete),
        { deleteConfirmation = false }, { state.deleteEntries(selectedIds); deleteConfirmation = false; onSelectionChange(emptySet()) },
    )
    if (stackConfirmation) AlertDialog(
        onDismissRequest = { stackConfirmation = false }, title = { Text(stringResource(Res.string.batch_stack_mode_stack)) },
        text = { Text(stringResource(Res.string.batch_stack_mode_stack_desc)) },
        confirmButton = { TextButton(onClick = { state.stackEntries(selectedIds); stackConfirmation = false; onSelectionChange(emptySet()) }) { Text(stringResource(Res.string.confirm)) } },
        dismissButton = { TextButton(onClick = { stackConfirmation = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordDisplayOptionsSheet(preferences: UiCustomizationPreferences, onChange: (UiCustomizationPreferences) -> Unit, onDismiss: () -> Unit) {
    val stackOpts = listOf(UiCustomizationPreferences.STACK_CARD_AUTO to stringResource(Res.string.stack_mode_auto),
        UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED to stringResource(Res.string.stack_mode_expand))
    val groupOpts = listOf(
        UiCustomizationPreferences.PASSWORD_GROUP_SMART to stringResource(Res.string.group_mode_smart),
        UiCustomizationPreferences.PASSWORD_GROUP_NOTE to stringResource(Res.string.group_mode_note),
        UiCustomizationPreferences.PASSWORD_GROUP_WEBSITE to stringResource(Res.string.group_mode_website),
        UiCustomizationPreferences.PASSWORD_GROUP_APP to stringResource(Res.string.group_mode_app),
        UiCustomizationPreferences.PASSWORD_GROUP_TITLE to stringResource(Res.string.group_mode_title),
    )
    val cardOpts = listOf(
        UiCustomizationPreferences.PASSWORD_CARD_SHOW_ALL to stringResource(Res.string.display_mode_all),
        UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME to stringResource(Res.string.display_mode_title_username),
        UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY to stringResource(Res.string.display_mode_title_only),
    )
    val body: @Composable () -> Unit = {
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.display_options_menu_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    if (isDesktopUi) {
                        val closeLabel = stringResource(Res.string.cancel)
                        DesktopTooltip(closeLabel) {
                            IconButton(onClick = onDismiss, modifier = Modifier.desktopPointerHand()) { Icon(MonicaIcons.Action.clear, closeLabel) }
                        }
                    }
                }
                Text(stringResource(Res.string.stack_mode_menu_title), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    stackOpts.forEachIndexed { idx, (value, label) ->
                        SegmentedButton(preferences.stackCardMode == value, { onChange(preferences.copy(stackCardMode = value)); onDismiss() },
                            shape = SegmentedButtonDefaults.itemShape(idx, stackOpts.size), modifier = Modifier.desktopPointerHand()) { Text(label, maxLines = 1) }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text(stringResource(Res.string.group_mode_menu_title), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    groupOpts.forEachIndexed { idx, (value, label) ->
                        Surface(
                            onClick = { onChange(preferences.copy(passwordGroupMode = value)); onDismiss() },
                            shape = RoundedCornerShape(
                                topStart = if (idx == 0) 20.dp else 4.dp, topEnd = if (idx == 0) 20.dp else 4.dp,
                                bottomStart = if (idx == groupOpts.lastIndex) 20.dp else 4.dp, bottomEnd = if (idx == groupOpts.lastIndex) 20.dp else 4.dp,
                            ),
                            color = if (preferences.passwordGroupMode == value) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth().desktopPointerHand(),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(preferences.passwordGroupMode == value, onClick = null)
                                Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text(stringResource(Res.string.password_card_display_mode_title), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    cardOpts.forEachIndexed { idx, (value, label) ->
                        SegmentedButton(preferences.passwordCardDisplayMode == value, { onChange(preferences.withPasswordCardDisplayMode(value)); onDismiss() },
                            shape = SegmentedButtonDefaults.itemShape(idx, cardOpts.size), modifier = Modifier.desktopPointerHand()) { Text(label, maxLines = 1) }
                    }
                }
            }
            DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    if (isDesktopUi) {
        Dialog(onDismissRequest = onDismiss) {
            Surface(Modifier.widthIn(min = 380.dp, max = 520.dp).heightIn(max = 640.dp),
                shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 6.dp) { body() }
        }
    } else {
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) { body() }
    }
}

@Composable
private fun PasswordOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
    ReferenceModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(stringResource(when (collection) {
            PasswordListCollection.ARCHIVE -> Res.string.archive_page_title
            PasswordListCollection.TRASH -> Res.string.trash_bin
            PasswordListCollection.TIMELINE -> Res.string.timeline_title
        }), Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (entries.isEmpty()) item { Text(stringResource(Res.string.no_results), Modifier.padding(16.dp)) }
            items(entries, key = VaultEntry::id) { entry ->
                PasswordDetailSurface(entry.title) {
                    Text(entry.username, style = MaterialTheme.typography.bodyMedium)
                    when (collection) {
                        PasswordListCollection.TRASH -> Row {
                            TextButton(onClick = { state.restoreDeletedEntry(entry.id) }) { Text(stringResource(Res.string.migration_password_restore)) }
                            TextButton(onClick = { permanentDelete = entry }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
                        }
                        PasswordListCollection.ARCHIVE -> Row {
                            TextButton(onClick = { state.setEntriesArchived(setOf(entry.id), false) }) { Text(stringResource(Res.string.migration_password_restore)) }
                            TextButton(onClick = { onDismiss(); onEntrySelected(entry.id) }) { Text(stringResource(Res.string.open_link)) }
                        }
                        PasswordListCollection.TIMELINE -> {
                            Text(passwordTimestampLabel(entry.updatedAtEpochMillis), style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(Res.string.password_history_title) + " · ${entry.passwordHistory.size}")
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
