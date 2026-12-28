package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.ReferenceModalBottomSheet

/** Layout ported from Android PasswordCredentialEditorBar; account save semantics stay in the session. */
@Composable
internal fun IndependentCredentialBar(selected: Int?, credentialCount: Int, username: String, busy: Boolean, canSave: Boolean,
    onPicker: () -> Unit, onAdd: () -> Unit, onSave: () -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val label = if (selected == null) stringResource(Res.string.common_info) else stringResource(Res.string.independent_account_number, selected + 1)
    val position = "${(selected ?: 0) + 1}/$credentialCount"
    val display = if (selected == null) stringResource(Res.string.independent_shared) else position
    if (com.monicapass.kmp.ui.desktop.isDesktopUi) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
                    .testTag("password_credential_editor_bar"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = { focus.clearFocus(); onPicker() }, enabled = !busy,
                        modifier = Modifier.weight(1f, fill = false).heightIn(min = 40.dp).semantics {
                            contentDescription = label
                            if (selected != null) stateDescription = position
                        }.testTag("independent_picker"),
                        shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(if (selected == null) Icons.Rounded.Tune else Icons.Rounded.AccountCircle, null, Modifier.size(20.dp))
                            Text(username.trim().ifEmpty { label }, Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (selected != null) Text(position, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            Icon(Icons.Rounded.ExpandLess, null, Modifier.size(18.dp))
                        }
                    }
                    OutlinedIconButton(onClick = onAdd, enabled = !busy, modifier = Modifier.testTag("independent_add"),
                        shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Rounded.Add, stringResource(Res.string.independent_add), Modifier.size(20.dp))
                    }
                }
                Button(onClick = onSave, enabled = canSave && !busy, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("independent_save")) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                    Text(stringResource(Res.string.save), Modifier.padding(start = 8.dp))
                }
            }
        }
        return
    }
    Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 16.dp).testTag("password_credential_editor_bar"),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = { focus.clearFocus(); keyboard?.hide(); onPicker() }, enabled = !busy,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics {
                contentDescription = label
                if (selected != null) stateDescription = position
            }.testTag("independent_picker"), shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shadowElevation = 3.dp) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (selected == null) Icons.Rounded.Tune else Icons.Rounded.AccountCircle, null, Modifier.size(20.dp))
                Text(display, style = MaterialTheme.typography.labelLarge, maxLines = if (selected == null) Int.MAX_VALUE else 1,
                    modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics {})
                Icon(Icons.Rounded.ExpandLess, null, Modifier.size(18.dp))
            }
        }
        FloatingActionButton(onClick = { if (!busy) onAdd() }, modifier = Modifier.testTag("independent_add").semantics { if (busy) disabled() },
            containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
            Icon(Icons.Rounded.Add, stringResource(Res.string.independent_add))
        }
        FloatingActionButton(onClick = { if (!busy && canSave) onSave() }, modifier = Modifier.testTag("independent_save").semantics { if (busy || !canSave) disabled() },
            containerColor = if (canSave && !busy) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (canSave && !busy) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Check, stringResource(Res.string.save))
        }
    }
}

/** Android's grouped credential sheet, with the existing independent draft guards retained. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun IndependentCredentialPicker(accounts: List<IndependentCredentialDraft>, selected: String?,
    onSelect: (String?) -> Unit, onRemove: (String) -> Unit, onAdd: () -> Unit, onDismiss: () -> Unit) {
    if (accounts.isEmpty()) return
    val currentIndex = accounts.indexOfFirst { it.id == selected }.coerceAtLeast(0)
    val selectedAccount = accounts.getOrNull(currentIndex)
    val removable = selected != null && accounts.size > 1 && selectedAccount?.originalEntryId == null
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = if (selected == null) 0 else currentIndex)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    fun closeThen(action: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch { try { if (!com.monicapass.kmp.ui.desktop.isDesktopUi) sheetState.hide(); action(); onDismiss() } finally { closing = false } }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetHeight = maxHeight * 0.82f
        ReferenceModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
            Column(Modifier.fillMaxWidth().heightIn(max = sheetHeight).padding(horizontal = 12.dp).selectableGroup().testTag("password_credential_sheet"),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.edit), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    FilledTonalIconButton(onClick = { closeThen {} }, enabled = !closing,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        modifier = Modifier.testTag("password_credential_close")) {
                        Icon(Icons.Rounded.Close, stringResource(Res.string.close), Modifier.size(20.dp))
                    }
                }
                IndependentCredentialSectionRow(stringResource(Res.string.common_info), selected == null, Icons.Rounded.Tune, !closing,
                    onClick = { closeThen { onSelect(null) } }, modifier = Modifier.testTag("independent_choose_common"))
                Text(stringResource(Res.string.section_credentials), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp).semantics { heading() })
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f, fill = false).testTag("password_credential_list"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(accounts, key = { _, account -> account.id }) { index, account ->
                        val isSelected = selected == account.id
                        val label = stringResource(Res.string.independent_account_number, index + 1)
                        val name = account.draft.username.trim()
                        val shape = RoundedCornerShape(topStart = if (index == 0) 24.dp else 4.dp, topEnd = if (index == 0) 24.dp else 4.dp,
                            bottomStart = if (index == accounts.lastIndex) 24.dp else 4.dp, bottomEnd = if (index == accounts.lastIndex) 24.dp else 4.dp)
                        IndependentCredentialSectionRow(name.ifEmpty { label }, isSelected, Icons.Rounded.AccountCircle, !closing,
                            onClick = { closeThen { onSelect(account.id) } }, modifier = Modifier.testTag("independent_choose_$index"),
                            supportingText = label.takeIf { name.isNotEmpty() }, maxTitleLines = if (name.isEmpty()) Int.MAX_VALUE else 2, shape = shape,
                            onRemove = if (isSelected && removable) ({ removing = true }) else null,
                            removeDescription = stringResource(Res.string.delete), removeTag = "independent_remove_$index")
                    }
                }
                Button(onClick = { closeThen(onAdd) }, enabled = !closing,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).heightIn(min = 52.dp).testTag("independent_picker_add"),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                    Text(stringResource(Res.string.independent_add), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    if (removing && removable) {
        val label = stringResource(Res.string.independent_account_number, currentIndex + 1)
        val name = selectedAccount?.draft?.username?.trim().orEmpty()
        AlertDialog(
            onDismissRequest = { removing = false },
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            modifier = Modifier.testTag("password_credential_remove_confirmation"),
            icon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(Res.string.delete)) },
            text = { Text(stringResource(Res.string.delete_password_message, if (name.isEmpty()) label else "$label · $name")) },
            confirmButton = {
                if (com.monicapass.kmp.ui.desktop.isDesktopUi) {
                    Button(
                        onClick = { removing = false; closeThen { selected?.let(onRemove) } },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    ) { Text(stringResource(Res.string.delete)) }
                } else {
                    TextButton(onClick = { removing = false; closeThen { selected?.let(onRemove) } },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(Res.string.delete)) }
                }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

@Composable
private fun IndependentCredentialSectionRow(
    title: String,
    selected: Boolean,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    maxTitleLines: Int = Int.MAX_VALUE,
    shape: Shape = RoundedCornerShape(24.dp),
    onRemove: (() -> Unit)? = null,
    removeDescription: String = "",
    removeTag: String = "independent_remove",
) {
    val interactions = remember { MutableInteractionSource() }
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = modifier.weight(1f).heightIn(min = 76.dp)
                    .rowMarker(interactions, enabled)
                    .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, interactionSource = interactions, indication = null, onClick = onClick)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(36.dp).background(
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                    CircleShape), contentAlignment = Alignment.Center) {
                    Icon(if (selected) Icons.Rounded.Check else icon, contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = maxTitleLines, overflow = TextOverflow.Ellipsis)
                    if (!supportingText.isNullOrBlank()) {
                        Text(supportingText, style = MaterialTheme.typography.bodySmall,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove, enabled = enabled,
                    modifier = Modifier.padding(end = 4.dp).testTag(removeTag)) {
                    Icon(Icons.Rounded.DeleteOutline, removeDescription, tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
