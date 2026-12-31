package com.monicapass.kmp.ui.password

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.vector.ImageVector
import com.monicapass.kmp.ui.AdaptiveModalPanel
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordProjectCredentialDetail(
    group: ProjectCredentialGroup.Group, separateUsernameAccountEnabled: Boolean,
    separatedUsername: String,
    timeOffsetSeconds: Int = 0,
    copyNextWhenExpiring: Boolean = false,
) {
    val title = group.label.ifBlank { stringResource(Res.string.migration_project_credential) }
    val fields: @Composable () -> Unit = {
        if (group.username.isNotBlank()) {
            CredentialRow(MonicaIcons.Field.account) {
                PasswordDetailField(
                    stringResource(if (separateUsernameAccountEnabled) Res.string.account_name else Res.string.username), group.username,
                )
            }
        }
        if (separateUsernameAccountEnabled && separatedUsername.isNotBlank()) {
            CredentialRow(MonicaIcons.Field.account) { PasswordDetailField(stringResource(Res.string.username), separatedUsername) }
        }
        group.passwords.forEachIndexed { index, password ->
            CredentialRow(MonicaIcons.Field.key) {
                PasswordDetailField(
                    if (group.passwords.size == 1) stringResource(Res.string.password)
                    else stringResource(Res.string.migration_project_credential_password_number, index + 1),
                    password.value, protected = true,
                )
            }
        }
        if (group.otp.isNotBlank()) CredentialRow(MonicaIcons.Navigation.authenticator) {
            PasswordOtpDetail(group.otp, timeOffsetSeconds, copyNextWhenExpiring)
        }
        if (group.note.isNotBlank()) CredentialRow(MonicaIcons.Field.notes) { PasswordDetailField(stringResource(Res.string.notes), group.note) }
    }
    if (isDesktopUi) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                fields()
            }
        }
    } else PasswordDetailSurface(title) { fields() }
}

@Composable
private fun CredentialRow(icon: ImageVector, content: @Composable () -> Unit) {
    if (!isDesktopUi) {
        content()
        return
    }
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(5.dp), color = colors.surfaceContainerLow) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            val showIcon = maxWidth >= 380.dp && LocalDensity.current.fontScale <= 1.25f
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (showIcon) {
                    Icon(icon, null, Modifier.padding(start = 6.dp).size(20.dp), tint = colors.primary)
                }
                Column(Modifier.weight(1f)) { content() }
            }
        }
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
internal fun PasswordOtpDetail(secret: String, timeOffsetSeconds: Int = 0, copyNextWhenExpiring: Boolean = false) {
    val seconds = com.monicapass.kmp.ui.secondary.rememberAuthenticatorClock().value / 1_000L + timeOffsetSeconds
    val data = remember(secret) { parsePasswordCardAuthenticator(secret.trim()) }
    val result = data?.let { runCatching { generateVaultOtp(it, seconds) }.getOrNull() }.orEmpty()
    if (data == null || result.isBlank()) Text(stringResource(Res.string.migration_password_invalid_otp), color = MaterialTheme.colorScheme.error)
    else {
        PasswordDetailField(stringResource(Res.string.authenticator), result, valueAtCopy = {
            vaultOtpCodeForCopy(data, System.currentTimeMillis() / 1_000L + timeOffsetSeconds, copyNextWhenExpiring)
        })
        if (data.otpType != VaultOtpType.HOTP) {
            val remaining = vaultOtpRemainingSeconds(data, seconds)
            val progress = remaining.toFloat() / vaultOtpPeriodSeconds(data)
            if (isDesktopUi) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.weight(1f).height(4.dp).clip(CircleShape),
                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    )
                    DesktopMetaPill("${remaining}s")
                }
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                )
            }
        }
    }
}

// Keep protected URL rules out of visible links and passkey availability hints alike.
internal fun passwordDetailUrls(entry: VaultEntry): PasswordUrlEditor =
    if (entry.customFields.any { it.title == PasswordUrlRules.FIELD && it.isProtected }) {
        PasswordUrlEditor(entry.allWebsites.map { UrlEditorRow(it) })
    } else PasswordUrlEditor.load(entry)

@Composable
internal fun PasswordWebsiteSection(entry: VaultEntry) {
    val editor = remember(entry) { passwordDetailUrls(entry) }
    val websites = editor.rows.filter { it.url.isNotBlank() }
    if (websites.isEmpty() && editor.readable) return
    val uriHandler = LocalUriHandler.current
    val desktop = isDesktopUi
    val dividerColor = desktopHairlineColor()
    val compact = desktop && editor.readable && websites.singleOrNull()?.mode == PasswordUrlRules.Mode.DEFAULT
    val title = stringResource(Res.string.website_url)
    val content: @Composable () -> Unit = {
        if (!editor.readable) Text(stringResource(Res.string.url_match_unreadable), color = MaterialTheme.colorScheme.error)
        websites.forEachIndexed { index, rule ->
            val website = rule.url
            if (desktop && index > 0) HorizontalDivider(color = dividerColor)
            val uri = if (rule.mode == PasswordUrlRules.Mode.REGEX) null else normalizedPasswordWebsite(website)
            val open = uri?.let {
                ActionStripItem(MonicaIcons.Navigation.forward, stringResource(Res.string.open_link),
                    onClick = { runCatching { uriHandler.openUri(it) } }, tint = MaterialTheme.colorScheme.primary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    PasswordDetailField(
                        label = if (compact) title else urlModeLabel(rule.mode),
                        value = website,
                        trailingAction = if (desktop) open else null,
                        showLabel = compact || websites.size > 1 || rule.mode != PasswordUrlRules.Mode.DEFAULT,
                    )
                }
                if (!desktop && open != null) {
                    DesktopTooltip(open.contentDescription) {
                        IconButton(onClick = open.onClick) {
                            Icon(open.icon, open.contentDescription)
                        }
                    }
                }
            }
        }
    }
    if (compact) {
        Box(Modifier.clip(RoundedCornerShape(24.dp))) { CredentialRow(MonicaIcons.Field.website, content) }
    } else PasswordDetailSurface(title) { content() }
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordBoundNoteSection(
    noteId: String?, availableNotes: List<VaultSecureItem>, onOpen: ((String) -> Unit)?, onBind: (String?) -> Unit,
    canBind: Boolean = true,
) {
    var pickerOpen by remember { mutableStateOf(false) }
    val notes = availableNotes.filter { it.itemType == VaultSecureItemType.NOTE && !it.isDeleted }
    val note = notes.firstOrNull { it.id == noteId }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (desktop && noteId == null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = DesktopExpressive.pane,
            color = colors.surface,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(MonicaIcons.Field.notes, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Text(
                    text = stringResource(Res.string.migration_password_no_linked_note),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = { pickerOpen = true },
                    enabled = canBind,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(MonicaIcons.Action.link, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.bind_note))
                }
            }
        }
    } else PasswordDetailSurface(stringResource(Res.string.migration_password_bind_note)) {
        if (note != null) {
            Text(note.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(note.note?.content.orEmpty().take(600), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (onOpen != null) {
                if (desktop) {
                    FilledTonalButton(onClick = { onOpen(note.id) }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(Res.string.open_bound_note))
                    }
                } else {
                    TextButton(onClick = { onOpen(note.id) }) { Text(stringResource(Res.string.open_bound_note)) }
                }
            }
        } else Text(stringResource(if (noteId != null) Res.string.bound_note_missing_message else Res.string.migration_password_no_linked_note), color = colors.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { pickerOpen = true }, enabled = canBind) { Text(stringResource(Res.string.bind_note)) }
            if (noteId != null) TextButton(onClick = { onBind(null) }, enabled = canBind) { Text(stringResource(Res.string.migration_password_unlink)) }
        }
    }
    if (pickerOpen) AdaptiveModalPanel(onDismissRequest = { pickerOpen = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.migration_password_bind_note),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (desktop) FontWeight.Bold else FontWeight.Normal,
            )
            notes.forEach { available ->
                if (desktop) {
                    val selected = available.id == noteId
                    Surface(
                        onClick = { onBind(available.id); pickerOpen = false },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(MonicaIcons.Field.notes, null, modifier = Modifier.size(18.dp), tint = if (selected) colors.onSecondaryContainer else colors.primary)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(available.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                val preview = available.note?.content.orEmpty().take(100)
                                if (preview.isNotBlank()) {
                                    Text(preview, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (selected) Icon(MonicaIcons.Action.check, null, tint = colors.onSecondaryContainer)
                        }
                    }
                } else {
                    ListItem(
                        headlineContent = { Text(available.title) },
                        supportingContent = { Text(available.note?.content.orEmpty().take(100), maxLines = 2) },
                        trailingContent = { if (available.id == noteId) Icon(MonicaIcons.Action.check, null) },
                        modifier = Modifier.rowAction { onBind(available.id); pickerOpen = false },
                    )
                }
            }
            if (notes.isEmpty()) Text(stringResource(Res.string.no_results), color = colors.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PasswordContentBlockDetailBody(stored: PasswordContentBlocks.Stored, entry: VaultEntry, canImportKey: () -> Boolean) {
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
                if (key == "fingerprintSha256") SshFingerprintArt(block.value("publicKeyOpenSsh"), value)
                if (key.contains("Key") || key == "envText") PasswordContentExportAction(key, value)
            }
        }
        if (block.kind == PasswordContentBlocks.Kind.API_KEY) {
            ApiKeyImportActions(block.title.ifBlank { entry.title }, block.value("url"), block.value("key"), canImportKey)
        }
        if (block.kind == PasswordContentBlocks.Kind.API_TOKEN) {
            val provider = block.value("provider").ifBlank { block.title.ifBlank { entry.title } }
            ApiKeyImportActions(provider, block.value("api_base"), block.value("token"), canImportKey)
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

internal val secretContentKeys = setOf("key", "token", "privateKeyOpenSsh", "privateKey", "content", "envText")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordContentBlockDetail(stored: PasswordContentBlocks.Stored, entry: VaultEntry, canImportKey: () -> Boolean) {
    var open by remember(stored.token, entry.id) { mutableStateOf(false) }
    val block = stored.block
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        if (desktop) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (block?.kind == PasswordContentBlocks.Kind.QR_CODE) MonicaIcons.Action.scan else MonicaIcons.Field.key,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        block?.title?.ifBlank { passwordContentKindLabel(block.kind) }
                            ?: stringResource(Res.string.migration_content_block_unavailable),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (block != null) passwordContentKindLabel(block.kind)
                        else stringResource(Res.string.migration_content_block_preserved),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Icon(MonicaIcons.Navigation.forward, contentDescription = null, tint = colors.onSurfaceVariant)
            }
        } else {
            ListItem(
                headlineContent = { Text(block?.title?.ifBlank { passwordContentKindLabel(block.kind) }
                    ?: stringResource(Res.string.migration_content_block_unavailable)) },
                supportingContent = { Text(if (block != null) passwordContentKindLabel(block.kind) else stringResource(Res.string.migration_content_block_preserved)) },
                leadingContent = { Icon(if (block?.kind == PasswordContentBlocks.Kind.QR_CODE) MonicaIcons.Action.scan else MonicaIcons.Field.key, null) },
                trailingContent = { Icon(MonicaIcons.Navigation.forward, null) },
                colors = ListItemDefaults.colors(containerColor = colors.surfaceContainerLow),
            )
        }
    }
    if (open) AdaptiveModalPanel(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp).padding(bottom = 24.dp)) {
            PasswordContentBlockDetailBody(stored, entry, canImportKey)
        }
    }
}

@Composable
internal fun passwordContentKindLabel(kind: PasswordContentBlocks.Kind): String = stringResource(when (kind) {
    PasswordContentBlocks.Kind.API_KEY -> Res.string.migration_content_block_api_key
    PasswordContentBlocks.Kind.API_TOKEN -> Res.string.migration_content_block_api_token
    PasswordContentBlocks.Kind.SSH_KEY -> Res.string.migration_content_block_ssh
    PasswordContentBlocks.Kind.GPG_KEY -> Res.string.migration_content_block_gpg
    PasswordContentBlocks.Kind.ENV_FILE -> Res.string.developer_env_file
    PasswordContentBlocks.Kind.QR_CODE -> Res.string.migration_content_block_qr
})

@Composable
internal fun passwordContentFieldLabel(key: String): String = when (key) {
    "environment" -> stringResource(Res.string.developer_environment)
    "scopes" -> stringResource(Res.string.developer_scopes)
    "envText" -> stringResource(Res.string.developer_env_contents)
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
