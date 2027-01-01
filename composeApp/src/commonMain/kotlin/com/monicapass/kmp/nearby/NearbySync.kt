package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.*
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
    val rtc: Boolean = false,
    val intervalSeconds: Int = 0,
    val settingsVersion: Long = 0,
    val settingsWriter: String = "",
    val fullVault: Boolean = false,
    val database: String? = null,
    val nativeSent: Set<String> = emptySet(),
    val queued: Map<String, NearbyRecord> = emptyMap(),
    val checkpoint: NearbyCheckpoint? = null,
    val otherDatabases: Map<String, NearbyHistory> = emptyMap(),
    // Exact wire versions retained for this device, database and permission scope only.
    val wireVersions: Map<String, String> = emptyMap(),
    // Retain unsupported wire IDs for retry, without importing their secret payloads.
    val deferredVersions: Map<String, String> = emptyMap(),
    val wireExtras: Map<String, JsonObject> = emptyMap(),
) {
    fun selectDatabase(identity: String?): NearbyPeer {
        if (identity == database) return this
        require(reviews.isEmpty())
        val previous = NearbyHistory(journal, journalKey, received, remoteDigests, nativeSent, clocks, deferredVersions, wireExtras)
        val target = otherDatabases[identity.orEmpty()] ?: NearbyHistory()
        return copy(database = identity, automatic = false, checkpoint = null, fullVault = identity != null, wireVersions = emptyMap(),
            deferredVersions = target.deferredVersions, wireExtras = target.wireExtras,
            journal = target.journal, journalKey = target.journalKey, received = target.received,
            remoteDigests = target.remoteDigests, clocks = target.clocks, nativeSent = target.nativeSent,
            otherDatabases = otherDatabases - identity.orEmpty() + (database.orEmpty() to previous))
    }
    val reviews get() = if (pending.isEmpty()) queued else pending.mapValues { NearbyRecord(login = it.value) } + queued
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
    val records: List<NearbyRecord> = (entries + returning).map { NearbyRecord(login = it) },
    val readAsset: suspend (NearbyRecord, VaultAttachment) -> ByteArray = { _, _ -> error("Missing asset source") },
    val unavailable: Boolean = false,
    val availableAssets: Map<String, VaultAttachment> = emptyMap(),
) {
    fun selected(mode: NearbyMode) = when (mode) {
        NearbyMode.BOTH -> records
        NearbyMode.SEND -> records.filterNot { it.imported }
        else -> emptyList()
    }
    fun outgoing(mode: NearbyMode) = if (mode == NearbyMode.BOTH && returning.isNotEmpty()) entries + returning else entries
}

internal class NearbyReceived(
    val entries: List<VaultEntry>,
    val skipped: Int,
    val bindings: Map<String, String> = emptyMap(),
    val clocks: Map<String, JsonObject> = emptyMap(),
    val records: List<NearbyRecord> = entries.map { NearbyRecord(login = it) },
    val wireVersions: Map<String, String> = emptyMap(),
    val localAssets: Map<String, VaultAttachment> = emptyMap(),
    val deferredVersions: Map<String, String> = emptyMap(),
    val extras: Map<String, JsonObject> = emptyMap(),
    val readAsset: suspend (VaultAttachment) -> ByteArray = { error("Missing asset") },
)
internal class NearbyChange(val local: NearbyRecord, val remote: NearbyRecord, val conflict: Boolean = false,
    val addition: Boolean = false)
internal class NearbyReview(val peer: NearbyPeer, val added: Int, val skipped: Int, val changes: List<NearbyChange>,
    val installed: List<NearbyRecord> = emptyList())
internal enum class NearbyMode { PAIR, SEND, RECEIVE, BOTH }

internal interface NearbySync {
    suspend fun webRtc(session: RtcSession): Unit = error("RTC unavailable")
    suspend fun revoke(peer: NearbyPeer) {}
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

internal fun VaultEntry.nearbyEligible() = !id.startsWith("nearby-") && simpleNearbyLogin() && customFields.isEmpty() && attachments.isEmpty()

internal fun VaultEntry.simpleNearbyLogin() = (!isDeleted || deletedAtEpochMillis != null) && !isArchived && loginType == VaultEntry.LOGIN_TYPE_PASSWORD &&
    title.isNotBlank() && password.isNotEmpty() && keepassDatabaseId == null && keepassEntryUuid == null &&
    mdbxDatabaseId == null && bitwardenVaultId == null && bitwardenCipherId == null && sourceLabel == "Monica" &&
    !hasAuthenticator && authenticatorKey.isBlank() && passkeyBindings.isBlank() && sshKeyData.isBlank() &&
    boundNoteId == null && legacyBoundNoteId == null && passwordGroupId == null && replicaGroupId == null &&
    ssoRefEntryId == null && legacySsoRefEntryId == null && customFields.size <= 1024 && customFields.none { it.isInternalMonicaField() } && attachments.portableFiles() &&
    linkedApps.isEmpty() && allWebsites.size <= 1 && creditCardNumber.isBlank() && creditCardCVV.isBlank() &&
    creditCardHolder.isBlank() && creditCardExpiry.isBlank() && ssoProvider.isBlank() &&
    wifiMetadata.isBlank() && barcodePayload.isBlank() && bitwardenItemExtras == null && bitwardenLoginExtras == null && bitwardenUriExtras.isEmpty()

// History IDs and trash timestamps belong to the local installation.
internal fun VaultEntry.nearbyContent() = VaultEntry(
    id = "", title = title, username = username, password = password,
    website = allWebsites.firstOrNull().orEmpty(), notes = notes, category = category,
    customFields = customFields.mapIndexed { i, field -> field.copy(id = "", legacyAndroidId = null, sortOrder = i,
        androidBackupMetadata = null, bitwardenFieldMetadata = null) },
    attachments = attachments.portableContent(),
    isFavorite = isFavorite, appPackageName = appPackageName, appName = appName,
    email = email, phone = phone, addressLine = addressLine, city = city, state = state,
    zipCode = zipCode, country = country, isDeleted = isDeleted,
    passwordHistory = passwordHistory.map {
        com.monicapass.kmp.domain.VaultPasswordHistoryEntry("", it.password, it.lastUsedAtEpochMillis)
    }.sortedByDescending { it.lastUsedAtEpochMillis },
)
