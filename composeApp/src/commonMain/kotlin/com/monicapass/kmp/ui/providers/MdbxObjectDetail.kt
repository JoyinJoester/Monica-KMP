package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.desktop.DesktopTooltip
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

internal fun mdbxTypeIcon(type: String): ImageVector = when (type) {
    "login" -> MonicaIcons.Field.key
    "note" -> MonicaIcons.Navigation.notes
    "totp" -> MonicaIcons.Navigation.authenticator
    "card", "payment-account" -> MonicaIcons.Navigation.wallet
    "document-ref", "billing-address" -> MonicaIcons.Field.identityDocument
    "api-token" -> MonicaIcons.Action.code
    "passkey" -> MonicaIcons.Navigation.passkey
    "steam-mafile" -> MonicaIcons.Navigation.steam
    else -> MonicaIcons.Navigation.passwords
}

@Composable
internal fun MdbxLoginDetail(state: MdbxWorkspaceState, detail: MdbxDetail, draft: MdbxLoginDraft) {
    val clipboard = LocalSensitiveClipboard.current
    var copied by remember(detail) { mutableStateOf<Boolean?>(null) }
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)

    NativeDetailSectionCard(
        title = stringResource(Res.string.providers_type_login),
        icon = MonicaIcons.Field.key,
    ) {
        for (secret in listOf(false, true)) {
            if (secret) HorizontalDivider(thickness = 1.dp, color = dividerColor)
            val value = if (secret) draft.password else draft.username
            val tag = if (secret) "password" else "account"
            var visible by remember(detail) { mutableStateOf(false) }
            NativeDetailFieldRow(
                label = stringResource(if (secret) Res.string.providers_password else Res.string.providers_account),
                value = value,
                masked = secret && !visible,
                maskText = "••••••••",
                actions = {
                    if (secret) {
                        val revealLabel = stringResource(if (visible) Res.string.hide_password else Res.string.show_password)
                        DesktopTooltip(revealLabel) {
                            IconButton(onClick = { visible = !visible }, modifier = Modifier.testTag("mdbx-detail-reveal")) {
                                Icon(
                                    if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                    revealLabel,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    val copyLabel = stringResource(if (secret) Res.string.copy_password else Res.string.copy_username)
                    DesktopTooltip(copyLabel) {
                        IconButton(
                            onClick = { state.copyLoginField(detail, secret, clipboard) { copied = secret } },
                            enabled = !state.busy && value.isNotEmpty(),
                            modifier = Modifier.testTag("mdbx-detail-copy-$tag"),
                        ) {
                            Icon(MonicaIcons.Action.copy, copyLabel, modifier = Modifier.size(20.dp))
                        }
                    }
                },
            )
        }
        if (draft.website.isNotEmpty()) {
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
            NativeDetailFieldRow(
                label = stringResource(Res.string.providers_url),
                value = draft.website,
                masked = false,
            )
        }
    }

    copied?.let {
        NativeStatusBanner(
            text = stringResource(if (it) Res.string.password_copied else Res.string.username_copied),
            tone = NativeBannerTone.POSITIVE,
            icon = MonicaIcons.Action.check,
        )
    }
    state.problem?.let { MdbxError(it) }

    if (draft.fields.isNotEmpty()) {
        NativeDetailSectionCard(
            title = stringResource(Res.string.mdbx_pc_token_fields),
            icon = MonicaIcons.Action.list,
        ) {
            draft.fields.forEachIndexed { idx, field ->
                if (idx > 0) HorizontalDivider(thickness = 1.dp, color = dividerColor)
                key(field.index) {
                    var visible by remember { mutableStateOf(false) }
                    NativeDetailFieldRow(
                        label = field.title,
                        value = field.value,
                        masked = field.protected && !visible,
                        maskText = "••••••••",
                        actions = {
                            if (field.protected) {
                                val revealLabel = stringResource(if (visible) Res.string.hide_password else Res.string.show_password)
                                DesktopTooltip(revealLabel) {
                                    IconButton(onClick = { visible = !visible }) {
                                        Icon(
                                            if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                            revealLabel,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    if (draft.notes.isNotEmpty()) {
        NativeDetailSectionCard(
            title = stringResource(Res.string.providers_notes),
            icon = MonicaIcons.Field.notes,
        ) {
            NativeDetailFieldRow(
                label = stringResource(Res.string.providers_notes),
                value = draft.notes,
                masked = false,
            )
        }
    }
}

@Composable
internal fun MdbxStructuredDetail(data: MdbxSecureFields.Draft) {
    val nonEmpty = data.fields.filter { data.values[it.key].orEmpty().isNotEmpty() }
    if (nonEmpty.isEmpty()) return
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)
    NativeDetailSectionCard {
        nonEmpty.forEachIndexed { idx, field ->
            if (idx > 0) HorizontalDivider(thickness = 1.dp, color = dividerColor)
            val value = data.values[field.key].orEmpty()
            key(field.key) {
                var visible by remember { mutableStateOf(false) }
                NativeDetailFieldRow(
                    label = stringResource(field.label),
                    value = value,
                    masked = field.secret && !visible,
                    maskText = "••••••••",
                    actions = {
                        if (field.secret) {
                            val revealLabel = stringResource(if (visible) Res.string.hide_password else Res.string.show_password)
                            DesktopTooltip(revealLabel) {
                                IconButton(onClick = { visible = !visible }) {
                                    Icon(
                                        if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                        revealLabel,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}
