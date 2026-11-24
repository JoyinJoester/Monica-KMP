package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.*
import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.providerIdentity

/** Server paths stay case sensitive; host spelling and trailing separators do not create a second account. */
private fun sendServerIdentity(url: String): String {
    val value = url.trim().trimEnd('/')
    val scheme = value.indexOf("://")
    if (scheme < 0) return value
    val path = value.indexOf('/', scheme + 3).let { if (it < 0) value.length else it }
    return value.substring(0, path).lowercase() + value.substring(path)
}

internal fun BitwardenVaultAccount.matchesSendServer(connection: BitwardenSendConnection) =
    sendServerIdentity(vaultUrl) == sendServerIdentity(connection.vaultUrl) && email.trim().equals(connection.email.trim(), true)

internal fun BitwardenVaultAccount.requireSendConnection(connection: BitwardenSendConnection) {
    require(matchesSendServer(connection) && sendServerIdentity(apiUrl) == sendServerIdentity(connection.apiUrl) &&
        sendServerIdentity(identityUrl) == sendServerIdentity(connection.identityUrl) && vaultKeyBase64 == connection.vaultKeyBase64) {
        "Send account must be authenticated again"
    }
}

/** A saved binding never falls back to independent credentials, even after removing its account. */
internal fun resolveSendAccount(preferences: BitwardenSendPreferences, connections: ProviderConnections): String? {
    val connection = preferences.connection ?: return null
    val matches = connections.bitwarden.filter { it.account.matchesSendServer(connection) }
    val selected = preferences.providerAccountIdentity?.let { identity ->
        connections.bitwarden.singleOrNull { it.account.providerIdentity() == identity }
            ?: error("Send account is no longer connected")
    } ?: if (matches.isEmpty()) return null else matches.single()
    selected.account.requireSendConnection(connection)
    return selected.account.providerIdentity()
}

sealed interface BitwardenAccountSendCommand {
    data object Sync : BitwardenAccountSendCommand
    class CreateText(val draft: BitwardenTextSendDraft, val now: Long) : BitwardenAccountSendCommand
    class CreateFile(val draft: BitwardenFileSendDraft, val now: Long) : BitwardenAccountSendCommand
    class Edit(val expected: BitwardenSendItem, val draft: BitwardenSendEditDraft, val now: Long) : BitwardenAccountSendCommand
    class Delete(val id: String) : BitwardenAccountSendCommand
}

class BitwardenAccountSendResult(val account: BitwardenVaultAccount, val connection: BitwardenSendConnection,
    val items: List<BitwardenSendItem>, val snapshot: BitwardenVaultSnapshot)
