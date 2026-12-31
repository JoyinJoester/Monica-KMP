package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.ui.secondary.*
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MdbxApiTokenDetail(detail: MdbxDetail, state: MdbxWorkspaceState, app: VaultAppState?) {
    val fields = remember(detail) { MdbxApiTokenPayload.decode(detail.payload) }
    val metadata = detail.tokenMetadata?.payload ?: MdbxApiTokenMetadata.empty()
    val provider = MdbxApiTokenPayload.text(fields, "provider")
    val apiBase = MdbxApiTokenPayload.text(fields, "api_base")
    val tokenValue = MdbxApiTokenPayload.text(fields, "token")
    val notesValue = MdbxApiTokenMetadata.notes(metadata, MdbxApiTokenPayload.text(fields, "note"))
    val canImportKey = { state.unlocked && !detail.item.deleted && !state.trash && state.detail === detail }
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)

    NativeDetailSectionCard(
        title = stringResource(Res.string.migration_content_block_api_token),
        icon = MonicaIcons.Action.code,
        headerTrailing = if (detail.tokenMetadata?.favorite == true) {
            {
                Icon(
                    MonicaIcons.Action.favorite,
                    contentDescription = stringResource(Res.string.favorite),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        } else null,
    ) {
        if (provider.isNotBlank()) {
            NativeDetailFieldRow(
                label = stringResource(Res.string.migration_content_block_provider),
                value = provider,
                masked = false,
            )
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
        }
        if (apiBase.isNotBlank()) {
            NativeDetailFieldRow(
                label = stringResource(Res.string.mdbx_pc_token_endpoint),
                value = apiBase,
                masked = false,
            )
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
        }
        TokenDetailValue(
            label = stringResource(Res.string.migration_content_block_token),
            value = tokenValue,
            protected = true,
            tag = "mdbx-token-detail-secret",
        )
        key(detail) {
            ApiKeyImportActions(provider.ifBlank { detail.item.title }, apiBase, tokenValue, canImportKey)
        }
        if (notesValue.isNotBlank()) {
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
            NativeDetailFieldRow(
                label = stringResource(Res.string.providers_notes),
                value = notesValue,
                masked = false,
            )
        }
    }

    val customEntries = MdbxApiTokenMetadata.fields(metadata).mapIndexedNotNull { index, item ->
        val field = item.jsonObject
        val title = field.getValue("title").jsonPrimitive.content
        if (MdbxTokenContent.managed(title)) null else index to field
    }
    if (customEntries.isNotEmpty()) {
        NativeDetailSectionCard(
            title = stringResource(Res.string.mdbx_pc_token_fields),
            icon = MonicaIcons.Action.list,
        ) {
            customEntries.forEachIndexed { pos, (index, field) ->
                if (pos > 0) HorizontalDivider(thickness = 1.dp, color = dividerColor)
                key((field["id"] as? JsonPrimitive)?.longOrNull ?: -(index + 1L)) {
                    TokenDetailValue(
                        label = field["title"]!!.jsonPrimitive.content,
                        value = field["value"]!!.jsonPrimitive.content,
                        protected = field["protected"]?.jsonPrimitive?.booleanOrNull == true,
                        tag = "mdbx-token-detail-field-$index",
                    )
                }
            }
        }
    }

    val contentFields = remember(metadata) { MdbxTokenContent.fields(metadata) }
    val display = remember(detail) { VaultEntry(detail.item.id, detail.item.title, "", "", customFields = contentFields) }
    PasswordContentBlocks.read(contentFields).forEach { PasswordContentBlockDetail(it, display, canImportKey) }
    var wallet by remember(detail) { mutableStateOf<EmbeddedWalletContent.Snapshot?>(null) }
    contentFields.filter { EmbeddedWalletContent.isMetadata(it.title) }.forEach { field ->
        val kind = EmbeddedWalletContent.Kind.entries.firstOrNull { EmbeddedWalletContent.fieldName(it) == field.title }
        val read = kind?.let { readPasswordWallet(contentFields, it) } ?: EmbeddedWalletContent.ReadResult.Unavailable(field.value)
        val snapshot = (read as? EmbeddedWalletContent.ReadResult.Available)?.snapshot
        Card(
            onClick = { wallet = snapshot },
            enabled = snapshot != null && app != null,
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth().testTag("mdbx-content-detail-${field.id}"),
        ) {
            ListItem(
                headlineContent = { Text(snapshot?.title ?: stringResource(Res.string.migration_content_block_unavailable)) },
                supportingContent = { Text(if (snapshot != null) embeddedWalletLabel(snapshot.kind) else stringResource(Res.string.migration_content_block_preserved)) },
                trailingContent = { Icon(MonicaIcons.Navigation.forward, null) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            )
        }
    }
    wallet?.let { snapshot ->
        val projection = remember(snapshot, detail) { runCatching { EmbeddedWalletDraftAdapter(snapshot, detail.attachments.map(MdbxTokenContent::attachment)) } }
        FullScreenDialog(onDismissRequest = { wallet = null }) {
            val projected = projection.getOrNull()?.initial
            if (projected == null) Text(stringResource(Res.string.migration_content_block_preserved))
            else {
                val byId = snapshot.assets.associateBy { asset -> detail.attachments.single { it.name == asset.name }.id }
                val item = projected.copy(attachments = projected.attachments.map { file -> file.copy(fileName = byId.getValue(file.id).displayName) })
                val read: suspend (String) -> ByteArray? = { id -> detail.attachments.singleOrNull { it.id == id }?.let { state.readAttachment(detail, it) } }
                val current = { state.unlocked && state.detail === detail }
                if (snapshot.kind == EmbeddedWalletContent.Kind.NOTE) NoteDetailContent(item, state.unlocked, read, null,
                    onBack = { wallet = null }, attachmentOwnerId = detail.item.id, attachmentOwnerKey = detail,
                    inlineImageAttachmentIds = byId.filterValues { it.role == EmbeddedWalletContent.AssetRole.INLINE_IMAGE }.keys,
                    fileAttachments = item.attachments.filter { byId[it.id]?.role == EmbeddedWalletContent.AssetRole.ATTACHMENT },
                    attachmentIsCurrent = current)
                else MigratedWalletDetail(item, requireNotNull(app), embeddedAccess = WalletEmbeddedDetailAccess(detail.item.id,
                    read, {}, item.attachments.filter { byId[it.id]?.role == EmbeddedWalletContent.AssetRole.ATTACHMENT },
                    { wallet = null }, isCurrent = current, ownerKey = detail))
            }
        }
    }
}

@Composable
private fun TokenDetailValue(label: String, value: String, protected: Boolean, tag: String) {
    var visible by remember(value) { mutableStateOf(!protected) }
    val tagModifier = Modifier.testTag(tag)
    val revealAction = if (protected) {
        NativeFieldAction(
            icon = if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
            contentDescription = stringResource(if (visible) Res.string.hide_password else Res.string.show_password),
            onClick = { visible = !visible },
            active = visible,
            modifier = Modifier.testTag("$tag-toggle"),
        )
    } else null
    NativeDetailFieldRow(
        label = label,
        value = value,
        masked = !visible,
        maskText = "••••••••",
        valueModifier = tagModifier,
        maskedModifier = tagModifier,
        actions = listOfNotNull(revealAction),
    )
}
