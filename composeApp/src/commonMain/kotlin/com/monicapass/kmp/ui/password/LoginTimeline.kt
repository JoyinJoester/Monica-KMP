package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.vault.LoginNoteVersion
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal class LoginActivity(val entry: VaultEntry, val time: Long, val label: StringResource,
    val password: VaultPasswordHistoryEntry? = null, val note: LoginNoteVersion? = null)

internal fun loginActivities(entries: List<VaultEntry>, notes: Map<String, List<LoginNoteVersion>>) = buildList {
    for (entry in entries) {
        if (entry.isDeleted) continue
        if (entry.createdAtEpochMillis > 0) add(LoginActivity(entry, entry.createdAtEpochMillis, Res.string.timeline_op_create))
        val versions = notes[entry.id].orEmpty()
        entry.passwordHistory.forEach { add(LoginActivity(entry, it.lastUsedAtEpochMillis, Res.string.password_history_title, password = it)) }
        versions.forEach { add(LoginActivity(entry, it.changedAt, Res.string.notes, note = it)) }
        val archived = entry.archivedAtEpochMillis?.takeIf { entry.isArchived }
        if (archived != null) add(LoginActivity(entry, archived, Res.string.archive_page_title))
        val updated = entry.updatedAtEpochMillis
        if (updated > entry.createdAtEpochMillis && updated != archived &&
            entry.passwordHistory.none { it.lastUsedAtEpochMillis == updated } && versions.none { it.changedAt == updated }) {
            add(LoginActivity(entry, updated, Res.string.timeline_op_update))
        }
    }
}.sortedByDescending { it.time }

@Composable
internal fun LoginTimeline(state: VaultAppState, entries: List<VaultEntry>, open: ((String) -> Unit)? = null) {
    val events = remember(entries, state.loginNoteHistory) { loginActivities(entries, state.loginNoteHistory) }
    var comparison by remember(events) { mutableStateOf<LoginActivity?>(null) }
    LazyColumn(Modifier.testTag("login_timeline").fillMaxWidth().heightIn(max = if (open == null) 300.dp else 560.dp),
        contentPadding = PaddingValues(if (open == null) 0.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (events.isEmpty()) item { Text(stringResource(Res.string.no_results)) }
        items(events) { event ->
            val entry = event.entry
            val compare = event.note != null || !event.password?.password.isNullOrEmpty()
            Surface(onClick = { if (compare) comparison = event else open?.invoke(entry.id) },
                enabled = compare || open != null, shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    if (open != null) {
                        Text(entry.title, style = MaterialTheme.typography.titleSmall)
                        if (entry.username.isNotBlank()) {
                            Text(entry.username, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(stringResource(event.label) + " · " + passwordTimestampLabel(event.time),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    comparison?.takeIf { state.isUnlocked && it.entry in state.entries }?.let { event ->
        val entry = event.entry
        val previous = event.note?.text ?: checkNotNull(event.password).password
        val current = if (event.note != null) entry.notes else entry.password
        val editable = entry.resolveOwnership() == VaultPasswordOwnership.MonicaLocal && !state.editorSaveBusy
        AlertDialog(onDismissRequest = { comparison = null }, title = { Text(entry.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(event.label) + " · " + passwordTimestampLabel(event.time))
                    PasswordDetailField(stringResource(Res.string.history_current_version), current, protected = true, copyable = false)
                    PasswordDetailField(stringResource(Res.string.previous), previous, protected = true, copyable = false)
                }
            }, confirmButton = {
                TextButton(enabled = editable && current != previous, onClick = {
                    state.changeLoginVersion(entry, event.password?.id, event.note)
                    comparison = null
                }) { Text(stringResource(Res.string.restore_version)) }
            }, dismissButton = {
                Row {
                    if (event.note != null) TextButton(enabled = editable, onClick = {
                        state.changeLoginVersion(entry, note = event.note, deleteNote = true)
                        comparison = null
                    }) { Text(stringResource(Res.string.delete)) }
                    TextButton(onClick = { comparison = null }) { Text(stringResource(Res.string.cancel)) }
                }
            })
    }
}
