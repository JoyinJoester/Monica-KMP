package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.SensitiveSelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import com.monicapass.kmp.ui.components.CredentialTile
import com.monicapass.kmp.ui.components.CredentialHeading
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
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
    val desktop = isDesktopUi
    key(detail) {
        NativeDetailSectionCard {
            val title = stringResource(Res.string.migration_content_block_api_token)
            val favorite: @Composable () -> Unit = {
                if (detail.tokenMetadata?.favorite == true) Icon(MonicaIcons.Action.favorite,
                    stringResource(Res.string.favorite), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
            if (desktop) CredentialHeading(title, MonicaIcons.Action.code, favorite)
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(title); favorite() }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (provider.isNotBlank()) TokenDetailValue(stringResource(Res.string.migration_content_block_provider),
                    provider, "mdbx-token-detail-provider", MonicaIcons.Settings.storage, first = true)
                if (apiBase.isNotBlank()) TokenDetailValue(stringResource(Res.string.mdbx_pc_token_endpoint),
                    apiBase, "mdbx-token-detail-endpoint", MonicaIcons.Action.link, first = provider.isBlank())
                TokenDetailValue(stringResource(Res.string.migration_content_block_token), tokenValue,
                    "mdbx-token-detail-secret", MonicaIcons.Field.key, protected = true,
                    first = provider.isBlank() && apiBase.isBlank(), last = notesValue.isBlank())
                if (notesValue.isNotBlank()) TokenDetailValue(stringResource(Res.string.providers_notes),
                    notesValue, "mdbx-token-detail-notes", MonicaIcons.Field.notes, last = true)
            }
            ApiKeyImportActions(provider.ifBlank { detail.item.title }, apiBase, tokenValue, canImportKey)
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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                customEntries.forEachIndexed { pos, (index, field) ->
                    key(detail.item.id, index) {
                        TokenDetailValue(
                            label = field.getValue("title").jsonPrimitive.content,
                            value = field.getValue("value").jsonPrimitive.content,
                            protected = field["protected"]?.jsonPrimitive?.booleanOrNull == true,
                            tag = "mdbx-token-detail-field-$index", icon = MonicaIcons.Field.document,
                            first = pos == 0, last = pos == customEntries.lastIndex,
                        )
                    }
                }
            }
        }
    }
    if (desktop && state.unlocked && state.detail === detail) TokenAdvancedDetails(detail)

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
private fun TokenAdvancedDetails(detail: MdbxDetail) {
    var expanded by remember(detail) { mutableStateOf(false) }
    NativeDetailSectionCard(modifier = Modifier.monicaContentSizeMotion()) {
        FilledTonalButton(onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth().testTag("mdbx-token-advanced")) {
            Icon(MonicaIcons.Settings.tune, null, Modifier.size(18.dp))
            Text(stringResource(Res.string.advanced_options), Modifier.weight(1f).padding(horizontal = 10.dp))
            Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
        }
        if (expanded) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TokenDetailValue(stringResource(Res.string.mdbx_pc_token_item_id), detail.item.id,
                "mdbx-token-item-id", MonicaIcons.Field.identityDocument, first = true)
            if (detail.item.folderId.isNotBlank()) TokenDetailValue(stringResource(Res.string.mdbx_pc_token_collection_id),
                detail.item.folderId, "mdbx-token-collection-id", MonicaIcons.Action.folder)
            TokenDetailValue(stringResource(Res.string.mdbx_pc_token_raw), detail.payload,
                "mdbx-token-raw", MonicaIcons.Action.code, protected = true, last = true)
        }
    }
}

@Composable
private fun TokenDetailValue(label: String, value: String, tag: String, icon: ImageVector,
    protected: Boolean = false, first: Boolean = false, last: Boolean = false) {
    val active = LocalAppResumed.current && LocalWindowInfo.current.isWindowFocused
    var revealed by remember(value, protected, active) { mutableStateOf(false) }
    val visible = !protected || revealed && active
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val actions = buildList {
        if (protected) add(NativeFieldAction(
            icon = if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
            contentDescription = stringResource(if (visible) Res.string.hide_password else Res.string.show_password),
            onClick = { revealed = !revealed }, active = visible,
            modifier = Modifier.testTag("$tag-toggle"),
        ))
        if (value.isNotEmpty()) add(NativeFieldAction(MonicaIcons.Action.copy, stringResource(Res.string.copy),
            onClick = { scope.launch { clipboard.copySensitive(value) } }, modifier = Modifier.testTag("$tag-copy")))
    }
    if (isDesktopUi) CredentialTile(first, last) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            NativeFieldActionGroup(actions)
        }
        if (visible) SensitiveSelectionContainer {
            Text(value.ifEmpty { "—" },
                Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()).testTag(tag),
                style = MaterialTheme.typography.titleMedium)
        } else Text("••••••••", Modifier.testTag(tag), style = MaterialTheme.typography.titleMedium)
    } else NativeDetailFieldRow(label, value, masked = !visible, actions = actions,
        valueModifier = Modifier.testTag(tag), maskedModifier = Modifier.testTag(tag))
}
