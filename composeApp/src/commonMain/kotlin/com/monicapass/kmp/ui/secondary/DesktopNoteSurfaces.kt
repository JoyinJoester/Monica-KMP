package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi

/** Shared visual groups for the note workbench, using the active theme's semantic colors. */
@Composable
internal fun NoteToolGroup(content: @Composable ColumnScope.() -> Unit) {
    val desktop = isDesktopUi
    Surface(
        Modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
        color = if (desktop) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer,
        border = if (desktop) desktopCardBorder() else null,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun NoteOutlineEntry(text: String, level: Int, index: Int, count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 44.dp),
        shape = RoundedCornerShape(topStart = if (index == 0) 18.dp else 4.dp, topEnd = if (index == 0) 18.dp else 4.dp,
            bottomStart = if (index == count - 1) 18.dp else 4.dp, bottomEnd = if (index == count - 1) 18.dp else 4.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
        Text("H$level", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text(text, Modifier.weight(1f).padding(start = 10.dp + ((level - 1) * 6).dp),
            style = MaterialTheme.typography.bodyMedium, fontWeight = if (level == 1) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
internal fun NoteStatusBadge(text: String, modifier: Modifier = Modifier, emphasized: Boolean = false) {
    Surface(modifier, shape = CircleShape,
        color = if (emphasized) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (emphasized) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
    }
}

/** Avoid squeezing localized status strings into narrow vertical strips at large font scales. */
@Composable
internal fun NoteDocumentFooter(status: String, cursor: String, characters: String, statusModifier: Modifier, emphasized: Boolean) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (maxWidth < 640.dp * fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NoteStatusBadge(status, statusModifier, emphasized)
                    Spacer(Modifier.weight(1f))
                    Text(characters, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(cursor, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                NoteStatusBadge(status, statusModifier, emphasized)
                Spacer(Modifier.weight(1f))
                Text(cursor, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(characters, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}
