package com.monicapass.kmp.providers

class ProviderConnectionConflictException : IllegalStateException("Provider connections changed")
class ProviderConnectionPendingWriteException : IllegalStateException("Review the unresolved write first")

internal fun remoteSourceKey(accountId: String, path: String) = "remote:$accountId:$path"

internal fun ProviderConnections.afterRemoteMove(key: String, source: String, destination: String): ProviderConnections {
    val paths = remoteKeePassFiles[key].orEmpty()
    if (source !in paths) return this
    val account = key.removePrefix("webdav:")
    val previous = remoteSourceKey(account, source)
    val next = remoteSourceKey(account, destination)
    val moved = paths.map { if (it == source) destination else it }.distinct()
    return copy(
        remoteKeePassFiles = remoteKeePassFiles + (key to moved),
        defaultLoginSource = if (defaultLoginSource == previous) next else defaultLoginSource,
        sourceTileOrder = sourceTileOrder.map { if (it == previous) next else it }.distinct(),
    )
}

private fun ProviderConnections.validSourceKeys() = buildSet {
    localKeePass.forEach { add("keepass:${it.id}") }
    localMdbx.forEach { add("mdbx:${it.location}") }
    bitwarden.forEach { add("bitwarden:${it.account.providerIdentity()}") }
    webDav.forEach { saved ->
        remoteKeePassFiles["webdav:${saved.id}"].orEmpty().forEach { add(remoteSourceKey(saved.id, it)) }
    }
}

/** Called under the vault lock. Unchanged fields belong to their current operation owner. */
internal fun ProviderConnections.applyUpdate(expected: ProviderConnections, value: ProviderConnections): ProviderConnections {
    val next = copy(
        sourceTileOrder = patch(sourceTileOrder, expected.sourceTileOrder, value.sourceTileOrder),
        defaultLoginSource = patch(defaultLoginSource, expected.defaultLoginSource, value.defaultLoginSource),
        remoteKeePassFiles = patch(remoteKeePassFiles, expected.remoteKeePassFiles, value.remoteKeePassFiles),
        localMdbx = patch(localMdbx, expected.localMdbx, value.localMdbx),
        mdbxTokenStacks = patch(mdbxTokenStacks, expected.mdbxTokenStacks, value.mdbxTokenStacks),
        localKeePass = patch(localKeePass, expected.localKeePass, value.localKeePass),
        webDav = patch(webDav, expected.webDav, value.webDav),
        bitwarden = patch(bitwarden, expected.bitwarden, value.bitwarden),
        bitwardenOutbox = patch(bitwardenOutbox, expected.bitwardenOutbox, value.bitwardenOutbox),
        bitwardenManualUpload = patch(bitwardenManualUpload, expected.bitwardenManualUpload, value.bitwardenManualUpload),
        pendingWrites = patch(pendingWrites, expected.pendingWrites, value.pendingWrites),
        pendingWebDavWrites = patch(pendingWebDavWrites, expected.pendingWebDavWrites, value.pendingWebDavWrites),
        pendingBitwardenAttachments = patch(pendingBitwardenAttachments, expected.pendingBitwardenAttachments, value.pendingBitwardenAttachments),
        pendingBitwardenAccountSecurity = patch(pendingBitwardenAccountSecurity, expected.pendingBitwardenAccountSecurity, value.pendingBitwardenAccountSecurity),
        bitwardenAccountSecurityHistory = patch(bitwardenAccountSecurityHistory, expected.bitwardenAccountSecurityHistory, value.bitwardenAccountSecurityHistory),
        pendingBitwardenSteamReplacements = patch(pendingBitwardenSteamReplacements, expected.pendingBitwardenSteamReplacements, value.pendingBitwardenSteamReplacements),
        bitwardenSteamReplacementHistory = patch(bitwardenSteamReplacementHistory, expected.bitwardenSteamReplacementHistory, value.bitwardenSteamReplacementHistory),
        // Cloud fields have dedicated identity/revision-checked methods and cannot be patched here.
    )
    for (key in connectionKeys() - next.connectionKeys()) requireNoPendingWrite(key)
    if (next.bitwardenOutbox.any { "bitwarden:${it.accountIdentity}" !in next.connectionKeys() } ||
        next.bitwardenOutbox.map { it.operationId }.toSet().size != next.bitwardenOutbox.size)
        throw ProviderConnectionConflictException()
    // A page may have read a connection before another owner forgot it. It cannot now stage a write.
    for (key in next.pendingWrites - pendingWrites) {
        if (isConnectionKey(key) && key !in next.connectionKeys()) throw ProviderConnectionConflictException()
    }
    val validKeys = next.validSourceKeys()
    val webDavKeys = next.webDav.map { "webdav:${it.id}" }.toSet()
    return next.copy(
        sourceTileOrder = next.sourceTileOrder.filter { it in validKeys }.distinct(),
        defaultLoginSource = next.defaultLoginSource?.takeIf { it in validKeys },
        remoteKeePassFiles = next.remoteKeePassFiles.filterKeys { it in webDavKeys },
    )
}

private fun <T> patch(current: T, expected: T, value: T): T {
    if (value == expected) return current
    if (current != expected) throw ProviderConnectionConflictException()
    return value
}

/** Forget only the exact reviewed connection, checking the latest journals before removing it. */
internal fun ProviderConnections.withoutConnection(key: String, expected: ProviderConnections): ProviderConnections {
    val currentTarget = target(key)
    val expectedTarget = expected.target(key)
    if (currentTarget.size != 1 || currentTarget != expectedTarget) throw ProviderConnectionConflictException()
    requireNoPendingWrite(key)
    val removed = remoteKeePassFiles[key].orEmpty().map { remoteSourceKey(key.removePrefix("webdav:"), it) }.toSet() + key
    return copy(
        sourceTileOrder = sourceTileOrder.filterNot { it in removed },
        defaultLoginSource = defaultLoginSource?.takeUnless { it in removed },
        remoteKeePassFiles = remoteKeePassFiles - key,
        localKeePass = localKeePass.filterNot { "keepass:${it.id}" == key },
        webDav = webDav.filterNot { "webdav:${it.id}" == key },
        bitwarden = bitwarden.filterNot { "bitwarden:${it.account.providerIdentity()}" == key },
        bitwardenManualUpload = bitwardenManualUpload.filterNot { "bitwarden:$it" == key }.toSet(),
    )
}

private fun ProviderConnections.target(key: String): List<Any> = when {
    key.startsWith("keepass:") -> localKeePass.filter { "keepass:${it.id}" == key }
    key.startsWith("webdav:") -> webDav.filter { "webdav:${it.id}" == key }
    key.startsWith("bitwarden:") -> bitwarden.filter { "bitwarden:${it.account.providerIdentity()}" == key }
    else -> emptyList()
}

private fun ProviderConnections.connectionKeys(): Set<String> = buildSet {
    localKeePass.forEach { add("keepass:${it.id}") }
    webDav.forEach { add("webdav:${it.id}") }
    bitwarden.forEach { add("bitwarden:${it.account.providerIdentity()}") }
}

private fun isConnectionKey(key: String) = key.startsWith("keepass:") || key.startsWith("webdav:") || key.startsWith("bitwarden:")

private fun ProviderConnections.requireNoPendingWrite(key: String) {
    if (bitwardenOutbox.any { "bitwarden:${it.accountIdentity}" == key } ||
        key in pendingWrites || key in pendingWebDavWrites || key in pendingBitwardenAttachments ||
        key in pendingBitwardenAccountSecurity || key in pendingBitwardenSteamReplacements ||
        bitwarden.any { "bitwarden:${it.account.providerIdentity()}" == key &&
            (it.account.requiresReconciliation || it.account.securityOperationId != null) }) {
        throw ProviderConnectionPendingWriteException()
    }
}
