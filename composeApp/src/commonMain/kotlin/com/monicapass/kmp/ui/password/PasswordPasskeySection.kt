package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordUrlRules
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.StrictVaultJson
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource

internal data class PasswordPasskeyRow(val id: String?, val summary: String, val keepass: Boolean = false)

internal fun passwordPasskeyRows(entries: List<VaultEntry>, passkeys: List<VaultPasskey>): List<PasswordPasskeyRow> {
    val ids = entries.mapTo(hashSetOf()) { it.id }
    val bound = passkeys.filter { it.boundPasswordId in ids }.groupBy { it.boundPasswordId }
    val knownCredentials by lazy { passkeys.mapTo(hashSetOf()) { it.credentialId } }
    return entries.flatMap { entry ->
        val live = bound[entry.id].orEmpty()
        if (live.isEmpty() && entry.passkeyBindings.isNotBlank()) {
            snapshotSummaries(entry.passkeyBindings, knownCredentials)
        } else live.map { key ->
            val summary = listOf(key.rpName, key.userDisplayName.ifBlank { key.userName }, key.rpId)
                .filter(String::isNotBlank).distinct().joinToString(" · ")
            PasswordPasskeyRow(key.id, summary, key.passkeyMode == VaultPasskey.MODE_KEEPASS)
        }
    }
}

// Android snapshots can describe a credential without a local key. Never navigate by RP or username.
private fun snapshotSummaries(raw: String, knownCredentials: Set<String>): List<PasswordPasskeyRow> {
    val rows = runCatching { StrictVaultJson.parseArray(raw, 256 * 1024) }.getOrNull() ?: return emptyList()
    return rows.mapNotNull { value ->
        val row = value as? JsonObject ?: return@mapNotNull null
        fun text(name: String) = (row[name] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        val credentialId = text("credentialId")
        if (credentialId.isNotBlank() && credentialId in knownCredentials) return@mapNotNull null
        val summary = listOf(text("rpName").ifBlank { text("rpId") }, text("userDisplayName").ifBlank { text("userName") })
            .filter(String::isNotBlank).joinToString(" · ")
        if (summary.isBlank()) null else PasswordPasskeyRow(null, summary)
    }
}

// Normalized signin domains and additional-domains from Monica Android's assets/passkeys.json.
@OptIn(ExperimentalResourceApi::class)
private suspend fun loadSigninDomains(): Set<String> = withContext(Dispatchers.Default) {
    Res.readBytes("files/passkey-signin-domains.txt").decodeToString().lineSequence().filter(String::isNotBlank).toSet()
}

internal fun passkeySigninHost(website: String, domains: Set<String>): String? {
    val url = normalizedPasswordWebsite(website) ?: return null
    val authority = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if (':' in authority) {
        val port = authority.substringAfter(':')
        if (port.any { it !in '0'..'9' } || (port.toIntOrNull() ?: 0) !in 1..65535) return null
    }
    val host = authority.substringBefore(':').removeSuffix(".").lowercase()
    if (host.length > 253 || host.split('.').any { label ->
        label.length !in 1..63 || label.startsWith('-') || label.endsWith('-') ||
            label.any { it !in 'a'..'z' && it !in '0'..'9' && it != '-' }
    }) return null
    var suffix = host
    while (suffix.isNotEmpty()) {
        if (suffix in domains) return host
        suffix = suffix.substringAfter('.', "")
    }
    return null
}

@Composable
internal fun PasswordPasskeySection(rows: List<PasswordPasskeyRow>, entry: VaultEntry, state: VaultAppState?) {
    if (rows.isEmpty()) {
        val websites = remember(entry) {
            passwordDetailUrls(entry).rows.filter { it.mode != PasswordUrlRules.Mode.REGEX && it.url.isNotBlank() }
        }
        if (websites.isEmpty()) return
        val domains by produceState<Set<String>?>(null) { value = loadSigninDomains() }
        val catalog = domains ?: return
        val host = remember(websites, catalog) { websites.firstNotNullOfOrNull { passkeySigninHost(it.url, catalog) } }
        PasswordDetailSurface(stringResource(Res.string.inactive_passkeys_short), Modifier.testTag("password_passkey_status")) {
            Text(if (host == null) stringResource(Res.string.permission_status_unknown)
                else stringResource(Res.string.inactive_passkeys) + " · " + host)
        }
        return
    }
    PasswordDetailSurface(stringResource(Res.string.passkey_bound_label), Modifier.testTag("password_bound_passkeys")) {
        rows.forEach { row ->
            val id = row.id
            if (id == null || state == null) Text(row.summary) else Surface(
                onClick = { state.openLinkedPasskey(id) },
                modifier = Modifier.testTag("password_passkey_$id"),
                shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(MonicaIcons.Navigation.passkey, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.summary, style = MaterialTheme.typography.bodyLarge)
                        if (row.keepass) {
                            Text(stringResource(Res.string.passkey_format_keepass), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary)
                            Text(stringResource(Res.string.passkey_format_keepass_hint), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Icon(MonicaIcons.Navigation.forward, null)
                }
            }
        }
    }
}
