package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val mdbxTypeLabels = mapOf(
    "login" to Res.string.providers_type_login, "note" to Res.string.providers_type_note,
    "totp" to Res.string.item_type_authenticator, "card" to Res.string.item_type_bank_card,
    "document-ref" to Res.string.item_type_document, "billing-address" to Res.string.billing_address,
    "payment-account" to Res.string.kmp_ui_payment_account, "api-token" to Res.string.migration_content_block_api_token,
    "passkey" to Res.string.nav_passkey, "steam-mafile" to Res.string.nav_steam,
)

@Composable
internal fun mdbxTypeLabel(type: String): String = mdbxTypeLabels[type]?.let { stringResource(it) } ?: type

@Composable
internal fun MdbxLoginDetail(state: MdbxWorkspaceState, detail: MdbxDetail, draft: MdbxLoginDraft) {
    val clipboard = LocalSensitiveClipboard.current
    var copied by remember(detail) { mutableStateOf<Boolean?>(null) }
    for (secret in listOf(false, true)) {
        val value = if (secret) draft.password else draft.username
        val tag = if (secret) "password" else "account"
        Text(stringResource(if (secret) Res.string.providers_password else Res.string.providers_account), style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            var visible by remember(detail) { mutableStateOf(false) }
            Text(if (secret && !visible) "••••••••" else value, Modifier.weight(1f))
            if (secret) IconButton(onClick = { visible = !visible }, modifier = Modifier.testTag("mdbx-detail-reveal")) {
                Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                    stringResource(if (visible) Res.string.hide_password else Res.string.show_password))
            }
            IconButton(onClick = { state.copyLoginField(detail, secret, clipboard) { copied = secret } },
                enabled = !state.busy && value.isNotEmpty(), modifier = Modifier.testTag("mdbx-detail-copy-$tag")) {
                Icon(MonicaIcons.Action.copy, stringResource(if (secret) Res.string.copy_password else Res.string.copy_username))
            }
        }
    }
    copied?.let { Text(stringResource(if (it) Res.string.password_copied else Res.string.username_copied)) }
    state.problem?.let { MdbxError(it) }
    if (draft.website.isNotEmpty()) { Text(stringResource(Res.string.providers_url), style = MaterialTheme.typography.labelMedium); Text(draft.website) }
    for (field in draft.fields) key(field.index) {
        var visible by remember { mutableStateOf(false) }
        Text(field.title, style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (field.protected && !visible) "••••••••" else field.value, Modifier.weight(1f))
            if (field.protected) IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                    stringResource(if (visible) Res.string.hide_password else Res.string.show_password))
            }
        }
    }
    if (draft.notes.isNotEmpty()) { Text(stringResource(Res.string.providers_notes), style = MaterialTheme.typography.labelMedium); Text(draft.notes) }
}

@Composable
internal fun MdbxStructuredDetail(data: MdbxSecureFields.Draft) {
    for (field in data.fields) {
        val value = data.values[field.key].orEmpty()
        if (value.isEmpty()) continue
        key(field.key) {
            var visible by remember { mutableStateOf(false) }
            Text(stringResource(field.label), style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (field.secret && !visible) "••••••••" else value, Modifier.weight(1f))
                if (field.secret) IconButton(onClick = { visible = !visible }) {
                    Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                        stringResource(if (visible) Res.string.hide_password else Res.string.show_password))
                }
            }
        }
    }
}
