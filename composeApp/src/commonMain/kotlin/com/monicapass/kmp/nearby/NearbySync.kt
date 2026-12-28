package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultEntry
import kotlinx.serialization.Serializable

/** Device trust and the encrypted outgoing journal belong to one installation. */
@Serializable
internal data class NearbyPeer(
    val localId: String,
    val remoteId: String,
    val name: String,
    val pairId: String,
    val key: String,
    val address: String,
    val journal: String = "",
    val journalKey: String = "",
) {
    override fun toString() = "NearbyPeer(redacted)"
}

internal class NearbySnapshot(val peer: NearbyPeer?, val entries: List<VaultEntry>)
internal class NearbyReceived(val entries: List<VaultEntry>, val skipped: Int)
internal enum class NearbyMode { PAIR, SEND, RECEIVE }

internal interface NearbySync {
    suspend fun transfer(
        mode: NearbyMode,
        snapshot: NearbySnapshot,
        invitation: String,
        showCode: suspend (String) -> Unit,
        savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> Unit,
    )
}

internal expect fun nearbySync(): NearbySync?

internal fun VaultEntry.nearbyEligible() = !isDeleted && !isArchived && loginType == VaultEntry.LOGIN_TYPE_PASSWORD &&
    title.isNotBlank() && password.isNotEmpty() && keepassDatabaseId == null && keepassEntryUuid == null &&
    mdbxDatabaseId == null && bitwardenVaultId == null && bitwardenCipherId == null && sourceLabel == "Monica" &&
    !hasAuthenticator && authenticatorKey.isBlank() && passkeyBindings.isBlank() && sshKeyData.isBlank() &&
    boundNoteId == null && legacyBoundNoteId == null && passwordGroupId == null && replicaGroupId == null &&
    ssoRefEntryId == null && legacySsoRefEntryId == null && customFields.isEmpty() && attachments.isEmpty() &&
    linkedApps.isEmpty() && allWebsites.size <= 1 && creditCardNumber.isBlank() && creditCardCVV.isBlank() &&
    creditCardHolder.isBlank() && creditCardExpiry.isBlank() && ssoProvider.isBlank() &&
    wifiMetadata.isBlank() && barcodePayload.isBlank() && bitwardenItemExtras == null && bitwardenLoginExtras == null && bitwardenUriExtras.isEmpty() &&
    !id.startsWith("nearby-")
