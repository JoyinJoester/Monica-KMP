package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.FormFieldGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxLoginProjectEditor(state: MdbxWorkspaceState, review: MdbxWorkspaceState.LoginProject, inMonica: Boolean = false) {
    val original = remember(review) { review.rows.map(MdbxLoginPayload::decode) }
    val groups = remember(review) { review.rows.map { MdbxLoginPayload.credentialMetadata(it)?.get("groupId")?.jsonPrimitive?.content ?: it.item.id } }
    var edited by remember(review) { mutableStateOf(original) }
    var discard by remember(review) { mutableStateOf(false) }
    if (inMonica) com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges("monica-mdbx-project", edited != original)
    fun leave() { if (!state.busy) { if (edited == original) state.closeLoginProject() else discard = true } }
    PlatformBackHandler(!discard, ::leave)
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            NativeWorkspaceHeaderBar(
                title = review.selected.item.title,
                badge = "MDBX",
                icon = MonicaIcons.Field.key,
                navigationIcon = {
                    DesktopTooltip(stringResource(Res.string.back)) {
                        IconButton(::leave, enabled = !state.busy) {
                            Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = colors.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                    Box(Modifier.fillMaxWidth().padding(horizontal = if (isDesktopUi) 24.dp else 12.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                        Row(
                            modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        ) {
                            if (isDesktopUi) {
                                TextButton(onClick = ::leave, enabled = !state.busy) {
                                    Text(stringResource(Res.string.providers_cancel))
                                }
                            }
                            Button(
                                onClick = { state.saveProject(review, edited) },
                                enabled = !state.busy && edited.all { it.title.isNotBlank() && it.title.length <= 512 },
                                shapes = ButtonDefaults.shapes(),
                                modifier = (if (isDesktopUi) Modifier.heightIn(min = 44.dp) else Modifier.fillMaxWidth().heightIn(min = 52.dp))
                                    .testTag("mdbx-project-save"),
                            ) {
                                Icon(MonicaIcons.Action.save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.providers_save))
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = 780.dp).fillMaxSize().padding(end = if (isDesktopUi) 10.dp else 0.dp),
                contentPadding = PaddingValues(horizontal = if (isDesktopUi) 24.dp else 12.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item { state.problem?.let { MdbxError(it) } }
                itemsIndexed(review.rows, key = { _, row -> row.item.id }) { index, row ->
                    val draft = edited[index]
                    var reveal by remember { mutableStateOf(false) }
                    fun patch(next: MdbxLoginDraft) { edited = edited.toMutableList().also { it[index] = next } }
                    NativeDetailSectionCard(title = draft.title.ifBlank { stringResource(Res.string.providers_type_login) }, icon = MonicaIcons.Field.key) {
                        FormFieldGroup({
                            ExpressiveFormField(draft.title, { patch(draft.copy(title = it)) }, label = { Text(stringResource(Res.string.providers_name)) }, isError = draft.title.isBlank() || draft.title.length > 512, enabled = !state.busy, shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.fillMaxWidth())
                        }, {
                            ExpressiveFormField(
                                draft.username,
                                { username -> edited = edited.mapIndexed { rowIndex, value -> if (groups[index] == groups[rowIndex]) value.copy(username = username) else value } },
                                label = { Text(stringResource(Res.string.providers_account)) }, enabled = !state.busy, shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.fillMaxWidth(),
                            )
                        }, {
                            ExpressiveFormField(
                                draft.password, { patch(draft.copy(password = it)) },
                                label = { Text(stringResource(Res.string.providers_password)) },
                                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                                enabled = !state.busy, shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.fillMaxWidth(),
                                trailingIcon = {
                                    IconButton({ reveal = !reveal }, enabled = !state.busy) {
                                        Icon(if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                            stringResource(if (reveal) Res.string.hide_password else Res.string.show_password))
                                    }
                                },
                            )
                        }, {
                            ExpressiveFormField(draft.website, { patch(draft.copy(website = it)) }, label = { Text(stringResource(Res.string.providers_url)) }, enabled = !state.busy, shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.fillMaxWidth())
                        }, {
                            ExpressiveFormField(draft.notes, { patch(draft.copy(notes = it)) }, label = { Text(stringResource(Res.string.providers_notes)) }, enabled = !state.busy, shape = RoundedCornerShape(16.dp), minLines = 2, modifier = Modifier.fillMaxWidth())
                        })
                        draft.fields.forEachIndexed { i, field ->
                            ExpressiveFormField(
                                field.value, { text -> patch(draft.copy(fields = draft.fields.toMutableList().also { it[i] = field.copy(value = text) })) },
                                label = { Text(field.title) }, enabled = !state.busy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                                visualTransformation = if (field.protected) PasswordVisualTransformation() else VisualTransformation.None,
                            )
                        }
                        if (row.attachments.isNotEmpty()) {
                            row.attachments.forEach { NativeBadgePill(label = it.name, icon = MonicaIcons.Field.document) }
                        }
                    }
                }
            }
            if (isDesktopUi) {
                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.desktop_discard_title)) },
            dismissButton = { TextButton({ discard = false }) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = state::closeLoginProject,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) { Text(stringResource(Res.string.mdbx_pc_token_discard_action)) }
            },
        )
    }
}
