package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

enum class DesktopMenuGroup { PRIMARY, SELECTION, ORGANIZE, DESTRUCTIVE }
enum class DesktopMenuShortcut(val label: String) { OPEN("Enter"), EDIT("F2"), SELECT("Space"), COPY("Ctrl+C") }

data class DesktopMenuAction(
    val label: String,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val group: DesktopMenuGroup = if (destructive) DesktopMenuGroup.DESTRUCTIVE else DesktopMenuGroup.PRIMARY,
    val shortcut: DesktopMenuShortcut? = null,
    val enabled: Boolean = true,
    val singleItemOnly: Boolean = false,
    val scopeCount: Int? = null,
    val action: () -> Unit,
) {
    val available: Boolean get() = enabled && !(singleItemOnly && (scopeCount ?: 1) > 1)
}

fun List<DesktopMenuAction>.withDesktopSelectionScope(count: Int): List<DesktopMenuAction> =
    map { it.copy(scopeCount = count) }

@Composable
expect fun DesktopItemContextMenu(actions: List<DesktopMenuAction>, keyboardOnly: Boolean = false, content: @Composable () -> Unit)

expect fun Modifier.desktopItemClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onModifiedClick: ((control: Boolean, shift: Boolean) -> Unit)? = null,
    enabled: Boolean = true,
    desktopInteractionSource: MutableInteractionSource? = null,
): Modifier

/** A shared desktop list accepts double-clicks only on consecutive clicks in the same row. */
internal class DesktopImmediateClickSequence {
    data class Click(val row: Any, val position: Offset, val time: Long)
    var last: Click? = null
}

internal val LocalDesktopImmediateClickSequence = staticCompositionLocalOf<DesktopImmediateClickSequence?> { null }

data class DesktopSelection(val ids: Set<String>, val anchor: String?)

/** Selection operates in displayed order; hidden items never enter a range or survive a filter. */
fun desktopRangeSelection(
    orderedIds: List<String>, selected: Set<String>, anchor: String?, clicked: String,
    control: Boolean, shift: Boolean,
): DesktopSelection {
    val visible = orderedIds.distinct()
    if (clicked !in visible) return DesktopSelection(selected.intersect(visible.toSet()), anchor?.takeIf { it in visible })
    val current = selected.intersect(visible.toSet())
    val retainedAnchor = anchor?.takeIf { it in visible }
    if (shift) {
        val start = visible.indexOf(retainedAnchor ?: clicked)
        val end = visible.indexOf(clicked)
        val range = visible.subList(minOf(start, end), maxOf(start, end) + 1).toSet()
        return DesktopSelection(if (control) current + range else range, retainedAnchor ?: clicked)
    }
    return DesktopSelection(if (control) {
        if (clicked in current) current - clicked else current + clicked
    } else setOf(clicked), clicked)
}
