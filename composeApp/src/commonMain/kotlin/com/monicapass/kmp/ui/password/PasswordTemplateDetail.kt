package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.WifiMetadataCodec
import com.monicapass.kmp.platform.keys.PasswordTemplateCodec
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
    val keys = when (type) {
        PasswordTemplateCodec.API_KEY -> PasswordContentBlocks.editableKeys(PasswordContentBlocks.Kind.API_KEY)
        PasswordTemplateCodec.GPG_KEY -> listOf("publicKey", "privateKey", "fingerprint", "userId")
        VaultEntry.LOGIN_TYPE_SSH_KEY -> listOf("algorithm", "keySize", "format", "publicKeyOpenSsh", "privateKeyOpenSsh", "fingerprintSha256", "comment")
        else -> listOf("ssid", "password", "security", "hiddenNetwork")
    }
    PasswordDetailSurface(when (type) {
        PasswordTemplateCodec.API_KEY -> stringResource(Res.string.migration_content_block_api_key)
        PasswordTemplateCodec.GPG_KEY -> stringResource(Res.string.migration_content_block_gpg)
        VaultEntry.LOGIN_TYPE_SSH_KEY -> stringResource(Res.string.migration_content_block_ssh)
        else -> stringResource(Res.string.entry_type_wifi)
    }) {
        keys.forEach { key -> values.getOrThrow()[key]?.takeIf(String::isNotBlank)?.let { value ->
            PasswordDetailField(when (key) {
                "ssid" -> stringResource(Res.string.wifi_ssid_label)
                "security" -> stringResource(Res.string.wifi_security_label)
                "hiddenNetwork" -> stringResource(Res.string.wifi_hidden_network)
                "password" -> stringResource(Res.string.password)
                else -> passwordContentFieldLabel(key)
            }, value, protected = key in secretContentKeys || key == "password")
            if (key == "fingerprintSha256") SshFingerprintArt(values.getOrThrow()["publicKeyOpenSsh"].orEmpty(), value)
            if (key.contains("Key")) PasswordContentExportAction(key, value)
        } }
        if (type == PasswordTemplateCodec.API_KEY) {
            val api = values.getOrThrow()
            ApiKeyImportActions(entry.title, api.getValue("url"), api.getValue("key"), canImportKey)
        }
    }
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
    }) { Text(stringResource(if (key == "envText") Res.string.developer_env_export else Res.string.migration_content_block_export)) }
    if (failed) Text(stringResource(Res.string.migration_content_block_save_error), color = MaterialTheme.colorScheme.error)
}
