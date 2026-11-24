package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.ui.platform.FullScreenDialog
import androidx.compose.foundation.shape.RoundedCornerShape

@Composable
internal fun MdbxApiTokenDetail(detail: MdbxDetail, state: MdbxWorkspaceState, app: VaultAppState?) {
    val fields = remember(detail) { MdbxApiTokenPayload.decode(detail.payload) }
    val metadata = detail.tokenMetadata?.payload ?: MdbxApiTokenMetadata.empty()
    val provider = MdbxApiTokenPayload.text(fields, "provider")
    Text(provider, style = MaterialTheme.typography.titleMedium)
    Text(MdbxApiTokenPayload.text(fields, "api_base"), style = MaterialTheme.typography.bodyMedium)
    TokenDetailValue(MdbxApiTokenPayload.text(fields, "token"), true, "mdbx-token-detail-secret")
    Text(MdbxApiTokenMetadata.notes(metadata, MdbxApiTokenPayload.text(fields, "note")))
    if (detail.tokenMetadata?.favorite == true) Icon(MonicaIcons.Action.favorite, null, Modifier.size(20.dp))
    MdbxApiTokenMetadata.fields(metadata).forEachIndexed { index, item ->
        val field = item.jsonObject
        if (MdbxTokenContent.managed(field.getValue("title").jsonPrimitive.content)) return@forEachIndexed
        key((field["id"] as? JsonPrimitive)?.longOrNull ?: -(index + 1L)) {
            Text(field["title"]!!.jsonPrimitive.content, style = MaterialTheme.typography.labelMedium)
            TokenDetailValue(field["value"]!!.jsonPrimitive.content, field["protected"]?.jsonPrimitive?.booleanOrNull == true,
                "mdbx-token-detail-field-$index")
        }
    }
    val contentFields = remember(metadata) { MdbxTokenContent.fields(metadata) }
    val display = remember(detail) { VaultEntry(detail.item.id, detail.item.title, "", "", customFields = contentFields) }
    PasswordContentBlocks.read(contentFields).forEach { PasswordContentBlockDetail(it, display) }
    var wallet by remember(detail) { mutableStateOf<EmbeddedWalletContent.Snapshot?>(null) }
    contentFields.filter { EmbeddedWalletContent.isMetadata(it.title) }.forEach { field ->
        val kind = EmbeddedWalletContent.Kind.entries.firstOrNull { EmbeddedWalletContent.fieldName(it) == field.title }
        val read = kind?.let { readPasswordWallet(contentFields, it) } ?: EmbeddedWalletContent.ReadResult.Unavailable(field.value)
        val snapshot = (read as? EmbeddedWalletContent.ReadResult.Available)?.snapshot
        Card(onClick = { wallet = snapshot }, enabled = snapshot != null && app != null, shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().testTag("mdbx-content-detail-${field.id}")) {
            ListItem(headlineContent = { Text(snapshot?.title ?: stringResource(Res.string.migration_content_block_unavailable)) },
                supportingContent = { Text(if (snapshot != null) embeddedWalletLabel(snapshot.kind) else stringResource(Res.string.migration_content_block_preserved)) })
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
private fun TokenDetailValue(value: String, protected: Boolean, tag: String) {
    var visible by remember(value) { mutableStateOf(!protected) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (visible) value else "••••••••", Modifier.weight(1f).testTag(tag))
        if (protected) IconButton(onClick = { visible = !visible }, modifier = Modifier.testTag("$tag-toggle")) {
            Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                stringResource(if (visible) Res.string.hide_password else Res.string.show_password))
        }
    }
}
