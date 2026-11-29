package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.serialization.json.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MdbxLoginProjectEditor(state: MdbxWorkspaceState, review: MdbxWorkspaceState.LoginProject) {
    val original = remember(review) { review.rows.map(MdbxLoginPayload::decode) }
    val groups = remember(review) { review.rows.map { MdbxLoginPayload.credentialMetadata(it)?.get("groupId")?.jsonPrimitive?.content ?: it.item.id } }
    var edited by remember(review) { mutableStateOf(original) }
    var discard by remember(review) { mutableStateOf(false) }
    fun leave() { if (!state.busy) { if (edited == original) state.closeLoginProject() else discard = true } }
    PlatformBackHandler(!discard, ::leave)
    Scaffold(topBar = { TopAppBar(title = { Text(review.selected.item.title) }, navigationIcon = {
        IconButton(::leave, enabled = !state.busy) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) }
    }) }, bottomBar = { Button({ state.saveProject(review, edited) },
        enabled = !state.busy && edited.all { it.title.isNotBlank() && it.title.length <= 512 },
        modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("mdbx-project-save")) { Text(stringResource(Res.string.providers_save)) } }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { state.problem?.let { MdbxError(it) } }
            itemsIndexed(review.rows, key = { _, row -> row.item.id }) { index, row ->
                val draft = edited[index]; var reveal by remember { mutableStateOf(false) }
                fun patch(next: MdbxLoginDraft) { edited = edited.toMutableList().also { it[index] = next } }
                Card { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(draft.title, style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(draft.title, { patch(draft.copy(title = it)) }, label = { Text(stringResource(Res.string.providers_name)) }, enabled = !state.busy)
                    OutlinedTextField(draft.username, { username -> edited = edited.mapIndexed { rowIndex, value ->
                        if (groups[index] == groups[rowIndex]) value.copy(username = username) else value
                    } }, label = { Text(stringResource(Res.string.providers_account)) }, enabled = !state.busy)
                    OutlinedTextField(draft.password, { patch(draft.copy(password = it)) }, label = { Text(stringResource(Res.string.providers_password)) },
                        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(), enabled = !state.busy,
                        trailingIcon = { IconButton({ reveal = !reveal }) { Icon(if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                            stringResource(if (reveal) Res.string.hide_password else Res.string.show_password)) } })
                    OutlinedTextField(draft.website, { patch(draft.copy(website = it)) }, label = { Text(stringResource(Res.string.providers_url)) }, enabled = !state.busy)
                    OutlinedTextField(draft.notes, { patch(draft.copy(notes = it)) }, label = { Text(stringResource(Res.string.providers_notes)) }, enabled = !state.busy)
                    draft.fields.forEachIndexed { i, field ->
                        OutlinedTextField(field.value, { text -> patch(draft.copy(fields = draft.fields.toMutableList().also { it[i] = field.copy(value = text) })) },
                            label = { Text(field.title) }, enabled = !state.busy,
                            visualTransformation = if (field.protected) PasswordVisualTransformation() else VisualTransformation.None)
                    }
                    row.attachments.forEach { Text(it.name, style = MaterialTheme.typography.bodySmall) }
                } }
            }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text(stringResource(Res.string.desktop_discard_title)) },
        dismissButton = { TextButton({ discard = false }) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = { TextButton(state::closeLoginProject) { Text(stringResource(Res.string.mdbx_pc_token_discard_action)) } })
}
