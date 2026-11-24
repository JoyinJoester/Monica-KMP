package com.monicapass.kmp.providers.bitwarden

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
enum class BitwardenSteamReplacementPhase { UPLOADING, READY_TO_REMOVE, REMOVING, REMOVED, VERIFIED }

@Serializable
enum class BitwardenSteamRemovalProof { NONE, ACKNOWLEDGED, VERIFIED_ABSENT }

/** The real authorization identity is separate from exact historical payload identities. */
@Serializable
data class BitwardenSteamRestorationBinding(
    val currentSteamId: String,
    val targetSteamId: String,
    val selectedFinalCipherSha256: String,
    val selectedOriginalPlaintextSha256: String,
) {
    override fun toString() = "BitwardenSteamRestorationBinding(<redacted>)"
}

/** Only inside ProviderConnections' encrypted vault. Payload locators contain server ciphertext. */
@Serializable
data class BitwardenSteamReplacementRecord(
    val id: String,
    val accountBinding: String,
    val cipherId: String,
    val originalRevision: String,
    val originalCipherJson: String,
    val originalCipherSha256: String,
    val originalAttachmentId: String,
    val originalEncryptedSize: Int,
    val originalEncryptedSha256: String,
    val originalPlaintextSha256: String,
    val originalPayloadId: String,
    val steamId: String,
    val newPlaintextSha256: String,
    val upload: BitwardenAttachmentIntent,
    val deviceBinding: String,
    val phase: BitwardenSteamReplacementPhase = BitwardenSteamReplacementPhase.UPLOADING,
    val uploadedCipherJson: String? = null,
    val removalProof: BitwardenSteamRemovalProof = BitwardenSteamRemovalProof.NONE,
    val finalCipherJson: String? = null,
    val restoredFromId: String? = null,
    val restoration: BitwardenSteamRestorationBinding? = null,
) {
    override fun toString() = "BitwardenSteamReplacementRecord(<redacted>)"
}

/** prepare must verify both retained ciphertexts before publishing this operation atomically. */
interface BitwardenSteamReplacementJournal {
    val available: Boolean
    suspend fun prepare(record: BitwardenSteamReplacementRecord, originalCiphertext: ByteArray, uploadCiphertext: ByteArray)
    suspend fun save(record: BitwardenSteamReplacementRecord)
    suspend fun load(id: String): BitwardenSteamReplacementRecord
    suspend fun originalPayload(id: String): ByteArray
    suspend fun uploadPayload(id: String): ByteArray
    /** Publish snapshot, final receipt/history and local write-gate release in one vault transaction. */
    suspend fun complete(record: BitwardenSteamReplacementRecord, view: BitwardenVaultView)
}

/** Completed history cannot be used as a pending journal receipt or release a write gate. */
interface BitwardenSteamReplacementHistory {
    val available: Boolean
    suspend fun loadVerified(id: String): BitwardenSteamReplacementRecord
    suspend fun originalPayload(id: String): ByteArray
    suspend fun uploadPayload(id: String): ByteArray
}

data class BitwardenSteamReplacementOutcome(val view: BitwardenVaultView, val record: BitwardenSteamReplacementRecord) {
    override fun toString() = "BitwardenSteamReplacementOutcome(<redacted>)"
}

/** Metadata checks complement service MAC/byte proofs; none authorizes a network operation. */
object BitwardenSteamReplacementPolicy {
    const val MAX_ENCRYPTED_BYTES = 1024 * 1024 + 65
    private val hash = Regex("[0-9a-f]{64}")
    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val nativeId = Regex("[A-Za-z0-9_-]{1,128}")

    fun validate(record: BitwardenSteamReplacementRecord) {
        require(uuid.matches(record.id) && uuid.matches(record.originalPayloadId) && record.id != record.originalPayloadId)
        require(record.restoredFromId == null || uuid.matches(record.restoredFromId) && record.restoredFromId != record.id)
        require((record.restoredFromId != null) == (record.restoration != null))
        require(nativeId.matches(record.cipherId) && nativeId.matches(record.originalAttachmentId))
        require(record.steamId.matches(Regex("7656119[0-9]{10}")))
        record.restoration?.let { restore ->
            require(listOf(restore.currentSteamId, restore.targetSteamId).all { identity ->
                identity.length <= 512 && identity.none(Char::isISOControl) &&
                    (!identity.matches(Regex("7656119[0-9]{10}")) || identity == record.steamId)
            })
            require(hash.matches(restore.selectedFinalCipherSha256) && hash.matches(restore.selectedOriginalPlaintextSha256))
            require(restore.selectedOriginalPlaintextSha256 == record.newPlaintextSha256)
        }
        require(record.originalRevision.isNotBlank() && record.originalRevision.length <= 256)
        require(listOf(record.accountBinding, record.originalCipherSha256, record.originalEncryptedSha256,
            record.originalPlaintextSha256, record.newPlaintextSha256, record.deviceBinding).all(hash::matches))
        require(record.originalEncryptedSize in 65..MAX_ENCRYPTED_BYTES)
        val intent = record.upload
        require(intent.id == record.id && intent.accountBinding == record.accountBinding && intent.cipherId == record.cipherId)
        require(intent.revisionDate == record.originalRevision && intent.cipherHashVersion == 1)
        require(hash.matches(intent.cipherSha256) && hash.matches(intent.encryptedSha256))
        require(intent.encryptedSize in 65..MAX_ENCRYPTED_BYTES && intent.encryptedKey.startsWith("2.") && intent.encryptedName.startsWith("2."))
        require(intent.attachmentId == null || nativeId.matches(intent.attachmentId) && intent.attachmentId != record.originalAttachmentId)
        if (intent.phase >= BitwardenAttachmentPhase.ALLOCATED) require(intent.attachmentId != null &&
            (intent.uploadType in 0..1 || intent.phase == BitwardenAttachmentPhase.VERIFIED && intent.uploadType == null))
        else require(intent.attachmentId == null && intent.uploadType == null)
        val original = document(record.originalCipherJson)
        require(text(original, "id") == record.cipherId && text(original, "revisionDate") == record.originalRevision)
        val old = attachments(original).single { text(it, "id") == record.originalAttachmentId }
        require(text(old, "key")?.startsWith("2.") == true && text(old, "fileName")?.startsWith("2.") == true)
        require(text(old, "size")?.toIntOrNull() == record.originalEncryptedSize)
        if (record.phase != BitwardenSteamReplacementPhase.UPLOADING) {
            require(intent.phase == BitwardenAttachmentPhase.VERIFIED && record.uploadedCipherJson != null)
            require(uploadedMatches(record, document(record.uploadedCipherJson)))
        } else require(record.uploadedCipherJson == null)
        val removed = record.phase in setOf(BitwardenSteamReplacementPhase.REMOVED, BitwardenSteamReplacementPhase.VERIFIED)
        require(removed == (record.removalProof != BitwardenSteamRemovalProof.NONE))
        if (record.phase == BitwardenSteamReplacementPhase.VERIFIED) {
            require(record.finalCipherJson != null && finalMatches(record, document(record.finalCipherJson)))
        } else require(record.finalCipherJson == null)
    }

    fun validateAdvance(previous: BitwardenSteamReplacementRecord, next: BitwardenSteamReplacementRecord) {
        validate(previous); validate(next)
        require(previous.copy(upload = next.upload, phase = next.phase, uploadedCipherJson = next.uploadedCipherJson,
            removalProof = next.removalProof, finalCipherJson = next.finalCipherJson) == next)
        require(previous.upload.copy(phase = next.upload.phase, attachmentId = next.upload.attachmentId,
            uploadType = next.upload.uploadType) == next.upload)
        require(previous.upload.attachmentId == null || previous.upload.attachmentId == next.upload.attachmentId)
        require(previous.upload.uploadType == null || previous.upload.uploadType == next.upload.uploadType)
        if (previous == next) return // An idempotent local publication is not permission to repeat a remote step.
        if (previous.phase == next.phase) {
            require(previous.phase == BitwardenSteamReplacementPhase.UPLOADING)
            require(next.upload.phase == BitwardenAttachmentPhase.VERIFIED || next.upload.phase.ordinal == previous.upload.phase.ordinal + 1)
            return
        }
        val allowed = when (previous.phase) {
            BitwardenSteamReplacementPhase.UPLOADING -> BitwardenSteamReplacementPhase.READY_TO_REMOVE
            BitwardenSteamReplacementPhase.READY_TO_REMOVE -> BitwardenSteamReplacementPhase.REMOVING
            BitwardenSteamReplacementPhase.REMOVING -> BitwardenSteamReplacementPhase.REMOVED
            BitwardenSteamReplacementPhase.REMOVED -> BitwardenSteamReplacementPhase.VERIFIED
            BitwardenSteamReplacementPhase.VERIFIED -> null
        }
        require(next.phase == allowed)
        require(previous.upload == next.upload)
        if (previous.uploadedCipherJson != null) require(previous.uploadedCipherJson == next.uploadedCipherJson)
        if (previous.removalProof != BitwardenSteamRemovalProof.NONE) require(previous.removalProof == next.removalProof)
    }

    fun uploadedMatches(record: BitwardenSteamReplacementRecord, actual: JsonObject): Boolean = checked {
        val id = requireNotNull(record.upload.attachmentId)
        val new = attachments(actual).single { text(it, "id") == id }
        require(matchesUpload(record.upload, new))
        require(equivalent(withoutAttachment(actual, id), document(record.originalCipherJson)))
    }

    fun originalMatches(record: BitwardenSteamReplacementRecord, actual: JsonObject): Boolean = checked {
        require(equivalent(actual, document(record.originalCipherJson)))
        require(text(actual, "revisionDate") == record.originalRevision)
    }

    fun finalMatches(record: BitwardenSteamReplacementRecord, actual: JsonObject): Boolean = checked {
        val uploaded = document(requireNotNull(record.uploadedCipherJson))
        require(uploadedMatches(record, uploaded))
        val id = requireNotNull(record.upload.attachmentId)
        require(matchesUpload(record.upload, attachments(actual).single { text(it, "id") == id }))
        require(attachments(actual).none { text(it, "id") == record.originalAttachmentId })
        require(equivalent(actual, withoutAttachment(uploaded, record.originalAttachmentId)))
    }

    /** Full final state including revision; attachment URLs only transport ciphertext. */
    fun historyFinalMatches(record: BitwardenSteamReplacementRecord, actual: JsonObject): Boolean = checked {
        validate(record)
        require(record.phase == BitwardenSteamReplacementPhase.VERIFIED)
        require(historyComparableCipher(document(requireNotNull(record.finalCipherJson))) == historyComparableCipher(actual))
    }

    fun historyComparableCipher(value: JsonObject): JsonObject = canonical(JsonObject(value +
        ("attachments" to JsonArray(attachments(value).sortedBy { text(it, "id") }.map { JsonObject(it - "url") })))) as JsonObject

    private fun matchesUpload(intent: BitwardenAttachmentIntent, attachment: JsonObject) =
        text(attachment, "key") == intent.encryptedKey && text(attachment, "fileName") == intent.encryptedName &&
            text(attachment, "size")?.toIntOrNull() == intent.encryptedSize

    private fun document(json: String): JsonObject {
        require(json.encodeToByteArray().size <= 2 * 1024 * 1024)
        return Json.parseToJsonElement(json).jsonObject
    }
    private fun text(value: JsonObject, name: String) = (value[name] as? JsonPrimitive)?.contentOrNull
    private fun attachments(value: JsonObject): List<JsonObject> {
        val items = (value["attachments"] as? JsonArray ?: error("Attachments missing")).map { it.jsonObject }
        require(items.size <= 16 && items.all { text(it, "id")?.let(nativeId::matches) == true })
        require(items.map { text(it, "id") }.distinct().size == items.size)
        return items
    }
    private fun withoutAttachment(value: JsonObject, id: String): JsonObject {
        val items = attachments(value)
        require(items.count { text(it, "id") == id } == 1)
        return JsonObject(value + ("attachments" to JsonArray(items.filterNot { text(it, "id") == id })))
    }
    private fun equivalent(first: JsonObject, second: JsonObject): Boolean {
        fun normalized(value: JsonObject) = canonical(JsonObject((value - setOf("revisionDate", "lastKnownRevisionDate")) +
            ("attachments" to JsonArray(attachments(value).sortedBy { text(it, "id") }.map { JsonObject(it - "url") }))))
        return normalized(first) == normalized(second)
    }
    private fun canonical(value: JsonElement): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.entries.sortedBy { it.key }.associate { it.key to canonical(it.value) })
        is JsonArray -> JsonArray(value.map(::canonical))
        else -> value
    }
    private inline fun checked(block: () -> Unit): Boolean = try { block(); true } catch (_: IllegalArgumentException) { false }
        catch (_: IllegalStateException) { false } catch (_: NoSuchElementException) { false }
}
