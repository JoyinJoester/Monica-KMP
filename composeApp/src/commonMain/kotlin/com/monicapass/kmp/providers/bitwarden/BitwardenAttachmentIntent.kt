package com.monicapass.kmp.providers.bitwarden

import kotlinx.serialization.Serializable

@Serializable
enum class BitwardenAttachmentPhase { PREPARED, ALLOCATING, ALLOCATED, UPLOADING, UPLOADED, VERIFIED }

/** Metadata belongs to the encrypted local vault; the separate payload is exact server ciphertext. */
@Serializable
data class BitwardenAttachmentIntent(
    val id: String,
    val accountBinding: String,
    val cipherId: String,
    val revisionDate: String,
    val cipherSha256: String,
    val encryptedKey: String,
    val encryptedName: String,
    val encryptedSize: Int,
    val encryptedSha256: String,
    val phase: BitwardenAttachmentPhase = BitwardenAttachmentPhase.PREPARED,
    val attachmentId: String? = null,
    val uploadType: Int? = null,
    val cipherHashVersion: Int = 0,
) { override fun toString() = "BitwardenAttachmentIntent(<redacted>)" }

interface BitwardenAttachmentJournal {
    val available: Boolean
    suspend fun prepare(intent: BitwardenAttachmentIntent, ciphertext: ByteArray)
    suspend fun save(intent: BitwardenAttachmentIntent)
    suspend fun load(id: String): BitwardenAttachmentIntent
    suspend fun payload(id: String): ByteArray
}

object UnavailableBitwardenAttachmentJournal : BitwardenAttachmentJournal {
    override val available = false
    override suspend fun prepare(intent: BitwardenAttachmentIntent, ciphertext: ByteArray): Unit = error("Attachment recovery unavailable")
    override suspend fun save(intent: BitwardenAttachmentIntent): Unit = error("Attachment recovery unavailable")
    override suspend fun load(id: String): BitwardenAttachmentIntent = error("Attachment recovery unavailable")
    override suspend fun payload(id: String): ByteArray = error("Attachment recovery unavailable")
}
