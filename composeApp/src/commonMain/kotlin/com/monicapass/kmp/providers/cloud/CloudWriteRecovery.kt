package com.monicapass.kmp.providers.cloud

import com.monicapass.kmp.providers.backup.BackupPayloadStore
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
data class CloudWriteIntent(val id: String, val key: CloudFileKey, val previousSha256: String,
    val newSha256: String, val expectedEtag: String, val createdAtEpochMillis: Long) {
    init {
        require(id.matches(Regex("[a-fA-F0-9-]{32,36}")))
        require(previousSha256.matches(Regex("[a-f0-9]{64}")) && newSha256.matches(Regex("[a-f0-9]{64}")))
        require(strongCloudEtag(expectedEtag) && createdAtEpochMillis >= 0)
    }
    override fun toString() = "CloudWriteIntent(<redacted>)"
}

@Serializable
enum class CloudRecoveryStatus { VERIFIED_WRITE, CONFLICT, REVIEWED }

@Serializable
data class CloudRecoveryPoint(val intent: CloudWriteIntent, val status: CloudRecoveryStatus) {
    override fun toString() = "CloudRecoveryPoint(<redacted>)"
}

internal fun strongCloudEtag(value: String?) = value != null && value.length in 3..1024 && value.first() == '"' && value.last() == '"' &&
    value.substring(1, value.lastIndex).none { it <= ' ' || it == '"' || it == '\u007f' }

/** Only an adapter with established provider conditional-write behavior may implement this.
 * A metadata version comparison followed by unconditional PATCH is insufficient.
 * Desktop provider capability verification remains a separate gate.
 */
interface VerifiedCloudConditionalWriter {
    suspend fun replace(key: CloudFileKey, expectedEtag: String, encryptedBytes: ByteArray, ensureActive: () -> Unit): CloudConditionalResult
}

enum class CloudConditionalResult { WRITTEN, CONFLICT, UNCERTAIN }

data class CloudWriteReview(val intent: CloudWriteIntent, val currentSha256: String, val matchesNew: Boolean, val matchesPrevious: Boolean) {
    override fun toString() = "CloudWriteReview(<redacted>)"
}

/** Native ciphertext recovery and durable intent precede conditional provider replacement. */
class CloudKeePassSource(
    private val vault: SecureVaultService,
    private val drive: CloudDrive,
    private val key: CloudFileKey,
    payloads: BackupPayloadStore,
    private val nowMillis: () -> Long,
    private val writer: VerifiedCloudConditionalWriter? = null,
) : KeePassSource {
    private val payloads = payloads.cloudRecovery
    private val generation = vault.sessionGeneration
    private val gate = Mutex()
    private var observed: CloudFileMetadata? = null
    private var observedHash: String? = null
    private var frozen = false
    override val writable get() = writer != null && payloads.available && !frozen && strongCloudEtag(observed?.etag)

    private suspend fun guard() {
        currentCoroutineContext().ensureActive()
        if (!vault.isUnlocked || vault.sessionGeneration != generation) throw CancellationException("Cloud source session revoked")
        if (key.accountIdentity != drive.accountIdentity || vault.getProviderConnections().cloudAccounts.count { it.identity == key.accountIdentity } != 1)
            throw KeePassProviderException(KeePassFailureCode.LOCKED)
    }

    override suspend fun read(): KeePassSourceSnapshot = gate.withLock {
        guard()
        frozen = vault.getProviderConnections().pendingCloudWrites.containsKey(key.identity)
        val value = drive.read(key)
        try {
            guard(); checkRead(value)
            observed = value.metadata; observedHash = value.sha256
            KeePassSourceSnapshot(value.bytes, value.sha256)
        } catch (failure: Exception) { value.bytes.fill(0); throw failure }
    }

    override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String = gate.withLock {
        guard(); ensureActive()
        if (vault.getProviderConnections().pendingCloudWrites.containsKey(key.identity)) {
            frozen = true; throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN)
        }
        val selected = writer ?: throw KeePassProviderException(KeePassFailureCode.READ_ONLY)
        if (!writable) throw KeePassProviderException(KeePassFailureCode.READ_ONLY)
        if (expectedRevision != observedHash || providerSha256(previousBytes) != expectedRevision)
            throw KeePassProviderException(KeePassFailureCode.CONFLICT)
        require(newBytes.size in 1..CloudDrive.MAX_FILE_BYTES)
        val current = drive.read(key)
        try {
            guard(); checkRead(current)
            if (current.metadata != observed || current.sha256 != expectedRevision || !current.bytes.contentEquals(previousBytes))
                throw KeePassProviderException(KeePassFailureCode.CONFLICT)
        } finally { current.bytes.fill(0) }
        guard(); ensureActive()
        val intent = CloudWriteIntent(vault.createEntryId(), key, expectedRevision, providerSha256(newBytes), observed!!.etag!!, nowMillis())
        // The backup is already native KDBX ciphertext; no provider plaintext is written here.
        payloads.create(intent.id, previousBytes)
        val recovered = payloads.read(intent.id)
        try { if (!recovered.contentEquals(previousBytes)) throw KeePassProviderException(KeePassFailureCode.RECOVERY_FAILED) }
        finally { recovered.fill(0) }
        guard(); ensureActive()
        vault.beginCloudWrite(intent, generation)
        frozen = true
        guard(); ensureActive()
        val writeContext = currentCoroutineContext()
        try {
        val result = selected.replace(key, intent.expectedEtag, newBytes) {
            writeContext.ensureActive()
            if (!vault.isUnlocked || vault.sessionGeneration != generation) throw CancellationException("Cloud write revoked")
            ensureActive()
        }
        guard()
        when (result) {
            CloudConditionalResult.CONFLICT -> {
                vault.finishCloudWrite(intent, CloudRecoveryStatus.CONFLICT, generation)
                frozen = false
                throw KeePassProviderException(KeePassFailureCode.CONFLICT)
            }
            CloudConditionalResult.UNCERTAIN -> throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN)
            CloudConditionalResult.WRITTEN -> {
                // A successful status is not enough: verify the returned source ciphertext.
                val read = drive.read(key)
                try {
                    guard(); checkRead(read)
                    if (read.sha256 != intent.newSha256 || !read.bytes.contentEquals(newBytes)) throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN)
                    vault.finishCloudWrite(intent, CloudRecoveryStatus.VERIFIED_WRITE, generation)
                    observed = read.metadata; observedHash = read.sha256; frozen = false
                    read.sha256
                } finally { read.bytes.fill(0) }
            }
        }
        } catch (failure: CancellationException) { throw failure }
        catch (failure: KeePassProviderException) {
            if (!frozen && failure.code == KeePassFailureCode.CONFLICT) throw failure
            throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN)
        }
        catch (_: Exception) { throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN) }
    }

    /** Reads only. It never clears a marker or retries an upload. */
    suspend fun reviewPending(): CloudWriteReview? = gate.withLock {
        guard()
        val intent = vault.getProviderConnections().pendingCloudWrites[key.identity] ?: return@withLock null
        val recovered = payloads.read(intent.id)
        try { if (providerSha256(recovered) != intent.previousSha256) throw KeePassProviderException(KeePassFailureCode.RECOVERY_FAILED) }
        finally { recovered.fill(0) }
        val read = drive.read(key)
        try {
            guard(); checkRead(read)
            CloudWriteReview(intent, read.sha256, read.sha256 == intent.newSha256, read.sha256 == intent.previousSha256)
        } finally { read.bytes.fill(0) }
    }

    /** Call only after the user has reviewed the exact result. Retains the recovery point. */
    suspend fun acknowledge(review: CloudWriteReview): Unit = gate.withLock {
        guard()
        if (review.intent.key != key || vault.getProviderConnections().pendingCloudWrites[key.identity] != review.intent)
            throw KeePassProviderException(KeePassFailureCode.CONFLICT)
        val read = drive.read(key)
        try {
            guard(); checkRead(read)
            if (read.sha256 != review.currentSha256) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
            vault.finishCloudWrite(review.intent, CloudRecoveryStatus.REVIEWED, generation)
            observed = read.metadata; observedHash = read.sha256; frozen = false
        } finally { read.bytes.fill(0) }
    }

    private suspend fun checkRead(read: CloudFileRead) {
        if (read.metadata.key != key || read.metadata.kind != CloudFileKind.FILE || read.metadata.sizeBytes != read.bytes.size.toLong() ||
            read.bytes.size !in 1..CloudDrive.MAX_FILE_BYTES || providerSha256(read.bytes) != read.sha256)
            throw KeePassProviderException(KeePassFailureCode.CONFLICT)
    }
}
