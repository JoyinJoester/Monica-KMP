package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val MAX_NEARBY_DEVICES = 8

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
    // Last acknowledged local content per pairing, including legacy imported rows.
    val received: Map<String, String> = emptyMap(),
    val remoteDigests: Map<String, String> = emptyMap(),
    val clocks: Map<String, JsonObject> = emptyMap(),
    val pending: Map<String, VaultEntry> = emptyMap(),
    val automatic: Boolean = false,
) {
    override fun toString() = "NearbyPeer(redacted)"
}

// Rust validates the vector clock as a map of unsigned counters before import.
internal fun JsonObject.covers(other: JsonObject): Boolean = other.all { (node, count) ->
    val known = get(node)?.jsonPrimitive?.content?.toULongOrNull() ?: 0uL
    known >= count.jsonPrimitive.content.toULong()
}

internal class NearbySnapshot(
    val peer: NearbyPeer?,
    val entries: List<VaultEntry>,
    val returning: List<VaultEntry> = emptyList(),
    val devices: List<NearbyPeer> = listOfNotNull(peer),
    val changes: List<NearbyChange> = emptyList(),
) {
    fun outgoing(mode: NearbyMode) = if (mode == NearbyMode.BOTH && returning.isNotEmpty()) entries + returning else entries
}

internal class NearbyReceived(
    val entries: List<VaultEntry>,
    val skipped: Int,
    val bindings: Map<String, String> = emptyMap(),
    val clocks: Map<String, JsonObject> = emptyMap(),
)
internal class NearbyChange(val local: VaultEntry, val remote: VaultEntry, val conflict: Boolean = false)
internal class NearbyReview(val peer: NearbyPeer, val added: Int, val skipped: Int, val changes: List<NearbyChange>)
internal enum class NearbyMode { PAIR, SEND, RECEIVE, BOTH }

internal interface NearbySync {
    suspend fun transfer(
        mode: NearbyMode,
        snapshot: NearbySnapshot,
        invitation: String,
        showCode: suspend (String) -> Unit,
        savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> Unit,
    ): Boolean
}

internal expect fun nearbySync(): NearbySync?

internal fun VaultEntry.nearbyEligible() = !id.startsWith("nearby-") && simpleNearbyLogin()

internal fun VaultEntry.simpleNearbyLogin() = (!isDeleted || deletedAtEpochMillis != null) && !isArchived && loginType == VaultEntry.LOGIN_TYPE_PASSWORD &&
    title.isNotBlank() && password.isNotEmpty() && keepassDatabaseId == null && keepassEntryUuid == null &&
    mdbxDatabaseId == null && bitwardenVaultId == null && bitwardenCipherId == null && sourceLabel == "Monica" &&
    !hasAuthenticator && authenticatorKey.isBlank() && passkeyBindings.isBlank() && sshKeyData.isBlank() &&
    boundNoteId == null && legacyBoundNoteId == null && passwordGroupId == null && replicaGroupId == null &&
    ssoRefEntryId == null && legacySsoRefEntryId == null && customFields.isEmpty() && attachments.isEmpty() &&
    linkedApps.isEmpty() && allWebsites.size <= 1 && creditCardNumber.isBlank() && creditCardCVV.isBlank() &&
    creditCardHolder.isBlank() && creditCardExpiry.isBlank() && ssoProvider.isBlank() &&
    wifiMetadata.isBlank() && barcodePayload.isBlank() && bitwardenItemExtras == null && bitwardenLoginExtras == null && bitwardenUriExtras.isEmpty()

// History IDs and trash timestamps belong to the local installation.
internal fun VaultEntry.nearbyContent() = VaultEntry(
    id = "", title = title, username = username, password = password,
    website = allWebsites.firstOrNull().orEmpty(), notes = notes, category = category,
    isFavorite = isFavorite, appPackageName = appPackageName, appName = appName,
    email = email, phone = phone, addressLine = addressLine, city = city, state = state,
    zipCode = zipCode, country = country, isDeleted = isDeleted,
    passwordHistory = passwordHistory.map {
        com.monicapass.kmp.domain.VaultPasswordHistoryEntry("", it.password, it.lastUsedAtEpochMillis)
    }.sortedByDescending { it.lastUsedAtEpochMillis },
)
