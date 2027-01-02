package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.desktop.DesktopItemContextMenu
import com.monicapass.kmp.ui.desktop.DesktopMenuAction
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NewFolderAction(tag: String, onClick: () -> Unit) {
    val label = stringResource(Res.string.providers_new_folder)
    if (LocalDensity.current.fontScale > 1.2f) {
        FilterActionIconButton(MonicaIcons.Action.add, label, tag, onClick, size = 44.dp)
    } else {
        FilledTonalButton(onClick, Modifier.widthIn(max = 172.dp).testTag(tag),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class FolderRow(val folder: VaultCategory, val label: String, val depth: Int, val hasChildren: Boolean)

// Imported paths can omit intermediate folders. Keep those segments in the visible label.
private fun folderRows(folders: List<VaultCategory>, collapsed: Set<String>, searching: Boolean): List<FolderRow> {
    if (searching) return folders.map { FolderRow(it, it.name, 0, false) }
    val byPath = folders.associateBy { it.name }
    val children = folders.groupBy { folder ->
        var path = folder.name.substringBeforeLast('/', "")
        while (path.isNotEmpty() && path !in byPath) path = path.substringBeforeLast('/', "")
        if (path.isEmpty()) null else byPath[path]?.id
    }
    return buildList {
        fun appendChildren(parent: VaultCategory?, depth: Int) {
            children[parent?.id].orEmpty().forEach { folder ->
                val label = if (parent == null) folder.name else folder.name.removePrefix(parent.name + "/")
                add(FolderRow(folder, label, depth, folder.id in children))
                if (folder.id !in collapsed) appendChildren(folder, depth + 1)
            }
        }
        appendChildren(null, 0)
    }
}

@Composable
internal fun CategoryFilterTree(
    matching: List<VaultCategory>,
    searching: Boolean,
    selectedId: String?,
    allLabel: String?,
    allTag: String,
    tagPrefix: String,
    onAll: () -> Unit,
    onSelect: (VaultCategory) -> Unit,
    allSelected: Boolean = selectedId == null,
    counts: Map<String, Int>? = null,
    onManage: ((VaultCategory, FolderAction) -> Unit)? = null,
) {
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    val rows = remember(matching, collapsed, searching) { folderRows(matching, collapsed, searching) }
    val tree = rows.any { it.hasChildren }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (allLabel != null) {
            FolderFilterRow(allLabel, allTag, allSelected, first = true, last = rows.isEmpty(), onClick = onAll)
        }
        rows.forEachIndexed { index, row ->
            val folder = row.folder
            key(folder.id) {
                val actions = if (onManage == null) emptyList() else listOf(
                    DesktopMenuAction(stringResource(Res.string.kmp_filter_new_subfolder), MonicaIcons.Action.add) {
                        collapsed = collapsed - folder.id
                        onManage(folder, FolderAction.CREATE)
                    },
                    DesktopMenuAction(stringResource(Res.string.rename_category), MonicaIcons.Action.edit) { onManage(folder, FolderAction.RENAME) },
                    DesktopMenuAction(stringResource(Res.string.move_folder_title), MonicaIcons.Action.folder) { onManage(folder, FolderAction.MOVE) },
                    DesktopMenuAction(stringResource(Res.string.delete), MonicaIcons.Action.delete, destructive = true) { onManage(folder, FolderAction.DELETE) },
                )
                FolderFilterRow(
                    row.label, tagPrefix + folder.id, selectedId == folder.id,
                    first = index == 0 && allLabel == null, last = index == rows.lastIndex,
                    tree = tree, depth = row.depth, count = counts?.getOrElse(folder.id) { 0 }, actions = actions,
                    expanded = if (row.hasChildren) folder.id !in collapsed else null,
                    toggle = { collapsed = if (folder.id in collapsed) collapsed - folder.id else collapsed + folder.id },
                    onClick = { onSelect(folder) },
                )
            }
        }
    }
}

@Composable
private fun FolderFilterRow(
    label: String, tag: String, selected: Boolean, first: Boolean, last: Boolean,
    tree: Boolean = false, depth: Int = 0, count: Int? = null, actions: List<DesktopMenuAction> = emptyList(),
    expanded: Boolean? = null, toggle: () -> Unit = {}, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val shape = connectedRowShape(first, last)
    val inset = when {
        expanded != null -> 0.dp
        tree -> 32.dp
        else -> 14.dp
    }
    val row: @Composable () -> Unit = {
        Surface(
            shape = shape,
            color = if (selected) colors.secondaryContainer else colors.surfaceContainerLowest,
            contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        ) {
            Row(Modifier.fillMaxWidth().padding(start = (depth.coerceAtMost(4) * 20).dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (expanded != null) FilterActionIconButton(
                    icon = if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore,
                    label = stringResource(if (expanded) Res.string.collapse else Res.string.expand) + " · " + label,
                    tag = "$tag-toggle", onClick = toggle, tonal = false, size = 32.dp,
                )
                Row(
                    Modifier.weight(1f).testTag(tag).onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                            Key.DirectionUp -> focus.moveFocus(FocusDirection.Up)
                            Key.DirectionDown -> focus.moveFocus(FocusDirection.Down)
                            else -> false
                        }
                    }.selectable(selected, role = Role.RadioButton, onClick = onClick)
                        .heightIn(min = 52.dp).padding(start = inset, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(if (selected) MonicaIcons.Action.check else MonicaIcons.Action.folder, null,
                        modifier = Modifier.size(20.dp), tint = if (selected) colors.onSecondaryContainer else colors.primary)
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelMedium)
                }
                if (actions.isNotEmpty()) {
                    var open by remember { mutableStateOf(false) }
                    Box {
                        FilterActionIconButton(MonicaIcons.Action.more, stringResource(Res.string.more_options) + " · " + label,
                            "$tag-more", { open = true }, tonal = false)
                        MonicaDropdownMenu(open, { open = false }) {
                            actions.forEach { action ->
                                MonicaDropdownMenuItem(
                                    text = { Text(action.label) }, leadingIcon = { action.icon?.let { Icon(it, null) } },
                                    destructive = action.destructive, onClick = { open = false; action.action() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (actions.isEmpty()) row() else DesktopItemContextMenu(actions, content = row)
}
