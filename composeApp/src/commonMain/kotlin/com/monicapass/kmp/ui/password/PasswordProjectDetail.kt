package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.AdaptiveModalPanel

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.delay
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordProjectCredentialDetail(
    group: ProjectCredentialGroup.Group, separateUsernameAccountEnabled: Boolean,
    separatedUsername: String,
) {
    PasswordDetailSurface(group.label.ifBlank { stringResource(Res.string.migration_project_credential) }) {
        if (group.username.isNotBlank()) PasswordDetailField(
            stringResource(if (separateUsernameAccountEnabled) Res.string.account_name else Res.string.username), group.username,
        )
        if (separateUsernameAccountEnabled && separatedUsername.isNotBlank()) {
            PasswordDetailField(stringResource(Res.string.username), separatedUsername)
        }
        group.passwords.forEachIndexed { index, password ->
            PasswordDetailField(
                if (group.passwords.size == 1) stringResource(Res.string.password)
                else stringResource(Res.string.migration_project_credential_password_number, index + 1),
                password.value, protected = true,
            )
        }
        if (group.otp.isNotBlank()) PasswordOtpDetail(group.otp)
        if (group.note.isNotBlank()) PasswordDetailField(stringResource(Res.string.notes), group.note)
    }
}

@Composable
internal fun PasswordUnreadableProjectCredentials(rows: List<VaultEntry>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.migration_project_credential_unreadable), color = MaterialTheme.colorScheme.error)
        rows.forEach { original ->
            PasswordDetailSurface(original.title) {
                PasswordDetailField(stringResource(Res.string.username), original.username)
                PasswordDetailField(stringResource(Res.string.password), original.password, protected = true)
                if (original.authenticatorKey.isNotBlank()) PasswordDetailField(
                    stringResource(Res.string.authenticator_key_optional), original.authenticatorKey, protected = true,
                )
            }
        }
    }
}

@Composable
internal fun PasswordOtpDetail(secret: String) {
    var seconds by remember(secret) { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    val data = remember(secret) {
        runCatching {
            if (secret.startsWith("otpauth://", ignoreCase = true)) {
                (parseQrImport(secret, { "detail-otp" }, 0) as QrImportPreview.Authenticator).item.authenticator
            } else VaultAuthenticatorData(secret = secret)
        }.getOrNull()
    }
    LaunchedEffect(secret) {
        while (true) { seconds = System.currentTimeMillis() / 1_000; delay(1_000) }
    }
    val result = data?.let { runCatching { generateVaultOtp(it, seconds) }.getOrNull() }.orEmpty()
    if (result.isBlank()) Text(stringResource(Res.string.migration_password_invalid_otp), color = MaterialTheme.colorScheme.error)
    else {
        PasswordDetailField(stringResource(Res.string.authenticator), result)
        if (data != null && data.otpType != VaultOtpType.HOTP) {
            val remaining = vaultOtpRemainingSeconds(data, seconds)
            LinearProgressIndicator(
                progress = { remaining.toFloat() / data.period.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
        }
    }
}

@Composable
internal fun PasswordWebsiteSection(websites: List<String>) {
    val uriHandler = LocalUriHandler.current
    PasswordDetailSurface(stringResource(Res.string.website_url)) {
        websites.forEach { website ->
            val uri = normalizedPasswordWebsite(website)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { PasswordDetailField(stringResource(Res.string.website_url), website) }
                if (uri != null) IconButton(onClick = { runCatching { uriHandler.openUri(uri) } }) {
                    Icon(MonicaIcons.Navigation.forward, stringResource(Res.string.open_link))
                }
            }
        }
    }
}

internal fun normalizedPasswordWebsite(value: String): String? {
    val input = value.trim()
    if (input.isBlank() || input.any { it.isWhitespace() || it.code < 0x20 }) return null
    if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(input) && "://" !in input) return null
    val uri = if ("://" in input) input else "https://$input"
    if (!uri.startsWith("https://", true) && !uri.startsWith("http://", true)) return null
    val authority = uri.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isBlank() || '@' in authority || '\\' in authority) return null
    return uri
}

@Composable
internal fun PasswordRelationshipsSection(entry: VaultEntry, relatedEntries: List<VaultEntry>, onOpen: (String) -> Unit) {
    PasswordDetailSurface(stringResource(Res.string.section_app_association)) {
        entry.linkedApps.forEach { app -> PasswordDetailField(app.appName.ifBlank { app.packageName }, app.packageName) }
        entry.ssoRefEntryId?.let { id ->
            val related = relatedEntries.firstOrNull { it.id == id && !it.isDeleted }
            if (related != null) TextButton(onClick = { onOpen(id) }) {
                Icon(MonicaIcons.Action.link, null)
                Text(related.title, Modifier.padding(start = 8.dp))
            } else Text(stringResource(Res.string.migration_content_block_preserved), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordBoundNoteSection(
    noteId: String?, availableNotes: List<VaultSecureItem>, onOpen: ((String) -> Unit)?, onBind: (String?) -> Unit,
    canBind: Boolean = true,
) {
    var pickerOpen by remember { mutableStateOf(false) }
    val notes = availableNotes.filter { it.itemType == VaultSecureItemType.NOTE && !it.isDeleted }
    val note = notes.firstOrNull { it.id == noteId }
    if (com.monicapass.kmp.ui.desktop.isDesktopUi && noteId == null) {
        TextButton(onClick = { pickerOpen = true }, enabled = canBind) {
            Icon(MonicaIcons.Action.link, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.bind_note))
        }
    } else PasswordDetailSurface(stringResource(Res.string.migration_password_bind_note)) {
        if (note != null) {
            Text(note.title, style = MaterialTheme.typography.titleSmall)
            Text(note.note?.content.orEmpty().take(600), style = MaterialTheme.typography.bodyMedium)
            if (onOpen != null) TextButton(onClick = { onOpen(note.id) }) { Text(stringResource(Res.string.open_bound_note)) }
        } else Text(stringResource(if (noteId != null) Res.string.bound_note_missing_message else Res.string.migration_password_no_linked_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row {
            TextButton(onClick = { pickerOpen = true }, enabled = canBind) { Text(stringResource(Res.string.bind_note)) }
            if (noteId != null) TextButton(onClick = { onBind(null) }, enabled = canBind) { Text(stringResource(Res.string.migration_password_unlink)) }
        }
    }
    if (pickerOpen) AdaptiveModalPanel(onDismissRequest = { pickerOpen = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.migration_password_bind_note), style = MaterialTheme.typography.titleLarge)
            notes.forEach { available -> ListItem(
                headlineContent = { Text(available.title) },
                supportingContent = { Text(available.note?.content.orEmpty().take(100), maxLines = 2) },
                trailingContent = { if (available.id == noteId) Icon(MonicaIcons.Action.check, null) },
                modifier = Modifier.rowAction { onBind(available.id); pickerOpen = false },
            ) }
            if (notes.isEmpty()) Text(stringResource(Res.string.no_results))
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PasswordContentBlockDetailBody(stored: PasswordContentBlocks.Stored, entry: VaultEntry) {
    val block = stored.block
    if (block == null) {
        PasswordDetailSurface(stringResource(Res.string.migration_content_block_unavailable)) {
            Text(stringResource(Res.string.migration_content_block_preserved), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    PasswordDetailSurface(block.title.ifBlank { passwordContentKindLabel(block.kind) }) {
        PasswordContentBlocks.editableKeys(block.kind).forEach { key ->
            block.value(key).takeIf(String::isNotEmpty)?.let { value ->
                PasswordDetailField(passwordContentFieldLabel(key), value, protected = key in secretContentKeys)
                if (key.contains("Key")) PasswordContentExportAction(key, value)
            }
        }
        if (block.kind == PasswordContentBlocks.Kind.QR_CODE) {
            val payload = remember(block, entry) {
                runCatching { PasswordQrTemplate.resolve(block, PasswordQrTemplate.values(entry, entry.password,
                    editablePasswordCustomFields(entry.customFields).map { it.title to it.value })) }.getOrNull()
            }
            var revealed by remember(block, entry.id) { mutableStateOf(false) }
            TextButton(onClick = { revealed = !revealed }, enabled = payload != null) {
                Text(stringResource(if (revealed) Res.string.hide else Res.string.show))
            }
            if (revealed && payload != null) {
                val bitmap = remember(payload) { runCatching { decodeImageBitmap(renderQrCodePng(payload)) }.getOrNull() }
                if (bitmap != null) Image(bitmap, stringResource(Res.string.migration_content_block_qr), Modifier.fillMaxWidth().heightIn(max = 280.dp))
                else Text(stringResource(Res.string.migration_content_block_qr_error), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

internal val secretContentKeys = setOf("key", "token", "privateKeyOpenSsh", "privateKey", "content")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordContentBlockDetail(stored: PasswordContentBlocks.Stored, entry: VaultEntry) {
    var open by remember(stored.token, entry.id) { mutableStateOf(false) }
    val block = stored.block
    Card(onClick = { open = true }, modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        ListItem(
            headlineContent = { Text(block?.title?.ifBlank { passwordContentKindLabel(block.kind) }
                ?: stringResource(Res.string.migration_content_block_unavailable)) },
            supportingContent = { Text(if (block != null) passwordContentKindLabel(block.kind) else stringResource(Res.string.migration_content_block_preserved)) },
            leadingContent = { Icon(if (block?.kind == PasswordContentBlocks.Kind.QR_CODE) MonicaIcons.Action.scan else MonicaIcons.Field.key, null) },
            trailingContent = { Icon(MonicaIcons.Navigation.forward, null) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        )
    }
    if (open) AdaptiveModalPanel(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(12.dp).padding(bottom = 24.dp)) {
            PasswordContentBlockDetailBody(stored, entry)
        }
    }
}

@Composable
internal fun passwordContentKindLabel(kind: PasswordContentBlocks.Kind): String = stringResource(when (kind) {
    PasswordContentBlocks.Kind.API_KEY -> Res.string.migration_content_block_api_key
    PasswordContentBlocks.Kind.API_TOKEN -> Res.string.migration_content_block_api_token
    PasswordContentBlocks.Kind.SSH_KEY -> Res.string.migration_content_block_ssh
    PasswordContentBlocks.Kind.GPG_KEY -> Res.string.migration_content_block_gpg
    PasswordContentBlocks.Kind.QR_CODE -> Res.string.migration_content_block_qr
})

@Composable
internal fun passwordContentFieldLabel(key: String): String = when (key) {
    "key" -> stringResource(Res.string.migration_content_block_key)
    "token" -> stringResource(Res.string.migration_content_block_token)
    "provider" -> stringResource(Res.string.migration_content_block_provider)
    "url", "api_base" -> stringResource(Res.string.migration_content_block_url)
    "publicKey", "publicKeyOpenSsh" -> stringResource(Res.string.migration_content_block_public)
    "privateKey", "privateKeyOpenSsh" -> stringResource(Res.string.migration_content_block_private)
    "fingerprint", "fingerprintSha256" -> stringResource(Res.string.migration_content_block_fingerprint)
    "userId", "comment" -> stringResource(Res.string.migration_content_block_identity)
    "algorithm" -> stringResource(Res.string.migration_content_block_algorithm)
    "keySize" -> stringResource(Res.string.migration_content_block_key_size)
    "format" -> stringResource(Res.string.migration_content_block_format)
    "content" -> stringResource(Res.string.migration_content_block_content)
    "notes" -> stringResource(Res.string.notes)
    else -> key
}
