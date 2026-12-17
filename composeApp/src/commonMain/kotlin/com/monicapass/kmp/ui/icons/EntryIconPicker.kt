package com.monicapass.kmp.ui.icons

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.ui.ReferenceModalBottomSheet
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Passwords allow Emoji; authenticators intentionally expose only the original library/clear subset. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryIconPicker(type: String, value: String?, allowEmoji: Boolean, onDismiss: () -> Unit, onSelect: (String, String?) -> Unit, onFetchFavicon: (() -> Unit)? = null) {
    var page by remember { mutableStateOf("actions") }
    when (page) {
        "library" -> BrandIconPicker(value.takeIf { type == VaultEntry.ICON_TYPE_SIMPLE }, onDismiss) {
            onSelect(VaultEntry.ICON_TYPE_SIMPLE, it)
        }
        "emoji" -> EmojiIconPicker(value.takeIf { type == "EMOJI" }, onDismiss) { onSelect("EMOJI", it) }
        else -> ReferenceModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp).testTag("entry_icon_actions"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.custom_icon_dialog_title), style = MaterialTheme.typography.headlineSmall)
                IconActionRow(Icons.Default.Apps, stringResource(Res.string.custom_icon_pick_simple), "entry_icon_library", { page = "library" })
                if (allowEmoji) IconActionRow(Icons.Default.EmojiEmotions, stringResource(Res.string.offline_icon_emoji), "entry_icon_emoji_action", { page = "emoji" })
                if (onFetchFavicon != null) IconActionRow(MonicaIcons.Field.website, stringResource(Res.string.kmp_editor_fetch_icon), "entry_icon_favicon", onFetchFavicon)
                if (type != VaultEntry.ICON_TYPE_NONE && !value.isNullOrBlank()) IconActionRow(MonicaIcons.Action.delete, stringResource(Res.string.offline_icon_clear), "entry_icon_clear",
                    { onSelect(VaultEntry.ICON_TYPE_NONE, null) }, emphasizeError = true)
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(stringResource(Res.string.close)) }
                Spacer(Modifier.size(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrandIconPicker(currentSlug: String?, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var visibleCount by remember(query) { mutableStateOf(120) }
    val options = remember(query) { BrandIconCatalog.search(query) }
    val rows = remember(options, visibleCount) { options.take(visibleCount).chunked(2) }
    ReferenceModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag("brand_icon_picker"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.custom_icon_pick_simple), style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("brand_icon_search"),
                leadingIcon = { Icon(MonicaIcons.Action.search, null) }, placeholder = { Text(stringResource(Res.string.custom_icon_search_hint)) }, singleLine = true, shape = RoundedCornerShape(18.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp).testTag("brand_icon_list"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (options.isEmpty()) item { Text(stringResource(Res.string.custom_icon_search_empty), Modifier.padding(vertical = 24.dp)) }
                items(rows, key = { it.first().slug }) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { option ->
                            val isSelected = currentSlug?.trim()?.lowercase()?.replace(" ", "") == option.slug
                            Surface(onClick = { onSelect(option.slug) }, shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                tonalElevation = if (isSelected) 2.dp else 0.dp,
                                modifier = Modifier.weight(1f).semantics { selected = isSelected }.testTag("brand_icon_option_${option.slug}")) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    EntryIconContent(VaultEntry.ICON_TYPE_SIMPLE, option.slug, size = 22.dp, contentDescription = option.label, defaultIcon = MonicaIcons.Action.image)
                                    Text(option.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (visibleCount < options.size) item {
                    TextButton(onClick = { visibleCount += 120 }, modifier = Modifier.fillMaxWidth().testTag("brand_icon_load_more")) {
                        Text(stringResource(Res.string.custom_icon_load_more, options.size - visibleCount))
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End).testTag("brand_icon_close")) { Text(stringResource(Res.string.close)) }
            Spacer(Modifier.size(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmojiIconPicker(initial: String?, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    var value by remember { mutableStateOf(initial.orEmpty()) }
    val normalized = remember(value) { normalizeEmojiIcon(value) }
    AlertDialog(onDismissRequest = onDismiss, shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog, title = { Text(stringResource(Res.string.offline_icon_emoji)) },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().testTag("emoji_icon_input"), singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium, placeholder = { Text(stringResource(Res.string.offline_icon_emoji_hint)) },
                    isError = value.isNotBlank() && normalized == null,
                    supportingText = { Text(stringResource(if (value.isBlank() || normalized != null) Res.string.offline_icon_emoji_support else Res.string.offline_icon_emoji_invalid)) })
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    QUICK_PICK_EMOJI_ICONS.forEach { emoji ->
                        val isSelected = normalized == emoji
                        Box(Modifier.size(48.dp).clip(CircleShape)
                            .then(if (isSelected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
                            .selectable(isSelected, role = Role.RadioButton, onClick = { value = emoji }).testTag("emoji_quick_$emoji"), contentAlignment = Alignment.Center) {
                            EmojiIconText(emoji, 24.dp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { normalized?.let(onSelect) }, enabled = normalized != null, modifier = Modifier.testTag("emoji_icon_confirm")) { Text(stringResource(Res.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } })
}

@Composable
private fun IconActionRow(icon: ImageVector, label: String, tag: String, onClick: () -> Unit, emphasizeError: Boolean = false) {
    Surface(modifier = Modifier.fillMaxWidth().rowAction(onClick = onClick).testTag(tag), shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest, tonalElevation = 1.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            val color = if (emphasizeError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            Icon(icon, null, Modifier.size(20.dp), tint = color)
            Spacer(Modifier.width(12.dp))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = color)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
