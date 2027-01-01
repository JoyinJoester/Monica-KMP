package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.DesktopConnectedAction
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.secondary.DesktopMarkdownInsert.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val headings = listOf(HEADING_1, HEADING_2, HEADING_3)
private val formatGroups = listOf(
    listOf(BOLD, ITALIC, STRIKE),
    listOf(BULLET, NUMBERED, TASK),
    listOf(QUOTE, INLINE_CODE, CODE_BLOCK, LINK),
    listOf(TABLE, RULE),
)
private val compactGroups = listOf(listOf(BOLD))
private val compactOverflow = formatGroups.flatten().drop(1)

private fun DesktopMarkdownInsert.icon() = when (this) {
    HEADING_1, HEADING_2, HEADING_3 -> Icons.Default.Title
    BOLD -> MonicaIcons.Action.bold
    ITALIC -> MonicaIcons.Action.italic
    STRIKE -> Icons.Default.FormatStrikethrough
    BULLET -> MonicaIcons.Action.bulletList
    NUMBERED -> Icons.Default.FormatListNumbered
    TASK -> Icons.Default.Checklist
    QUOTE -> MonicaIcons.Action.quote
    INLINE_CODE -> MonicaIcons.Action.code
    CODE_BLOCK -> Icons.Default.DataObject
    LINK -> MonicaIcons.Action.link
    TABLE -> Icons.Default.TableChart
    RULE -> Icons.Default.HorizontalRule
}

@Composable
internal fun DesktopMarkdownToolbar(
    field: TextFieldValue, enabled: Boolean, canUndo: Boolean, canRedo: Boolean,
    onInsert: (DesktopMarkdownInsert) -> Unit, onUndo: () -> Unit, onRedo: () -> Unit,
) {
    BoxWithConstraints {
        // Reserve room for headings, overflow and undo/redo before adding format groups.
        val visible = when {
            maxWidth >= 650.dp -> 4
            maxWidth >= 610.dp -> 3
            maxWidth >= 440.dp -> 2
            maxWidth >= 316.dp -> 1
            else -> 0
        }
        Surface(Modifier.testTag("note_format_toolbar"), shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 2.dp) {
            FlowRow(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FormatMenu(headings, enabled, onInsert, heading = true)
                val groups = if (visible == 0) compactGroups else formatGroups.take(visible)
                groups.forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        group.forEachIndexed { index, action ->
                            val active = hasDesktopMarkdownStyle(field, action)
                            val shortcut = when (action) {
                                BOLD -> "  Ctrl+B"
                                ITALIC -> "  Ctrl+I"
                                else -> ""
                            }
                            DesktopConnectedAction(
                                ActionStripItem(action.icon(), desktopMarkdownInsertLabel(action) + shortcut,
                                    { onInsert(action) }, enabled = enabled,
                                    modifier = Modifier.testTag("note_format_${action.name}").semantics { selected = active }),
                                first = index == 0, last = index == group.lastIndex, active = active, compact = true,
                            )
                        }
                    }
                }
                if (visible < formatGroups.size) {
                    val more = if (visible == 0) compactOverflow else formatGroups.drop(visible).flatten()
                    FormatMenu(more, enabled, onInsert)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopConnectedAction(ActionStripItem(Icons.AutoMirrored.Filled.Undo,
                        stringResource(Res.string.desktop_note_undo) + "  Ctrl+Z", onUndo, enabled = enabled && canUndo,
                        modifier = Modifier.testTag("note_format_undo")), first = true, last = false, compact = true)
                    DesktopConnectedAction(ActionStripItem(Icons.AutoMirrored.Filled.Redo,
                        stringResource(Res.string.desktop_note_redo) + "  Ctrl+Y", onRedo, enabled = enabled && canRedo,
                        modifier = Modifier.testTag("note_format_redo")), first = false, last = true, compact = true)
                }
            }
        }
    }
}

@Composable
private fun FormatMenu(actions: List<DesktopMarkdownInsert>, enabled: Boolean,
    onInsert: (DesktopMarkdownInsert) -> Unit, heading: Boolean = false) {
    var open by remember(actions) { mutableStateOf(false) }
    Box {
        DesktopConnectedAction(ActionStripItem(
            if (heading) Icons.Default.Title else MonicaIcons.Action.more,
            stringResource(if (heading) Res.string.title else Res.string.more_options),
            { open = true }, enabled = enabled,
            modifier = Modifier.testTag(if (heading) "note_format_headings" else "note_format_more")),
            first = true, last = true, active = open, compact = true)
        MonicaDropdownMenu(open && enabled, { open = false }) {
            actions.forEach { action ->
                MonicaDropdownMenuItem(text = { Text(desktopMarkdownInsertLabel(action)) },
                    leadingIcon = { Icon(action.icon(), null, Modifier.size(18.dp)) },
                    onClick = { open = false; onInsert(action) }, modifier = Modifier.testTag("note_format_${action.name}"))
            }
        }
    }
}
