package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.WifiMetadataCodec
import com.monicapass.kmp.platform.keys.PasswordTemplateCodec
import com.monicapass.kmp.ui.components.SensitiveDetailField
import com.monicapass.kmp.ui.components.SensitiveFieldTile
import com.monicapass.kmp.ui.components.CredentialHeading
import com.monicapass.kmp.ui.components.CredentialTile
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordTemplateDetail(entry: VaultEntry, canImportKey: () -> Boolean) {
    val draft = PasswordEntryDraft.fromEntry(entry)
    val type = PasswordTemplateCodec.type(draft)
    val values = remember(entry) { runCatching {
        when (type) {
            PasswordTemplateCodec.API_KEY -> PasswordTemplateCodec.apiFields(draft)
            PasswordTemplateCodec.GPG_KEY -> PasswordTemplateCodec.gpgFields(draft)
            VaultEntry.LOGIN_TYPE_SSH_KEY -> requireNotNull(passwordSshTemplateObject(entry.sshKeyData)).mapValues { (_, value) -> (value as? JsonPrimitive)?.content.orEmpty() }
            VaultEntry.LOGIN_TYPE_WIFI -> requireNotNull(WifiMetadataCodec.read(entry.wifiMetadata)).mapValues { (_, value) -> (value as? JsonPrimitive)?.content.orEmpty() }
                .let { it + ("ssid" to it["ssid"].orEmpty().ifBlank { entry.title }) + ("password" to entry.password) }
            else -> emptyMap()
        }
    } }
    if (values.isFailure) {
        PasswordDetailSurface(stringResource(Res.string.migration_content_block_unavailable)) {
            Text(stringResource(Res.string.migration_content_block_preserved))
            if (type == VaultEntry.LOGIN_TYPE_WIFI) {
                PasswordDetailField(stringResource(Res.string.wifi_ssid_label), entry.title)
                if (entry.password.isNotEmpty()) PasswordDetailField(stringResource(Res.string.password), entry.password, protected = true)
                PasswordDetailField(stringResource(Res.string.entry_type_wifi), entry.wifiMetadata, protected = true)
            }
        }
        return
    }
    val kind = when (type) {
        PasswordTemplateCodec.API_KEY -> PasswordContentBlocks.Kind.API_KEY
        PasswordTemplateCodec.GPG_KEY -> PasswordContentBlocks.Kind.GPG_KEY
        VaultEntry.LOGIN_TYPE_SSH_KEY -> PasswordContentBlocks.Kind.SSH_KEY
        else -> null
    }
    val keys = kind?.let(PasswordContentBlocks::editableKeys) ?: listOf("ssid", "password", "security", "hiddenNetwork")
    val title = if (kind == null) stringResource(Res.string.entry_type_wifi) else passwordContentKindLabel(kind)
    val fields = values.getOrThrow()
    PasswordDetailSurface(if (isDesktopUi) null else title) {
        if (isDesktopUi) CredentialHeading(title, kind?.detailIcon ?: MonicaIcons.Field.website)
        CredentialFields(keys.filter { !fields[it].isNullOrBlank() }) { fields[it].orEmpty() }
        if (isDesktopUi && kind == PasswordContentBlocks.Kind.API_KEY) {
            ApiKeyImportActions(entry.title, fields.getValue("url"), fields.getValue("key"), canImportKey)
        }
    }
}

internal val PasswordContentBlocks.Kind.detailIcon get() = when (this) {
    PasswordContentBlocks.Kind.SSH_KEY -> MonicaIcons.Settings.terminal
    PasswordContentBlocks.Kind.GPG_KEY -> MonicaIcons.Settings.shield
    PasswordContentBlocks.Kind.API_TOKEN -> MonicaIcons.Action.code
    PasswordContentBlocks.Kind.QR_CODE -> MonicaIcons.Action.scan
    PasswordContentBlocks.Kind.ENV_FILE -> MonicaIcons.Field.document
    PasswordContentBlocks.Kind.API_KEY -> MonicaIcons.Field.key
}

@Composable
internal fun CredentialFields(keys: List<String>, valueOf: (String) -> String) {
    val desktop = isDesktopUi
    val ordered = if (desktop) keys.sortedBy { it != "fingerprintSha256" && it != "fingerprint" } else keys
    val rows: @Composable () -> Unit = {
        ordered.forEachIndexed { index, name ->
            val value = valueOf(name)
            val label = when (name) {
                "ssid" -> stringResource(Res.string.wifi_ssid_label)
                "security" -> stringResource(Res.string.wifi_security_label)
                "hiddenNetwork" -> stringResource(Res.string.wifi_hidden_network)
                "password" -> stringResource(Res.string.password)
                else -> passwordContentFieldLabel(name)
            }
            val secret = name in secretContentKeys || name == "password"
            val content: @Composable () -> Unit = {
                if (desktop) {
                    val icon = when (name) {
                        "url", "api_base", "ssid" -> MonicaIcons.Action.link
                        "environment", "envText" -> MonicaIcons.Settings.terminal
                        "provider" -> MonicaIcons.Settings.storage
                        "scopes" -> MonicaIcons.Settings.permissions
                        "fingerprint", "fingerprintSha256" -> MonicaIcons.Field.biometric
                        "userId" -> MonicaIcons.Field.account
                        "comment", "notes" -> MonicaIcons.Field.notes
                        "format", "algorithm", "keySize", "hiddenNetwork" -> MonicaIcons.Settings.tune
                        else -> MonicaIcons.Field.key
                    }
                    SensitiveDetailField(label, value, hidden = secret,
                        tile = SensitiveFieldTile(
                            icon, prominent = name == "key" || name == "token",
                            compactValue = name == "fingerprintSha256" || name == "fingerprint",
                        ),
                        modifier = Modifier.testTag("password_detail_field_$label"),
                        maxValueLines = if (name.contains("Key") || name == "envText") 5 else Int.MAX_VALUE)
                } else PasswordDetailField(label, value, protected = secret)
                if (name.contains("Key") || name == "envText") PasswordContentExportAction(name, value)
            }
            key(name) {
                val row: @Composable () -> Unit = {
                    if (name == "fingerprintSha256") SshFingerprintPanel(valueOf("publicKeyOpenSsh"), value, content)
                    else content()
                }
                if (desktop) CredentialTile(index == 0, index == keys.lastIndex) { row() } else row()
            }
        }
    }
    if (desktop) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { rows() } else rows()
}

@Composable
internal fun PasswordContentExportAction(key: String, value: String) {
    val export = LocalPasswordContentFiles.current.exportText ?: return
    val scope = rememberCoroutineScope()
    var busy by remember(key) { mutableStateOf(false) }
    var failed by remember(key) { mutableStateOf(false) }
    TextButton(enabled = !busy, onClick = {
        scope.launch {
            busy = true
            val fileName = when {
                key == "envText" -> "project.env"
                key.contains("private", true) -> "private-key.txt"
                else -> "public-key.txt"
            }
            try {
                export(fileName, value)
                failed = false
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }) {
        if (isDesktopUi) {
            Icon(MonicaIcons.Action.exportFile, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(if (key == "envText") Res.string.developer_env_export else Res.string.migration_content_block_export))
    }
    if (failed) Text(stringResource(Res.string.migration_content_block_save_error), color = MaterialTheme.colorScheme.error)
}
