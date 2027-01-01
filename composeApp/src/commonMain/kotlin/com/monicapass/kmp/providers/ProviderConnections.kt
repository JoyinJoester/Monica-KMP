package com.monicapass.kmp.providers

import com.monicapass.kmp.providers.bitwarden.BitwardenVaultAccount
import com.monicapass.kmp.providers.bitwarden.BitwardenVaultSnapshot
import com.monicapass.kmp.providers.keepass.KeePassSource
import com.monicapass.kmp.providers.webdav.WebDavAccount
import kotlinx.serialization.Serializable

/** These records belong to the encrypted snapshot, never desktop-ui.properties. */
@Serializable
data class ProviderConnections(
    val localMdbx: List<com.monicapass.kmp.providers.mdbx.SavedMdbxConnection> = emptyList(),
    val mdbxTokenStacks: List<com.monicapass.kmp.providers.mdbx.MdbxTokenStack> = emptyList(),
    val localKeePass: List<SavedKeePassConnection> = emptyList(),
    val webDav: List<SavedWebDavConnection> = emptyList(),
    val bitwarden: List<SavedBitwardenConnection> = emptyList(),
    val pendingWrites: Set<String> = emptySet(),
    val pendingWebDavWrites: Map<String, PendingWebDavWrite> = emptyMap(),
    val pendingBitwardenAttachments: Map<String, com.monicapass.kmp.providers.bitwarden.BitwardenAttachmentIntent> = emptyMap(),
    val pendingBitwardenAccountSecurity: Map<String, com.monicapass.kmp.providers.bitwarden.BitwardenAccountSecurityRecord> = emptyMap(),
    val bitwardenAccountSecurityHistory: Map<String, List<com.monicapass.kmp.providers.bitwarden.BitwardenAccountSecurityRecord>> = emptyMap(),
    val pendingBitwardenSteamReplacements: Map<String, com.monicapass.kmp.providers.bitwarden.BitwardenSteamReplacementRecord> = emptyMap(),
    val bitwardenSteamReplacementHistory: Map<String, List<com.monicapass.kmp.providers.bitwarden.BitwardenSteamReplacementRecord>> = emptyMap(),
    val cloudLibraries: List<com.monicapass.kmp.providers.cloud.SavedCloudLibrary> = emptyList(),
    val cloudAccounts: List<com.monicapass.kmp.providers.cloud.SavedCloudAccount> = emptyList(),
    val pendingCloudWrites: Map<String, com.monicapass.kmp.providers.cloud.CloudWriteIntent> = emptyMap(),
    val cloudRecoveryHistory: List<com.monicapass.kmp.providers.cloud.CloudRecoveryPoint> = emptyList(),
    val pendingCloudFolders: Map<String, com.monicapass.kmp.providers.cloud.PendingCloudFolder> = emptyMap(),
    val bitwardenOutbox: List<com.monicapass.kmp.providers.bitwarden.BitwardenQueuedCipher> = emptyList(),
    val bitwardenManualUpload: Set<String> = emptySet(),
    val sourceTileOrder: List<String> = emptyList(),
    val defaultLoginSource: String? = null,
    val remoteKeePassFiles: Map<String, List<String>> = emptyMap(),
) {
    override fun toString() = "ProviderConnections(<redacted>)"
}

@Serializable
data class SavedKeePassConnection(val id: String, val name: String, val location: String,
    val backup: com.monicapass.kmp.providers.keepass.KeePassBackup? = null) {
    override fun toString() = "SavedKeePassConnection(<redacted>)"
}

@Serializable
data class SavedWebDavConnection(val id: String, val name: String, val account: WebDavAccount) {
    override fun toString() = "SavedWebDavConnection(<redacted>)"
}

@Serializable
data class SavedBitwardenConnection(val account: BitwardenVaultAccount, val snapshot: BitwardenVaultSnapshot) {
    override fun toString() = "SavedBitwardenConnection(<redacted>)"
}

/** Length prefixes prevent identity collisions across cloned servers and custom endpoints. */
fun BitwardenVaultAccount.providerIdentity(): String = listOf(vaultUrl, identityUrl, apiUrl, accountId, email.trim().lowercase()).joinToString("") { "${it.length}:$it" }

@Serializable
data class PendingWebDavWrite(
    val operation: String,
    val source: String,
    val destination: String? = null,
    val expectedSha256: String? = null,
    val newSha256: String? = null,
    val expectedEtag: String? = null,
    val recoveryPath: String? = null,
)

expect suspend fun providerSha256(bytes: ByteArray): String
expect fun webDavProviderIdentity(account: WebDavAccount): String

data class LocalKeePassSelection(val name: String, val location: String, val source: KeePassSource)

interface LocalKeePassGateway {
    suspend fun chooseBackupDirectory(): String? = null
    val autoTypeAvailable: Boolean get() = false
    val available: Boolean
    val supportsEditableCopies: Boolean get() = false
    suspend fun choose(create: Boolean): LocalKeePassSelection?
    fun source(location: String): KeePassSource
    suspend fun copyForEditing(location: String): LocalKeePassSelection =
        throw com.monicapass.kmp.providers.keepass.KeePassProviderException(com.monicapass.kmp.providers.keepass.KeePassFailureCode.READ_ONLY)
}

object UnavailableLocalKeePassGateway : LocalKeePassGateway {
    override val available = false
    override suspend fun choose(create: Boolean): LocalKeePassSelection? = null
    override fun source(location: String): KeePassSource = error("KeePass file access unavailable")
}
