package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaExposedDropdownMenu
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.WifiMetadataCodec
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.components.connectedFieldShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.testTag

/** Android TemplateCredentialDraft patches known fields into the original JSON object. */
internal fun passwordTemplateObject(raw: String): JsonObject? =
    if (raw.isBlank()) JsonObject(emptyMap()) else runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()

/** A known SSH field with a future shape must never become an editable empty string. */
internal fun passwordSshTemplateObject(raw: String): JsonObject? = runCatching {
    val fields = requireNotNull(passwordTemplateObject(raw))
    listOf("algorithm", "format", "publicKeyOpenSsh", "privateKeyOpenSsh", "fingerprintSha256", "comment").forEach { key ->
        fields[key]?.let { require(it is JsonPrimitive && it.isString) }
    }
    fields["keySize"]?.let { require(it is JsonPrimitive && !it.isString && it.intOrNull?.let { size -> size >= 0 } == true) }
    fields["schema"]?.let { require(it is JsonPrimitive && it.isString && it.content == "monica.ssh-key.v1") }
    fields
}.getOrNull()

internal fun updatePasswordTemplateField(raw: String, key: String, value: String, boolean: Boolean = false, number: Boolean = false): String {
    val original = requireNotNull(passwordTemplateObject(raw)) { "Unsupported template metadata must be preserved" }
    val replacement = when {
        boolean -> JsonPrimitive(value == "true")
        number -> JsonPrimitive(value.toIntOrNull() ?: 0)
        else -> JsonPrimitive(value)
    }
    return JsonObject(original + (key to replacement)).toString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordStructuredTemplateFields(draft: PasswordEntryDraft, onChange: (PasswordEntryDraft) -> Unit) {
    val wifi = draft.loginType == VaultEntry.LOGIN_TYPE_WIFI
    val raw = if (wifi) draft.wifiMetadata else draft.sshKeyData
    val metadata = remember(raw, wifi) { if (wifi) WifiMetadataCodec.read(raw) else passwordSshTemplateObject(raw) }
    if (metadata == null) {
        Text(stringResource(Res.string.migration_content_block_preserved), color = MaterialTheme.colorScheme.error)
        return
    }
    fun read(key: String) = (metadata[key] as? JsonPrimitive)?.content.orEmpty()
    fun update(key: String, value: String, boolean: Boolean = false, number: Boolean = false) {
        val updated = if (wifi) WifiMetadataCodec.update(raw, key, if (boolean) JsonPrimitive(value == "true") else JsonPrimitive(value))
            else updatePasswordTemplateField(raw, key, value, boolean, number)
        onChange(if (wifi) draft.copy(wifiMetadata = updated) else draft.copy(sshKeyData = updated))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (wifi) {
            ConnectedFieldGroup({ PasswordCredentialField(read("ssid").ifBlank { draft.title }, { update("ssid", it) }, stringResource(Res.string.migration_password_wifi_ssid)) },
                { PasswordTemplateSecret(draft.password, { onChange(draft.copy(password = it)) }, stringResource(Res.string.password)) })
            var securityMenu by remember { mutableStateOf(false) }
            ConnectedFieldGroup({
            ExposedDropdownMenuBox(securityMenu, { securityMenu = it }) {
                PasswordCredentialField(read("security").ifBlank { "WPA2_WPA3" }, {}, stringResource(Res.string.wifi_security_label),
                    readOnly = true, modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).testTag("wifi_security"),
                    trailing = { ExposedDropdownMenuDefaults.TrailingIcon(securityMenu) })
                MonicaExposedDropdownMenu(securityMenu, onDismissRequest = { securityMenu = false }) {
                    listOf("WPA2_WPA3", "WPA_WPA2", "WPA3", "WEP", "NONE", "WPA2_ENTERPRISE", "WPA3_ENTERPRISE").forEach { security ->
                        MonicaDropdownMenuItem(text = { Text(security) }, onClick = { update("security", security); securityMenu = false },
                            selected = read("security").ifBlank { "WPA2_WPA3" } == security)
                    }
                }
            }
            }, {
                Surface(shape = connectedFieldShape(RoundedCornerShape(24.dp)), color = MaterialTheme.colorScheme.surfaceContainer) {
                    ListItem(headlineContent = { Text(stringResource(Res.string.migration_password_wifi_hidden)) }, trailingContent = {
                        Switch(read("hiddenNetwork") == "true", onCheckedChange = { update("hiddenNetwork", it.toString(), boolean = true) })
                    }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer))
                }
            })
        } else {
            TemplateCredentialFields(PasswordContentBlocks.Kind.SSH_KEY,
                metadata.filterKeys { it != "notes" && it in PasswordContentBlocks.editableKeys(PasswordContentBlocks.Kind.SSH_KEY) }
                    .mapValues { (_, value) -> (value as? JsonPrimitive)?.content.orEmpty() }.let {
                    it + ("format" to read("format").ifBlank { "OPENSSH" })
                }, onChange = { values ->
                var updated = raw
                values.filterKeys { it != "notes" && it in PasswordContentBlocks.editableKeys(PasswordContentBlocks.Kind.SSH_KEY) }
                    .forEach { (key, value) -> updated = updatePasswordTemplateField(updated, key, value, number = key == "keySize") }
                onChange(draft.copy(sshKeyData = updated))
            })
            // Imported SSH entries can also carry an independent login password.
            if (draft.password.isNotBlank()) PasswordTemplateSecret(draft.password, { onChange(draft.copy(password = it)) }, stringResource(Res.string.password))
        }
    }
}

@Composable
internal fun PasswordTemplateSecret(value: String, onChange: (String) -> Unit, label: String, minLines: Int = 1) {
    var visible by remember(label) { mutableStateOf(false) }
    PasswordCredentialField(value, onChange, label, minLines = minLines,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailing = { IconButton(onClick = { visible = !visible }) {
            Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                stringResource(if (visible) Res.string.hide else Res.string.show))
        } })
}
