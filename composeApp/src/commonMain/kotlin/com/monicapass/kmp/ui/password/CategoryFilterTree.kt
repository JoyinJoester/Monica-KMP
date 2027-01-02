package com.monicapass.kmp.ui.password

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.desktop.DesktopItemContextMenu
import com.monicapass.kmp.ui.desktop.DesktopMenuAction
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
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

private data class FolderRow(
    val folder: VaultCategory,
    val label: String,
    // One rail per ancestor. A continuing rail leads to a later sibling.
    val rails: List<Boolean>,
    val hasChildren: Boolean,
)

// Imported paths can omit intermediate folders. Keep those segments in the visible label.
private fun folderRows(folders: List<VaultCategory>, collapsed: Set<String>, searching: Boolean): List<FolderRow> {
    if (searching) return folders.map { FolderRow(it, it.name, emptyList(), false) }
    // Identical paths in separate vaults must not make one vault a child of another.
    fun VaultCategory.pathKey(path: String) = Triple(bitwardenVaultId, mdbxDatabaseId, path)
    val byPath = folders.associateBy { it.pathKey(it.name) }
    val children = folders.groupBy { folder ->
        var path = folder.name.substringBeforeLast('/', "")
        while (path.isNotEmpty() && folder.pathKey(path) !in byPath) path = path.substringBeforeLast('/', "")
        if (path.isEmpty()) null else byPath[folder.pathKey(path)]?.id
    }
    return buildList {
        fun appendChildren(parent: VaultCategory?, ancestors: List<Boolean>) {
            val siblings = children[parent?.id].orEmpty()
            siblings.forEachIndexed { index, folder ->
                val label = if (parent == null) folder.name else folder.name.removePrefix(parent.name + "/")
                val rails = if (parent == null) emptyList() else ancestors + (index < siblings.lastIndex)
                add(FolderRow(folder, label, rails, folder.id in children))
                if (folder.id !in collapsed) appendChildren(folder, rails)
            }
        }
        appendChildren(null, emptyList())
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
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Reserve space for text and controls even in a narrow picker with deep paths.
        val gutter = (maxWidth - if (onManage == null) 170.dp else 230.dp).coerceAtLeast(23.dp)
        val depth = rows.maxOfOrNull { it.rails.size }?.coerceAtLeast(1) ?: 1
        val step = (gutter / depth).coerceIn(12.dp, 23.dp)
        val visibleLevels = (gutter / step).toInt()
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (allLabel != null) {
                FolderFilterRow(allLabel, allTag, allSelected, first = true, last = true, onClick = onAll)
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
                    val level = row.rails.size
                    val root = !searching && level == 0
                    FolderFilterRow(
                        row.label, tagPrefix + folder.id, selectedId == folder.id,
                        first = root || rows.getOrNull(index - 1)?.rails?.size != level,
                        last = root || rows.getOrNull(index + 1)?.rails?.size != level,
                        modifier = if (root && (index > 0 || allLabel != null)) Modifier.padding(top = 5.dp) else Modifier,
                        rails = row.rails.takeLast(visibleLevels), step = step,
                        count = counts?.getOrElse(folder.id) { 0 }, actions = actions,
                        expanded = if (row.hasChildren) folder.id !in collapsed else null,
                        toggle = { collapsed = if (folder.id in collapsed) collapsed - folder.id else collapsed + folder.id },
                        onClick = { onSelect(folder) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderFilterRow(
    label: String, tag: String, selected: Boolean, first: Boolean, last: Boolean,
    modifier: Modifier = Modifier, rails: List<Boolean> = emptyList(), step: Dp = 23.dp,
    count: Int? = null, actions: List<DesktopMenuAction> = emptyList(),
    expanded: Boolean? = null, toggle: () -> Unit = {}, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val top = if (first) 23.dp else 5.dp
    val bottom = if (last) 23.dp else 5.dp
    val animate = materialMotionEnabled()
    val surface = if (colors.surfaceContainerHighest.luminance() > colors.surfaceContainerLowest.luminance()) {
        colors.surfaceContainerHighest
    } else colors.surfaceContainerLowest
    val fill by animateColorAsState(
        if (selected) colors.primaryContainer else surface,
        animationSpec = if (animate) spring() else snap(), label = "folderFill",
    )
    val row: @Composable () -> Unit = {
        Surface(
            modifier = modifier.fillMaxWidth().folderBranches(rails, step, colors.outlineVariant, selected),
            shape = RoundedCornerShape(top, top, bottom, bottom),
            color = fill,
            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        ) {
            Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).testTag(tag).onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                            Key.DirectionUp -> focus.moveFocus(FocusDirection.Up)
                            Key.DirectionDown -> focus.moveFocus(FocusDirection.Down)
                            else -> false
                        }
                    }.selectable(selected, role = Role.RadioButton, onClick = onClick)
                        .heightIn(min = 54.dp).padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.size(34.dp).background(if (selected) colors.primary else colors.primaryContainer, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MonicaIcons.Action.folder, null, Modifier.size(19.dp),
                            tint = if (selected) colors.onPrimary else colors.onPrimaryContainer)
                    }
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected || rails.isEmpty()) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelMedium)
                    if (selected) Icon(Icons.Default.CheckCircle, null, Modifier.size(21.dp), tint = colors.primary)
                }
                if (expanded != null) {
                    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
                    val angle by animateFloatAsState(
                        if (expanded) sign * 90f else 0f,
                        animationSpec = if (animate) spring() else snap(), label = "folderArrow",
                    )
                    IconButton(toggle, Modifier.size(40.dp).testTag("$tag-toggle")) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            stringResource(if (expanded) Res.string.collapse else Res.string.expand) + " · " + label,
                            Modifier.size(28.dp).background(colors.surfaceContainerHigh, CircleShape).padding(4.dp).rotate(angle),
                            tint = colors.onSurfaceVariant)
                    }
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

@Composable
private fun Modifier.folderBranches(rails: List<Boolean>, step: Dp, line: Color, selected: Boolean): Modifier {
    if (rails.isEmpty()) return this
    val branch = if (selected) MaterialTheme.colorScheme.primary else line
    return drawBehind {
        val direction = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
        val start = if (direction < 0) size.width else 0f
        val stride = direction * step.toPx()
        val stroke = 1.6.dp.toPx()
        val top = -3.dp.toPx()
        val mid = size.height / 2
        rails.forEachIndexed { index, continues ->
            val x = start + stride * (index + 0.5f)
            if (continues) drawLine(line, Offset(x, top), Offset(x, size.height), stroke)
            if (index == rails.lastIndex) {
                val radius = minOf(8.dp.toPx(), step.toPx() / 2)
                val path = Path().apply {
                    moveTo(x, top)
                    lineTo(x, mid - radius)
                    quadraticTo(x, mid, x + direction * radius, mid)
                    lineTo(start + stride * rails.size, mid)
                }
                drawPath(path, branch, style = Stroke(stroke))
            }
        }
    }.padding(start = step * rails.size)
}
