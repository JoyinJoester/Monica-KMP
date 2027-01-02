package com.monicapass.kmp.vault

import com.monicapass.kmp.exchange.isExportableBitwardenItem
import com.monicapass.kmp.exchange.isExportableSshKey
import com.monicapass.kmp.exchange.BitwardenExportReview
import com.monicapass.kmp.exchange.bitwardenLoginData
import com.monicapass.kmp.exchange.isExportableLogin
import com.monicapass.kmp.providers.applyUpdate
import com.monicapass.kmp.providers.ProviderConnectionPendingWriteException
import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.withoutConnection

import com.monicapass.kmp.domain.localPasswordProjectIdentity
import com.monicapass.kmp.domain.localSteamAccounts
import com.monicapass.kmp.domain.isLocalSteamCategory
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.domain.generateSecurePassword
import com.monicapass.kmp.domain.generateSecureToken
import com.monicapass.kmp.domain.generateSecurePassphrase
import com.monicapass.kmp.domain.VaultAttachmentBlob
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.PreparedLocalWalletCopy
import com.monicapass.kmp.domain.EmbeddedWalletAssetRequirement
import com.monicapass.kmp.domain.planLocalWalletCopy
import com.monicapass.kmp.domain.completedSnapshot
import com.monicapass.kmp.domain.embeddedWalletAssetRequirements
import com.monicapass.kmp.domain.resolveEmbeddedWalletAttachment
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.exchange.TransferBlocked
import com.monicapass.kmp.exchange.TransferIssue
import com.monicapass.kmp.exchange.checkImportLinks
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.exchange.MdbxMigrationBundleCodec
import com.monicapass.kmp.exchange.MonicaAndroidMigrationCodec
import com.monicapass.kmp.exchange.MonicaAndroidMigrationResult
import com.monicapass.kmp.exchange.MonicaMigrationPreview
import com.monicapass.kmp.exchange.MonicaMigrationSkippedItem
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import com.monicapass.kmp.nearby.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

sealed interface VaultCreateResult {
    data object Success : VaultCreateResult
    data object AlreadyExists : VaultCreateResult
    data class InvalidPassword(val minimumLength: Int) : VaultCreateResult
    data class StorageFailure(val message: String) : VaultCreateResult
}

sealed interface VaultOpenResult {
    data object Success : VaultOpenResult
    data object Missing : VaultOpenResult
    data object InvalidCredentials : VaultOpenResult
    data class Corrupted(val message: String) : VaultOpenResult
    data class StorageFailure(val message: String) : VaultOpenResult
}

sealed interface VaultRestoreResult {
    data object Success : VaultRestoreResult
    data object InvalidCredentials : VaultRestoreResult
    data class Corrupted(val message: String) : VaultRestoreResult
    data class StorageFailure(val message: String, val reviewRequired: Boolean = false) : VaultRestoreResult
}

// Some providers journal an operation independently of the shared pending-write marker.
internal val ProviderConnections.blocksVaultRestore: Boolean
    get() = bitwardenOutbox.isNotEmpty() || pendingWrites.isNotEmpty() || pendingWebDavWrites.isNotEmpty() ||
        pendingBitwardenAttachments.isNotEmpty() || pendingBitwardenAccountSecurity.isNotEmpty() ||
        pendingBitwardenSteamReplacements.isNotEmpty() || pendingCloudWrites.isNotEmpty() || pendingCloudFolders.isNotEmpty() ||
        bitwarden.any { it.account.requiresReconciliation || it.account.securityOperationId != null }

data class VaultSessionSnapshot(val generation: Long, val entries: List<VaultEntry>)

private data class VaultSessionAccess(val generation: Long = 0L, val unlocked: Boolean = false)

internal class PasskeyMutation<T>(val record: VaultPasskey, val result: T)

class SecureVaultService(
    private val storage: VaultStorage,
    private val crypto: VaultCrypto,
    private val attachmentStorage: AttachmentBlobStorage = UnavailableAttachmentBlobStorage,
    private val workerContext: CoroutineContext = EmptyCoroutineContext,
) {
    internal val rtcWriter = Mutex()
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val protection = VaultKeyProtection(crypto)
    private var sessionKey: ByteArray? = null
    private var currentFile: VaultFile? = null
    private var snapshot = VaultSnapshot()
    private val sessionAccess = MutableStateFlow(VaultSessionAccess())
    private data class AttachmentDraft(val itemId: String, val generation: Long, var saveAttempted: Boolean = false)
    private val attachmentDrafts = mutableMapOf<String, AttachmentDraft>()

    val sessionGeneration: Long get() = sessionAccess.value.generation

    val isUnlocked: Boolean
        get() = sessionAccess.value.unlocked

    /** Seals only bounded native-operation identity metadata. Native credentials,
     * drafts and attachment bytes must never be passed to this service. No native
     * call is made while the local vault mutex is held. */
    suspend fun sealNativeOperationIdentity(scope: String, plaintext: ByteArray, expectedGeneration: Long): ByteArray = withVaultLock {
        require(scope.length in 1..8192 && plaintext.size in 1..64 * 1024)
        val access = sessionAccess.value
        if (!access.unlocked || access.generation != expectedGeneration) throw VaultLockedException()
        val key = sessionKey ?: throw VaultLockedException()
        val encrypted = crypto.encrypt(key, plaintext, ("monica-native-operation-identity-v1:" + scope).encodeToByteArray())
        try {
            require(encrypted.nonce.size == 12)
            if (sessionAccess.value != access) throw VaultLockedException()
            byteArrayOf(1) + encrypted.nonce + encrypted.ciphertext
        } finally { crypto.clear(encrypted.nonce); crypto.clear(encrypted.ciphertext) }
    }

    suspend fun openNativeOperationIdentity(scope: String, encoded: ByteArray, expectedGeneration: Long): ByteArray = withVaultLock {
        require(scope.length in 1..8192 && encoded.size in 30..64 * 1024 && encoded[0] == 1.toByte())
        val access = sessionAccess.value
        if (!access.unlocked || access.generation != expectedGeneration) throw VaultLockedException()
        val key = sessionKey ?: throw VaultLockedException()
        val encrypted = EncryptedPayload(encoded.copyOfRange(1, 13), encoded.copyOfRange(13, encoded.size))
        try {
            val plaintext = crypto.decrypt(key, encrypted, ("monica-native-operation-identity-v1:" + scope).encodeToByteArray())
            if (sessionAccess.value != access) { crypto.clear(plaintext); throw VaultLockedException() }
            plaintext
        } finally { crypto.clear(encrypted.nonce); crypto.clear(encrypted.ciphertext) }
    }

    /** Revokes UI and platform access immediately, even while storage or KDF work is running. */
    fun invalidateSessionAccess() {
        sessionAccess.update { VaultSessionAccess(generation = it.generation + 1L) }
    }

    /** Wait behind in-flight storage work before a locked desktop process can retire. */
    internal suspend fun isLockCleanupComplete(): Boolean = withVaultLock { !isUnlocked && sessionKey == null }

    suspend fun readAutofillSnapshot(): VaultSessionSnapshot? = withVaultLock withLock@{
        val access = sessionAccess.value
        if (!access.unlocked) null else VaultSessionSnapshot(access.generation, snapshot.entries.toList())
    }

    /** The action must be short and must not call back into this service. */
    suspend fun publishIfSessionCurrent(generation: Long, action: () -> Unit): Boolean = mutex.withLock {
        val access = sessionAccess.value
        if (!access.unlocked || access.generation != generation) return@withLock false
        action()
        true
    }

    /** Final publication for an Android provider selection; a changed account, pending operation
     * or forgotten connection revokes a result even when the local vault stayed unlocked. */
    internal suspend fun publishProviderAutofillIfCurrent(generation: Long,
        connections: com.monicapass.kmp.providers.ProviderConnections, action: () -> Unit): Boolean = mutex.withLock {
        val access = sessionAccess.value
        if (!access.unlocked || access.generation != generation || snapshot.providerConnections != connections) return@withLock false
        action()
        true
    }

    suspend fun hasVault(): Boolean = withVaultLock { storage.exists() }

    private suspend fun <T> withVaultLock(block: suspend () -> T): T = withContext(workerContext) {
        mutex.withLock { block() }
    }

    /** Verifies a password without replacing or clearing the current unlocked session. */
    suspend fun verifyMasterPassword(masterPassword: String): Boolean = withVaultLock withLock@{
        val encoded = storage.read() ?: return@withLock false
        val file = runCatching { VaultFileCodec.decode(encoded) }.getOrNull() ?: return@withLock false
        val passwordChars = masterPassword.toCharArray()
        val derivedKey = try {
            protection.derive(file, passwordChars)
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            return@withLock false
        } finally {
            passwordChars.fill('\u0000')
        }
        try {
            val vaultKey = protection.unwrap(file, derivedKey)
            try {
                if (vaultKey.size != KEY_BYTES) return@withLock false
                decryptSnapshot(vaultKey, file.encryptedSnapshot)
                true
            } finally {
                crypto.clear(vaultKey)
            }
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            false
        } finally {
            crypto.clear(derivedKey)
        }
    }

    /** Rewraps the same vault key; entries and attachment encryption remain intact. */
    suspend fun changeMasterPassword(oldPassword: String, newPassword: String) = withVaultLock {
        val access = sessionAccess.value
        val vaultKey = requireUnlocked()
        require(isValidMasterPassword(newPassword)) { "Master password must contain at least $MIN_MASTER_PASSWORD_LENGTH characters" }
        val file = checkNotNull(currentFile)
        val oldChars = oldPassword.toCharArray()
        val oldKey = try { protection.derive(file, oldChars) } finally { oldChars.fill('\u0000') }
        try {
            val candidate = try { protection.unwrap(file, oldKey) }
                catch (failure: CancellationException) { throw failure }
                catch (_: Exception) { throw IllegalArgumentException("Incorrect master password") }
            try { require(candidate.contentEquals(vaultKey)) { "Incorrect master password" } } finally { crypto.clear(candidate) }
        } finally { crypto.clear(oldKey) }
        val updated = protection.rewrap(file, vaultKey, newPassword, force = true)
        currentCoroutineContext().ensureActive()
        checkSessionUnchanged(access)
        writeFilePreservingObservedCommit(updated, snapshot, access)
    }

    suspend fun getRecoveryQuestions() = recoveryMetadata().questions

    internal suspend fun recoveryMetadata(): RecoveryMetadata = withVaultLock {
        if (storage is VaultRecoveryQuestionReader) return@withVaultLock storage.readRecoveryMetadata()
        val bytes = storage.read() ?: return@withVaultLock RecoveryMetadata()
        try { VaultFileCodec.recoveryMetadata(bytes) } finally { crypto.clear(bytes) }
    }

    suspend fun setRecoveryQuestions(questions: com.monicapass.kmp.domain.VaultRecoveryQuestions, answer1: String, answer2: String) = withVaultLock {
        val vaultKey = requireUnlocked()
        val access = sessionAccess.value
        questions.validate()
        val file = checkNotNull(currentFile)
        check(file.keyRecovery == null)
        val answers = recoveryAnswerChars(answer1, answer2)
        val salt = crypto.randomBytes(SALT_BYTES)
        val iterations = crypto.defaultKdfIterations
        val key = try { crypto.deriveKey(answers, salt, iterations) } finally { answers.fill('\u0000') }
        try {
            val recovery = VaultQuestionEnvelope(questions, iterations, salt,
                crypto.encrypt(key, vaultKey, recoveryAad(questions, iterations)))
            checkSessionUnchanged(access)
            writeFilePreservingObservedCommit(file.copy(questionRecovery = recovery), snapshot, access)
        } finally { crypto.clear(key) }
    }

    internal class PendingRecoveryKey internal constructor(val code: String, val generation: Long) {
        fun matches(input: String) = normalizeRecoveryKey(input) == normalizeRecoveryKey(code)
    }

    internal fun generateRecoveryKey(): PendingRecoveryKey {
        val access = sessionAccess.value
        if (!access.unlocked) throw VaultLockedException()
        val bytes = crypto.randomBytes(KEY_BYTES)
        return try {
            PendingRecoveryKey(bytes.toHexString().uppercase().chunked(8).joinToString("-"), access.generation)
        } finally { crypto.clear(bytes) }
    }

    internal suspend fun activateRecoveryKey(pending: PendingRecoveryKey, confirmation: String, password: String): Boolean = withVaultLock {
        val access = sessionAccess.value
        val vaultKey = requireUnlocked()
        val file = checkNotNull(currentFile)
        if (access.generation != pending.generation || !pending.matches(confirmation)) return@withVaultLock false
        val chars = password.toCharArray()
        val derived = try { protection.derive(file, chars) } finally { chars.fill(Char.MIN_VALUE) }
        val proof = try { protection.unwrap(file, derived) }
            catch (_: VaultAuthenticationException) { return@withVaultLock false }
            finally { crypto.clear(derived) }
        try { check(proof.contentEquals(vaultKey)) } finally { crypto.clear(proof) }
        val key = recoveryWrappingKey(pending.code) ?: return@withVaultLock false
        val wrapped = try { crypto.encrypt(key, vaultKey, recoveryKeyAad()) } finally { crypto.clear(key) }
        val updated = file.copy(keyRecovery = wrapped, questionRecovery = null)
        val verified = checkNotNull(decryptRecoveryKey(updated, confirmation, null))
        try { check(verified.contentEquals(vaultKey)) } finally { crypto.clear(verified) }
        currentCoroutineContext().ensureActive()
        checkSessionUnchanged(access)
        writeFilePreservingObservedCommit(updated, snapshot, access)
        true
    }

    private fun recoveryKeyAad() = "MONICA-KMP|LOCAL-RECOVERY|3|HKDF-SHA256|AES-256-GCM".encodeToByteArray()

    private fun recoveryWrappingKey(code: String): ByteArray? {
        val normalized = normalizeRecoveryKey(code)
        if (normalized.length != 64 || normalized.any { it !in "0123456789ABCDEF" }) return null
        val secret = normalized.hexToByteArray()
        return try { crypto.hkdfSha256(secret, ByteArray(32), recoveryKeyAad()) } finally { crypto.clear(secret) }
    }

    suspend fun verifyRecoveryAnswers(answer1: String, answer2: String?): Boolean = withVaultLock {
        val encoded = storage.read() ?: return@withVaultLock false
        try {
            val file = VaultFileCodec.decode(encoded)
            val key = decryptRecoveryKey(file, answer1, answer2) ?: return@withVaultLock false
            try { decryptSnapshot(key, file.encryptedSnapshot); true } finally { crypto.clear(key) }
        } finally { crypto.clear(encoded) }
    }

    suspend fun recoverMasterPassword(answer1: String, answer2: String?, newPassword: String): Boolean {
        val requested = sessionAccess.value
        return withVaultLock {
            checkSessionUnchanged(requested)
            require(!requested.unlocked && isValidMasterPassword(newPassword))
            val encoded = storage.read() ?: return@withVaultLock false
            try {
                val file = VaultFileCodec.decode(encoded)
                val vaultKey = decryptRecoveryKey(file, answer1, answer2) ?: return@withVaultLock false
                try {
                    // Authenticate the whole vault before replacing any wrapper.
                    decryptSnapshot(vaultKey, file.encryptedSnapshot)
                    val updated = protection.rewrap(file, vaultKey, newPassword, force = true)
                    currentCoroutineContext().ensureActive()
                    checkSessionUnchanged(requested)
                    val replacement = VaultFileCodec.encode(updated)
                    try { storage.writeIfUnchanged(replacement, encoded) } finally { crypto.clear(replacement) }
                    checkSessionUnchanged(requested)
                    // The password screen remains locked after reset, as on Android.
                    true
                } finally { crypto.clear(vaultKey) }
            } finally { crypto.clear(encoded) }
        }
    }

    private fun recoveryAnswerChars(first: String, second: String): CharArray {
        val a = first.trim().lowercase()
        val b = second.trim().lowercase()
        require(a.isNotBlank() && b.isNotBlank() && a.length <= 4096 && b.length <= 4096)
        return "${a.length}:$a${b.length}:$b".toCharArray()
    }

    private fun recoveryAad(questions: com.monicapass.kmp.domain.VaultRecoveryQuestions, iterations: Int): ByteArray =
        ("MONICA-KMP|RECOVERY|1|$iterations|" + json.encodeToString(questions)).encodeToByteArray()

    private fun decryptRecoveryKey(file: VaultFile, answer1: String, answer2: String?): ByteArray? {
        if (answer2 == null) {
            val wrapped = file.keyRecovery ?: return null
            val key = recoveryWrappingKey(answer1) ?: return null
            return try { crypto.decrypt(key, wrapped, recoveryKeyAad()) }
            catch (_: VaultAuthenticationException) { null } finally { crypto.clear(key) }
        }
        val envelope = file.questionRecovery ?: return null
        val chars = recoveryAnswerChars(answer1, answer2)
        val key = try { crypto.deriveKey(chars, envelope.salt, envelope.iterations) } finally { chars.fill('\u0000') }
        return try {
            crypto.decrypt(key, envelope.wrappedKey, recoveryAad(envelope.questions, envelope.iterations)).also { require(it.size == KEY_BYTES) }
        } catch (_: VaultAuthenticationException) { null } finally { crypto.clear(key) }
    }

    suspend fun exportEncryptedBackup(omitAutomaticBackupState: Boolean = false): ByteArray {
        val access = sessionAccess.value
        return withVaultLock { exportEncryptedBackupLocked(access, omitAutomaticBackupState) }
    }

    /** Local rollback files must not expose the portable password wrapper. */
    internal suspend fun localRecoveryBackup(): ByteArray {
        val access = sessionAccess.value
        return withVaultLock { exportEncryptedBackupLocked(access, wrapping = checkNotNull(currentFile)) }
    }

    suspend fun folderBackupInfo() = withVaultLock { requireUnlocked(); snapshot.folderBackup to snapshot.folderContentRevision }

    suspend fun previewFolderBackup(bytes: ByteArray, password: String): Pair<Long, Int> = withVaultLock {
        val access = sessionAccess.value; requireUnlocked()
        val bundle = VaultBackupBundleCodec.decode(bytes) ?: throw VaultFormatException("Complete backup required")
        try {
            val file = VaultFileCodec.decode(bundle.vaultBytes)
            val chars = password.toCharArray()
            val derived = try { protection.derive(file, chars) } finally { chars.fill('\u0000') }
            val key = try { protection.unwrap(file, derived) } finally { crypto.clear(derived) }
            try {
                val contents = decryptSnapshot(key, file.encryptedSnapshot)
                val needed = (contents.entries.flatMap { it.attachments } + contents.secureItems.flatMap { it.attachments } +
                    contents.noteDrafts.flatMap { it.item.attachments }).filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }.map { it.id }.toSet()
                require(needed == bundle.attachmentBlobs.keys)
                for (id in needed) { maintenanceGuard(access); crypto.clear(decryptAttachmentContent(bundle.attachmentBlobs.getValue(id), id, key)) }
                maintenanceGuard(access)
                snapshot.folderContentRevision to (contents.entries.size + contents.secureItems.size + contents.passkeys.size)
            } finally { crypto.clear(key) }
        } finally { clearMaintenanceBundle(bundle) }
    }

    suspend fun createFolderBackupWrap(password: String, generation: Long) = withVaultLock {
        require(password.length >= 8 && isValidMasterPassword(password))
        require(sessionGeneration == generation)
        val key = requireUnlocked()
        val current = checkNotNull(currentFile)
        val wrapped = protection.portableWrap(password, key, current.encryptedSnapshot,
            maxOf(current.iterations, crypto.defaultKdfIterations))
        com.monicapass.kmp.providers.backup.FolderBackupWrap(wrapped.iterations, wrapped.salt.toHex(),
            wrapped.wrappedKey.nonce.toHex(), wrapped.wrappedKey.ciphertext.toHex())
    }

    suspend fun saveFolderBackupConfig(expected: com.monicapass.kmp.providers.backup.FolderBackupConfig,
        next: com.monicapass.kmp.providers.backup.FolderBackupConfig, generation: Long) = withVaultLock {
        check(sessionGeneration == generation && snapshot.folderBackup == expected); requireUnlocked()
        persist(snapshot.copy(revision = snapshot.revision + 1, folderBackup = next))
    }

    suspend fun exportFolderBackup(expected: com.monicapass.kmp.providers.backup.FolderBackupConfig, generation: Long): Pair<Long, ByteArray> = withVaultLock {
        check(sessionGeneration == generation && snapshot.folderBackup == expected)
        val wrap = checkNotNull(expected.wrapping)
        fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val file = VaultFile(wrap.iterations, bytes(wrap.salt),
            EncryptedPayload(bytes(wrap.nonce), bytes(wrap.ciphertext)), checkNotNull(currentFile).encryptedSnapshot)
        snapshot.folderContentRevision to exportEncryptedBackupLocked(sessionAccess.value, true, wrapping = file)
    }

    private suspend fun exportEncryptedBackupLocked(access: VaultSessionAccess, omitAutomaticBackupState: Boolean = false, value: VaultSnapshot = snapshot,
        wrapping: VaultFile? = null): ByteArray {
        val context = currentCoroutineContext()
        checkSessionUnchanged(access)
        val key = requireUnlocked()
        checkObservedPasskeyFile()
        context.ensureActive(); checkSessionUnchanged(access)
        val file = wrapping ?: protection.forExport(checkNotNull(currentFile), key)
        val encoded = if (value.nearbyPeer != null || value.nearbyDevices.isNotEmpty() || value !== snapshot || omitAutomaticBackupState || value.automaticBackup != com.monicapass.kmp.providers.backup.AutomaticBackupConfig() ||
            value.folderBackup != com.monicapass.kmp.providers.backup.FolderBackupConfig()) {
            VaultFileCodec.encode(file.copy(encryptedSnapshot = encryptSnapshot(key,
                value.copy(nearbyPeer = null, nearbyDevices = emptyList(), automaticBackup = com.monicapass.kmp.providers.backup.AutomaticBackupConfig(),
                    folderBackup = com.monicapass.kmp.providers.backup.FolderBackupConfig()))))
        } else VaultFileCodec.encode(file)
        val localAttachments = linkedMapOf<String, ByteArray>()
        var result: ByteArray? = null
        return try {
            val required = (value.entries.flatMap { it.attachments } + value.secureItems.flatMap { it.attachments } + value.noteDrafts.flatMap { it.item.attachments })
                .filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }.map { it.id }.distinct()
            for (id in required) {
                context.ensureActive(); checkSessionUnchanged(access)
                val blob = attachmentStorage.read(id) ?: error("Attachment content is missing: $id")
                localAttachments[id] = blob
                context.ensureActive(); checkSessionUnchanged(access)
                // A complete backup must actually be recoverable, including each encrypted blob.
                crypto.clear(decryptAttachmentContent(blob, id, key))
            }
            result = VaultBackupBundleCodec.encode(VaultBackupBundle(encoded, localAttachments))
            checkObservedPasskeyFile()
            context.ensureActive(); checkSessionUnchanged(access)
            result
        } catch (failure: Throwable) {
            result?.let(crypto::clear)
            throw failure
        } finally {
            crypto.clear(encoded)
            localAttachments.values.forEach(crypto::clear)
        }
    }


    private fun maintenanceRecords(value: VaultSnapshot = snapshot) = maintenanceRecords(value.entries, value.secureItems,
        value.categories, value.passkeys, value.noteDrafts.mapTo(hashSetOf()) { it.item.id })

    private suspend fun maintenanceGuard(access: VaultSessionAccess) {
        currentCoroutineContext().ensureActive(); checkSessionUnchanged(access); requireUnlocked()
        checkObservedPasskeyFile()
        currentCoroutineContext().ensureActive(); checkSessionUnchanged(access)
    }

    private fun strictMaintenanceSnapshot(file: VaultFile): VaultSnapshot {
        val bytes = crypto.decrypt(requireUnlocked(), file.encryptedSnapshot, snapshotAad())
        return try { maintenanceJson.decodeFromString<VaultSnapshot>(bytes.decodeToString()) }
        finally { crypto.clear(bytes) }
    }

    private fun maintenanceHash(bytes: ByteArray): String {
        val digest = crypto.sha256(bytes)
        return try { digest.toHex() } finally { crypto.clear(digest) }
    }

    private fun maintenanceHash(record: MaintenanceRecord): String {
        val bytes = record.value.toString().encodeToByteArray()
        return try { maintenanceHash(bytes) } finally { crypto.clear(bytes) }
    }

    private suspend fun readMaintenanceBundle(bytes: ByteArray, access: VaultSessionAccess): Pair<VaultSnapshot, VaultBackupBundle> {
        val bundle = VaultBackupBundleCodec.decode(bytes) ?: error("Complete encrypted bundle required")
        try {
            val value = strictMaintenanceSnapshot(VaultFileCodec.decode(bundle.vaultBytes))
            val attachments = (value.entries.flatMap { it.attachments } + value.secureItems.flatMap { it.attachments } + value.noteDrafts.flatMap { it.item.attachments })
                .filter { it.source == VaultAttachment.SOURCE_LOCAL }
            require(attachments.groupBy { it.id }.values.all { values -> values.distinct().size == 1 }) { "Ambiguous attachment identity" }
            require(bundle.attachmentBlobs.keys == attachments.mapTo(hashSetOf()) { it.id }) { "Incomplete attachment set" }
            for ((id, blob) in bundle.attachmentBlobs) {
                currentCoroutineContext().ensureActive(); checkSessionUnchanged(access)
                crypto.clear(decryptAttachmentContent(blob, id, requireUnlocked()))
            }
            return value to bundle
        } catch (failure: Throwable) { clearMaintenanceBundle(bundle); throw failure }
    }

    private fun clearMaintenanceBundle(bundle: VaultBackupBundle) {
        crypto.clear(bundle.vaultBytes); bundle.attachmentBlobs.values.forEach(crypto::clear)
    }

    private fun applyMaintenanceRecords(values: Map<String, MaintenanceRecord>): VaultSnapshot = snapshot.copy(
        revision = snapshot.revision + 1,
        entries = values.values.filter { it.key.startsWith("password:") }.map { maintenanceJson.decodeFromJsonElement<VaultEntry>(it.value) },
        secureItems = values.values.filter { it.key.startsWith("item:") }.map { maintenanceJson.decodeFromJsonElement<VaultSecureItem>(it.value) },
        categories = values.values.filter { it.key.startsWith("category:") }.map { maintenanceJson.decodeFromJsonElement<VaultCategory>(it.value) },
    )

    /** Same-key snapshots are portable between devices initialized from the same vault backup. */
    suspend fun exportSyncVersion(): ByteArray = withVaultLock {
        val access = sessionAccess.value; maintenanceGuard(access)
        strictMaintenanceSnapshot(checkNotNull(currentFile)) // Future fields must not disappear silently.
        val supported = maintenanceRecords().filterValues { it.supported }
        validateMaintenanceReferences(supported)
        val content = applyMaintenanceRecords(supported)
        val portable = VaultSnapshot(entries = content.entries.map { it.copy(attachments = it.attachments.map { a -> a.copy(localPath = null) }) },
            secureItems = content.secureItems.map { item -> item.copy(
                imageReferences = item.imageReferences.map { ref -> item.attachments.firstOrNull { it.localPath == ref }?.id ?: ref },
                attachments = item.attachments.map { a -> a.copy(localPath = null) }) }, categories = content.categories)
        exportEncryptedBackupLocked(access, true, portable)
    }

    suspend fun previewSyncVersion(bytes: ByteArray): VaultSyncReview = withVaultLock {
        val access = sessionAccess.value; maintenanceGuard(access)
        strictMaintenanceSnapshot(checkNotNull(currentFile))
        val (incoming, bundle) = readMaintenanceBundle(bytes, access)
        try {
            maintenanceGuard(access)
            syncReview(maintenanceRecords(), maintenanceRecords(incoming), access.generation, snapshot.revision, maintenanceHash(bytes))
        } finally { clearMaintenanceBundle(bundle) }
    }

    private suspend fun saveMaintenanceRecovery(operation: String, next: VaultSnapshot, changed: Set<String>,
        payloads: com.monicapass.kmp.providers.backup.BackupPayloadStore, now: Long, access: VaultSessionAccess, before: VaultSnapshot = snapshot): VaultMaintenanceRecovery {
        require(payloads.available && now >= 0)
        val bytes = exportEncryptedBackupLocked(access, value = before, wrapping = checkNotNull(currentFile))
        try {
            val id = createEntryId()
            maintenanceGuard(access)
            payloads.create(id, bytes)
            val stored = payloads.read(id)
            try {
                require(stored.contentEquals(bytes)) { "Recovery point differs from the original" }
                val (_, bundle) = readMaintenanceBundle(stored, access)
                clearMaintenanceBundle(bundle)
            } finally { crypto.clear(stored) }
            maintenanceGuard(access)
            val after = maintenanceRecords(next)
            return VaultMaintenanceRecovery(id, operation, now, maintenanceHash(bytes), changed.associateWith { key -> after[key]?.let(::maintenanceHash) ?: "absent" })
        } finally { crypto.clear(bytes) }
    }

    suspend fun applySyncVersion(bytes: ByteArray, review: VaultSyncReview, useRemote: Set<String>,
        payloads: com.monicapass.kmp.providers.backup.BackupPayloadStore, now: Long) = withVaultLock {
        val access = sessionAccess.value; maintenanceGuard(access)
        require(review.generation == access.generation && review.revision == snapshot.revision) { "Preview is stale" }
        strictMaintenanceSnapshot(checkNotNull(currentFile))
        val (incoming, bundle) = readMaintenanceBundle(bytes, access)
        try {
            val current = maintenanceRecords(); val remote = maintenanceRecords(incoming)
            require(review == syncReview(current, remote, access.generation, snapshot.revision, maintenanceHash(bytes))) { "Preview changed" }
            require(useRemote.isNotEmpty() && useRemote.all { key -> review.rows.any { it.key == key } })
            val values = current + remote.filterKeys { it in useRemote }
            validateMaintenanceReferences(values)
            val needed = useRemote.flatMap { remote.getValue(it).attachments }.distinctBy { it.id }
            val missing = mutableListOf<String>()
            // Check all collisions before creating a recovery point or writing any blob.
            for (attachment in needed) {
                val existing = attachmentStorage.read(attachment.id)
                try {
                    if (existing == null) missing += attachment.id
                    else require(existing.contentEquals(bundle.attachmentBlobs.getValue(attachment.id))) { "Attachment identity conflicts" }
                } finally { existing?.let(crypto::clear) }
            }
            val next = applyMaintenanceRecords(values)
            val recovery = saveMaintenanceRecovery("sync", next, useRemote, payloads, now, access)
            for (id in missing) {
                maintenanceGuard(access)
                attachmentStorage.create(id, bundle.attachmentBlobs.getValue(id))
            }
            persist(next.copy(maintenanceRecovery = snapshot.maintenanceRecovery + recovery)) { maintenanceGuard(access) }
            recovery
        } finally { clearMaintenanceBundle(bundle) }
    }

    suspend fun previewDeduplication(): VaultDedupReview = withVaultLock {
        val access = sessionAccess.value; maintenanceGuard(access)
        strictMaintenanceSnapshot(checkNotNull(currentFile))
        require(snapshot.entries.size <= 10_000) { "Analysis is limited to 10000 password projects" }
        dedupReview(snapshot.entries, maintenanceRecords(), access.generation, snapshot.revision).also { maintenanceGuard(access) }
    }

    suspend fun applyDeduplication(review: VaultDedupReview, selected: Set<String>,
        payloads: com.monicapass.kmp.providers.backup.BackupPayloadStore, now: Long) = withVaultLock {
        val access = sessionAccess.value; maintenanceGuard(access)
        strictMaintenanceSnapshot(checkNotNull(currentFile))
        require(review == dedupReview(snapshot.entries, maintenanceRecords(), access.generation, snapshot.revision)) { "Preview is stale" }
        require(selected.isNotEmpty() && selected.all { key -> review.rows.any { it.key == key } })
        val next = snapshot.copy(revision = snapshot.revision + 1, entries = snapshot.entries.map {
            if ("password:${it.id}" in selected) it.copy(isDeleted = true, deletedAtEpochMillis = now, updatedAtEpochMillis = now) else it
        })
        val recovery = saveMaintenanceRecovery("dedup", next, selected, payloads, now, access)
        persist(next.copy(maintenanceRecovery = snapshot.maintenanceRecovery + recovery)) { maintenanceGuard(access) }
        recovery
    }

    suspend fun getMaintenanceRecovery(): List<VaultMaintenanceRecovery> = withVaultLock { requireUnlocked(); snapshot.maintenanceRecovery.toList() }

    private fun recoveryReview(record: VaultMaintenanceRecovery, old: VaultSnapshot): VaultRecoveryReview {
        val before = maintenanceRecords(old); val current = maintenanceRecords()
        return VaultRecoveryReview(sessionGeneration, snapshot.revision, record.id, record.after.filterKeys { it !in record.restored }.map { (key, hash) ->
            VaultRecoveryRow(key, before[key]?.title ?: current[key]?.title.orEmpty(), (current[key]?.let(::maintenanceHash) ?: "absent") == hash)
        })
    }

    suspend fun previewMaintenanceRecovery(id: String, payloads: com.monicapass.kmp.providers.backup.BackupPayloadStore): VaultRecoveryReview = withVaultLock {
        val access = sessionAccess.value; maintenanceGuard(access)
        val record = snapshot.maintenanceRecovery.single { it.id == id }
        val bytes = payloads.read(id)
        try {
            require(maintenanceHash(bytes) == record.digest)
            val (old, bundle) = readMaintenanceBundle(bytes, access)
            try { maintenanceGuard(access); recoveryReview(record, old) } finally { clearMaintenanceBundle(bundle) }
        } finally { crypto.clear(bytes) }
    }

    suspend fun applyMaintenanceRecovery(review: VaultRecoveryReview, selected: Set<String>,
        payloads: com.monicapass.kmp.providers.backup.BackupPayloadStore) = withVaultLock {
        val access = sessionAccess.value; maintenanceGuard(access)
        strictMaintenanceSnapshot(checkNotNull(currentFile))
        val record = snapshot.maintenanceRecovery.single { it.id == review.recoveryId }
        val bytes = payloads.read(record.id)
        try {
            require(maintenanceHash(bytes) == record.digest)
            val (old, bundle) = readMaintenanceBundle(bytes, access)
            try {
                require(review == recoveryReview(record, old)) { "Recovery preview is stale" }
                require(selected.isNotEmpty() && selected.all { key -> review.rows.any { it.key == key && it.available } })
                val before = maintenanceRecords(old); val current = maintenanceRecords()
                val values = current.filterKeys { it !in selected } + before.filterKeys { it in selected }
                validateMaintenanceReferences(values)
                require(snapshot.passkeys.all { it.boundPasswordId == null || "password:${it.boundPasswordId}" in values }) { "Passkey binding requires this project" }
                require(snapshot.noteDrafts.none { "item:${it.item.id}" in selected }) { "An active draft requires this project" }
                val needed = before.filterKeys { it in selected }.values.flatMap { it.attachments }.distinctBy { it.id }
                val missing = mutableListOf<String>()
                for (attachment in needed) {
                    val existing = attachmentStorage.read(attachment.id)
                    try {
                        if (existing == null) missing += attachment.id
                        else require(existing.contentEquals(bundle.attachmentBlobs.getValue(attachment.id))) { "Recovery attachment changed" }
                    } finally { existing?.let(crypto::clear) }
                }
                for (id in missing) { maintenanceGuard(access); attachmentStorage.create(id, bundle.attachmentBlobs.getValue(id)) }
                val next = applyMaintenanceRecords(values).copy(maintenanceRecovery = snapshot.maintenanceRecovery.map {
                    if (it.id == record.id) it.copy(restored = it.restored + selected) else it
                })
                persist(next) { maintenanceGuard(access) }
            } finally { clearMaintenanceBundle(bundle) }
        } finally { crypto.clear(bytes) }
    }

    /** Authenticates a separate backup with this unlocked session without modifying either vault. */
    suspend fun verifyEncryptedBackupForCurrentSession(encodedBackup: ByteArray, expectedGeneration: Long) = withVaultLock {
        val key = requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        val bundle = VaultBackupBundleCodec.decode(encodedBackup) ?: throw VaultFormatException("Complete backup bundle required")
        try {
            val candidate = VaultFileCodec.decode(bundle.vaultBytes)
            val local = checkNotNull(currentFile)
            val current = if (candidate.sealedPortableWrap == null) protection.forExport(local, key) else local
            // Compare just the wrapping metadata, without copying either encrypted snapshot.
            val empty = EncryptedPayload(ByteArray(12), ByteArray(0))
            val before = VaultFileCodec.encode(current.copy(encryptedSnapshot = empty))
            val observed = VaultFileCodec.encode(candidate.copy(encryptedSnapshot = empty))
            try { require(before.contentEquals(observed)) { "Backup wrapping header does not belong to this vault" } }
            finally { crypto.clear(before); crypto.clear(observed) }
            val contents = decryptSnapshot(key, candidate.encryptedSnapshot)
            val required = (contents.entries.flatMap { it.attachments } + contents.secureItems.flatMap { it.attachments } + contents.noteDrafts.flatMap { it.item.attachments })
                .filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }.mapTo(mutableSetOf()) { it.id }
            require(bundle.attachmentBlobs.keys == required) { "Backup attachment set is incomplete" }
            for (id in required) {
                currentCoroutineContext().ensureActive()
                if (sessionGeneration != expectedGeneration) throw VaultLockedException()
                val plaintext = decryptAttachmentContent(bundle.attachmentBlobs.getValue(id), id, key)
                crypto.clear(plaintext)
            }
            if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        } finally { crypto.clear(bundle.vaultBytes); bundle.attachmentBlobs.values.forEach(crypto::clear) }
    }

    private fun restoreBlocked() = snapshot.automaticBackup.pending != null || snapshot.folderBackup.pending != null ||
        snapshot.providerConnections.blocksVaultRestore || snapshot.mdbxTreeIntent != null || snapshot.mdbxPasskeyIntent != null

    internal suspend fun importTarget(forRestore: Boolean = false) = withVaultLock {
        requireUnlocked()
        if (forRestore && restoreBlocked()) throw ProviderConnectionPendingWriteException()
        ImportTarget(sessionGeneration, snapshot.revision, csvReplacementIds().size)
    }

    internal suspend fun retainedTokenSource(target: ImportTarget) = withVaultLock {
        checkTransferTarget(target)
        snapshot.androidBackupExtras["native_api_tokens.json"] to snapshot.entries
    }

    internal suspend fun transferLogins(target: ImportTarget): Pair<List<VaultEntry>, Set<String>> = withVaultLock {
        checkTransferTarget(target)
        snapshot.entries.filterNot { it.isDeleted } to csvReplacementIds()
    }

    internal suspend fun checkTransferSource(generation: Long, original: VaultEntry) = withVaultLock {
        maintenanceGuard(sessionAccess.value)
        require(sessionGeneration == generation && snapshot.entries.singleOrNull { it.id == original.id } == original)
    }

    private suspend fun checkTransferTarget(target: ImportTarget) {
        maintenanceGuard(sessionAccess.value)
        if (sessionGeneration != target.generation || snapshot.revision != target.revision)
            throw TransferBlocked(TransferIssue.CHANGED)
    }

    internal suspend fun installLogins(target: ImportTarget, rows: List<VaultEntry>, now: Long,
        readFile: suspend (String, VaultAttachment) -> ByteArray,
        validate: suspend () -> Unit, recoveryOnly: com.monicapass.kmp.providers.backup.BackupPayloadStore? = null) = withVaultLock {
        checkTransferTarget(target)
        val access = sessionAccess.value
        val created = mutableListOf<String>()
        var attemptedWrite = false
        try {
            val installed = rows.map { row ->
                val files = row.attachments.map { file ->
                    checkTransferTarget(target)
                    require(file.source in setOf(VaultAttachment.SOURCE_KEEPASS, VaultAttachment.SOURCE_MDBX, VaultAttachment.SOURCE_BITWARDEN))
                    require(file.sizeBytes in 1L..(32L * 1024 * 1024))
                    val bytes = readFile(row.id, file)
                    try {
                        validate()
                        require(bytes.size.toLong() == file.sizeBytes)
                        val id = "import-${createEntryId()}"
                        val blob = putAttachmentContentLocked(id, bytes, null, access.generation) { created += id }
                        require(blob.sha256Hex.equals(checkNotNull(file.sha256Hex ?: file.keepassBinaryRef), true))
                        val local = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, file.fileName, file.mimeType,
                            blob.plaintextSize, blob.sha256Hex, blob.wrappedCek, blob.encryptedPath,
                            downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = now, updatedAtEpochMillis = now)
                        val verified = readSavedDetailAttachment(listOf(local), id)
                        try { check(verified.contentEquals(bytes)) } finally { crypto.clear(verified) }
                        local
                    } finally { crypto.clear(bytes) }
                }
                row.copy(id = createEntryId(), createdAtEpochMillis = now, updatedAtEpochMillis = now, attachments = files,
                    passwordHistory = row.passwordHistory.map { it.copy(id = createEntryId()) },
                    customFields = row.customFields.map { it.copy(id = createEntryId()) })
            }
            val next = snapshot.copy(revision = snapshot.revision + 1, entries = snapshot.entries + installed)
            require(installed.isNotEmpty() && next.entries.distinctBy { it.id }.size == next.entries.size)
            if (recoveryOnly != null) {
                // Save a detached, locally restorable version without publishing the imported rows.
                val keys = installed.mapTo(hashSetOf()) { "password:${it.id}" }
                val recovery = saveMaintenanceRecovery("transfer", snapshot, keys, recoveryOnly, now, access, next)
                persist(snapshot.copy(revision = snapshot.revision + 1, maintenanceRecovery = snapshot.maintenanceRecovery + recovery)) {
                    validate(); checkTransferTarget(target)
                }
                return@withVaultLock emptyList<VaultEntry>()
            }
            persist(next) { validate(); checkTransferTarget(target); attemptedWrite = true }
            maintenanceGuard(access)
            check(strictMaintenanceSnapshot(checkNotNull(currentFile)).entries.takeLast(rows.size) == installed)
            installed
        } catch (failure: Throwable) {
            // A failed atomic replace can have committed. Keep its files if the result is unknown.
            if (recoveryOnly == null && (!attemptedWrite || sessionAccess.value == access && snapshot.revision == target.revision)) {
                withContext(NonCancellable) { created.forEach { runCatching { attachmentStorage.delete(it) } } }
            }
            throw failure
        } finally {
            if (recoveryOnly != null) withContext(NonCancellable) { created.forEach { attachmentStorage.delete(it) } }
        }
    }

    internal suspend fun verifyInstalledLogins(generation: Long, installed: List<VaultEntry>) = withVaultLock {
        val access = sessionAccess.value
        maintenanceGuard(access)
        check(access.generation == generation && installed.isNotEmpty())
        val saved = strictMaintenanceSnapshot(checkNotNull(currentFile)).entries.associateBy { it.id }
        for (row in installed) {
            check(saved[row.id] == row)
            for (file in row.attachments) crypto.clear(readSavedDetailAttachment(row.attachments, file.id))
        }
        maintenanceGuard(access)
    }

    internal suspend fun retireLogins(target: ImportTarget, ids: Set<String>, payloads: com.monicapass.kmp.providers.backup.BackupPayloadStore,
        now: Long, validate: suspend () -> Unit) = withVaultLock {
        checkTransferTarget(target)
        val access = sessionAccess.value
        strictMaintenanceSnapshot(checkNotNull(currentFile))
        val records = maintenanceRecords()
        require(ids.isNotEmpty() && csvReplacementIds().containsAll(ids))
        val keys = ids.mapTo(hashSetOf()) { "password:$it" }
        require(keys.all { records.getValue(it).supported })
        val updated = com.monicapass.kmp.domain.applyLocalVaultMutation(snapshot.entries, snapshot.categories,
            snapshot.secureItems, com.monicapass.kmp.domain.LocalVaultMutation.Delete(ids), now, ::createEntryId)
        val next = snapshot.copy(revision = snapshot.revision + 1, entries = updated)
        val recovery = saveMaintenanceRecovery("transfer", next, keys, payloads, now, access)
        persist(next.copy(maintenanceRecovery = snapshot.maintenanceRecovery + recovery)) {
            validate(); checkTransferTarget(target)
        }
    }

    internal suspend fun bitwardenExportReview() = withVaultLock {
        requireUnlocked()
        val rows = snapshot.entries.filter(VaultEntry::isExportableLogin)
        val other = snapshot.entries.count { it.isExportableSshKey() } + snapshot.secureItems.count { it.isExportableBitwardenItem() }
        BitwardenExportReview(
            otherItems = other,
            target = ImportTarget(sessionGeneration, snapshot.revision, rows.size),
            omittedItems = snapshot.entries.size - rows.size + snapshot.secureItems.size + snapshot.passkeys.size - other,
            otp = rows.count { it.authenticatorKey.isNotBlank() },
            history = rows.sumOf { it.passwordHistory.size },
        )
    }

    internal suspend fun reviewedBitwardenLogins(
        target: ImportTarget, now: Long, includeOtp: Boolean, includeHistory: Boolean,
    ) = withVaultLock {
        requireUnlocked()
        checkTransferTarget(target)
        bitwardenLoginData(snapshot.entries, snapshot.categories, now, includeOtp, includeHistory, snapshot.secureItems, includeSsh = true)
    }

    internal suspend fun csvExportReview() = withVaultLock {
        requireUnlocked()
        val rows = snapshot.entries
        com.monicapass.kmp.exchange.CsvExportReview(
            ImportTarget(sessionGeneration, snapshot.revision, rows.size),
            rows.sumOf { it.websites.size },
            rows.count { row -> row.customFields.any { it.title == com.monicapass.kmp.domain.PasswordUrlRules.FIELD } },
            rows.sumOf { it.customFields.count { field -> !field.isInternalMonicaField() } },
            rows.sumOf { it.passwordHistory.size }, rows.sumOf { it.attachments.count { file -> !file.isDeleted } },
            rows.count { it.hasAuthenticator || it.authenticatorKey.isNotBlank() }, snapshot.secureItems.size, snapshot.passkeys.size,
        )
    }

    internal suspend fun reviewedCsvEntries(target: ImportTarget) = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != target.generation || snapshot.revision != target.revision)
            throw TransferBlocked(TransferIssue.CHANGED)
        snapshot.entries.toList()
    }

    private fun VaultEntry.isLocalCsvPassword() = !isDeleted && loginType == VaultEntry.LOGIN_TYPE_PASSWORD &&
        resolveOwnership() == com.monicapass.kmp.domain.VaultPasswordOwnership.MonicaLocal && passkeyBindings.isBlank()

    private fun csvReplacementIds(): Set<String> {
        val bound = buildSet {
            snapshot.passkeys.mapNotNullTo(this) { it.boundPasswordId }
            snapshot.secureItems.mapNotNullTo(this) { it.authenticator?.boundPasswordId }
            snapshot.entries.mapNotNullTo(this) { it.ssoRefEntryId }
        }
        val active = snapshot.entries.filterNot { it.isDeleted }
        val protectedProjects = active.filter { it.isArchived || !it.isLocalCsvPassword() || it.id in bound || it.ssoRefEntryId != null }
            .mapTo(hashSetOf()) { it.localPasswordProjectIdentity() }
        return active.filterNot { it.localPasswordProjectIdentity() in protectedProjects }.mapTo(hashSetOf()) { it.id }
    }

    internal suspend fun importPasswordRows(rows: List<VaultEntry>, replace: Boolean, target: ImportTarget, now: Long) = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != target.generation || snapshot.revision != target.revision) throw TransferBlocked(TransferIssue.CHANGED)
        require(rows.isNotEmpty() && rows.all { it.isLocalCsvPassword() && it.title.isNotBlank() })
        val ids = snapshot.entries.mapTo(hashSetOf()) { it.id }
        require(rows.all { ids.add(it.id) })
        val replacementIds = if (replace) csvReplacementIds() else emptySet()
        val kept = if (replacementIds.isEmpty()) snapshot.entries else snapshot.entries.map {
            if (it.id in replacementIds) it.copy(isDeleted = true, deletedAtEpochMillis = now, updatedAtEpochMillis = now) else it
        }
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = kept + rows))
    }

    suspend fun restoreEncryptedBackup(
        encodedBackup: ByteArray,
        masterPassword: String,
        reviewedGeneration: Long? = null,
        reviewedContentRevision: Long? = null,
        target: ImportTarget? = null,
    ): VaultRestoreResult {
        val expectedAccess = sessionAccess.value
        return withVaultLock withLock@{
            if (target != null && (!isUnlocked || target.generation != sessionGeneration || target.revision != snapshot.revision))
                return@withLock VaultRestoreResult.StorageFailure("Vault changed. Review the restore again.", reviewRequired = true)
            if (sessionAccess.value != expectedAccess || reviewedGeneration?.let { it != sessionGeneration } == true ||
                reviewedContentRevision?.let { it != snapshot.folderContentRevision } == true) {
                return@withLock VaultRestoreResult.StorageFailure("Vault session changed before restore", reviewRequired = true)
            }
            if (restoreBlocked()) {
                return@withLock VaultRestoreResult.StorageFailure("Review pending uploads and writes before restoring this vault", reviewRequired = true)
            }
            val bundle = try {
                VaultBackupBundleCodec.decode(encodedBackup)
            } catch (failure: IllegalArgumentException) {
                return@withLock VaultRestoreResult.Corrupted(failure.message ?: "Invalid backup bundle")
            }
            val candidateBytes = bundle?.vaultBytes ?: encodedBackup
            val candidateFile = try {
                VaultFileCodec.decode(candidateBytes)
            } catch (failure: VaultFormatException) {
                return@withLock VaultRestoreResult.Corrupted(failure.message ?: "Invalid backup file")
            }

            val passwordChars = masterPassword.toCharArray()
            val derivedKey = try {
                protection.derive(candidateFile, passwordChars)
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                return@withLock VaultRestoreResult.StorageFailure(
                    failure.message ?: "Key derivation failed",
                )
            } finally {
                passwordChars.fill('\u0000')
            }

            val candidateVaultKey = try {
                protection.unwrap(candidateFile, derivedKey)
            } catch (_: VaultAuthenticationException) {
                return@withLock VaultRestoreResult.InvalidCredentials
            } finally {
                crypto.clear(derivedKey)
            }
            if (candidateVaultKey.size != KEY_BYTES) {
                crypto.clear(candidateVaultKey)
                return@withLock VaultRestoreResult.Corrupted("Invalid vault key length")
            }

            var keyPublished = false
            try {
                val decodedSnapshot = try {
                    decryptSnapshot(candidateVaultKey, candidateFile.encryptedSnapshot)
                } catch (_: VaultAuthenticationException) {
                    return@withLock VaultRestoreResult.Corrupted("Backup contents failed authentication")
                } catch (failure: SerializationException) {
                    return@withLock VaultRestoreResult.Corrupted(failure.message ?: "Invalid backup contents")
                }
                if (reviewedGeneration != null && !candidateVaultKey.contentEquals(requireUnlocked()))
                    return@withLock VaultRestoreResult.StorageFailure("Reviewed folder version belongs to a different vault")
                val candidateSnapshot = if (reviewedGeneration == null) decodedSnapshot.copy(nearbyPeer = null, nearbyDevices = emptyList(),
                    folderBackup = com.monicapass.kmp.providers.backup.FolderBackupConfig()) else decodedSnapshot.copy(
                    nearbyPeer = snapshot.nearbyPeer, nearbyDevices = snapshot.nearbyDevices, folderBackup = snapshot.folderBackup, automaticBackup = snapshot.automaticBackup,
                    revision = snapshot.revision + 1, folderContentRevision = snapshot.folderContentRevision + 1)
                val protectedCandidate = try {
                    if (reviewedGeneration == null) protection.rewrap(
                        if (candidateSnapshot == decodedSnapshot) candidateFile else candidateFile.copy(encryptedSnapshot = encryptSnapshot(candidateVaultKey, candidateSnapshot)),
                        candidateVaultKey, masterPassword)
                    else checkNotNull(currentFile).copy(encryptedSnapshot = encryptSnapshot(candidateVaultKey, candidateSnapshot))
                }
                catch (failure: Throwable) {
                    if (failure is CancellationException) throw failure
                    return@withLock VaultRestoreResult.StorageFailure(failure.message ?: "Password protection upgrade failed")
                }
                val requiredAttachments = (candidateSnapshot.entries.flatMap { it.attachments } + candidateSnapshot.secureItems.flatMap { it.attachments } + candidateSnapshot.noteDrafts.flatMap { it.item.attachments })
                    .filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }
                    .mapTo(mutableSetOf()) { it.id }
                val missingAttachments = linkedMapOf<String, ByteArray>()
                try {
                    // Preflight every referenced blob before writing anything. Existing ciphertext
                    // is never replaced, including when a later blob or the vault write fails.
                    requiredAttachments.forEach { id ->
                        currentCoroutineContext().ensureActive()
                        checkSessionUnchanged(expectedAccess)
                        val backupBlob = bundle?.attachmentBlobs?.get(id)
                        if (bundle != null && backupBlob == null) {
                            return@withLock VaultRestoreResult.Corrupted("Backup is missing attachment content")
                        }
                        val existingBlob = attachmentStorage.read(id)
                        try {
                            if (existingBlob != null && backupBlob != null && !existingBlob.contentEquals(backupBlob)) {
                                return@withLock VaultRestoreResult.StorageFailure(
                                    "An existing attachment has different encrypted content. Restore to an empty vault directory; existing data was preserved.",
                                )
                            }
                            val candidateBlob = backupBlob ?: existingBlob
                                ?: return@withLock VaultRestoreResult.Corrupted("Backup is missing attachment content")
                            try {
                                val plaintext = decryptAttachmentContent(candidateBlob, id, candidateVaultKey)
                                crypto.clear(plaintext)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                return@withLock VaultRestoreResult.Corrupted("Backup attachment content failed authentication")
                            }
                            if (existingBlob == null) missingAttachments[id] = candidateBlob
                        } finally {
                            existingBlob?.let(crypto::clear)
                        }
                    }
                    missingAttachments.forEach { (id, blob) ->
                        currentCoroutineContext().ensureActive()
                        checkSessionUnchanged(expectedAccess)
                        // The service mutex serializes local writes; also refuse a changed blob
                        // observed after preflight rather than overwriting it.
                        val existingBlob = attachmentStorage.read(id)
                        try {
                            if (existingBlob == null) {
                                attachmentStorage.write(id, blob)
                            } else if (!existingBlob.contentEquals(blob)) {
                                return@withLock VaultRestoreResult.StorageFailure(
                                    "Attachment content changed during restore. Existing data was preserved.",
                                )
                            }
                        } finally {
                            existingBlob?.let(crypto::clear)
                        }
                    }
                } catch (failure: Throwable) {
                    if (failure is CancellationException) throw failure
                    return@withLock VaultRestoreResult.StorageFailure(
                        failure.message ?: "Attachment restore failed",
                    )
                }
                try {
                    currentCoroutineContext().ensureActive()
                    checkSessionUnchanged(expectedAccess)
                    val protectedBytes = VaultFileCodec.encode(protectedCandidate)
                    try {
                        if (target == null && reviewedGeneration == null) storage.write(protectedBytes)
                        else {
                            val previous = VaultFileCodec.encode(checkNotNull(currentFile))
                            try {
                                currentCoroutineContext().ensureActive()
                                checkSessionUnchanged(expectedAccess)
                                storage.writeIfUnchanged(protectedBytes, previous)
                            } finally { crypto.clear(previous) }
                        }
                    } finally { crypto.clear(protectedBytes) }
                } catch (failure: Throwable) {
                    if (failure is CancellationException) throw failure
                    return@withLock VaultRestoreResult.StorageFailure(
                        failure.message ?: "Backup replacement failed",
                    )
                }
                if (!replaceSession(candidateVaultKey, protectedCandidate, candidateSnapshot, expectedAccess)) {
                    return@withLock VaultRestoreResult.StorageFailure("Vault session changed during restore")
                }
                keyPublished = true
                VaultRestoreResult.Success
            } finally {
                if (!keyPublished) crypto.clear(candidateVaultKey)
            }
        }
    }

    suspend fun create(masterPassword: String): VaultCreateResult {
        val expectedAccess = sessionAccess.value
        return withVaultLock withLock@{
            if (sessionAccess.value != expectedAccess) {
                return@withLock VaultCreateResult.StorageFailure("Vault session changed before creation")
            }
            if (storage.exists()) return@withLock VaultCreateResult.AlreadyExists
            if (!isValidMasterPassword(masterPassword)) {
                return@withLock VaultCreateResult.InvalidPassword(MIN_MASTER_PASSWORD_LENGTH)
            }

            val vaultKey = crypto.randomBytes(KEY_BYTES)
            try {
                val initialSnapshot = VaultSnapshot()
                val file = protection.create(masterPassword, vaultKey, encryptSnapshot(vaultKey, initialSnapshot))
                currentCoroutineContext().ensureActive()
                checkSessionUnchanged(expectedAccess)
                storage.write(VaultFileCodec.encode(file))
                if (!replaceSession(vaultKey, file, initialSnapshot, expectedAccess)) {
                    return@withLock VaultCreateResult.StorageFailure("Vault session changed during creation")
                }
                VaultCreateResult.Success
            } catch (failure: Throwable) {
                crypto.clear(vaultKey)
                if (failure is CancellationException) throw failure
                VaultCreateResult.StorageFailure(failure.message ?: "Vault creation failed")
            }
        }
    }

    suspend fun unlock(masterPassword: String, expectedSessionGeneration: Long? = null): VaultOpenResult {
        val requestedAccess = sessionAccess.value
        if (expectedSessionGeneration != null && expectedSessionGeneration != requestedAccess.generation) {
            return VaultOpenResult.StorageFailure("Vault session changed before unlock")
        }
        return withVaultLock withLock@{
            if (sessionAccess.value != requestedAccess) {
                return@withLock VaultOpenResult.StorageFailure("Vault session changed before unlock")
            }
            clearSession()
            val expectedAccess = sessionAccess.value
            val encoded = try {
                storage.read()
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                return@withLock VaultOpenResult.StorageFailure(failure.message ?: "Vault read failed")
            } ?: return@withLock VaultOpenResult.Missing

            val file = try {
                VaultFileCodec.decode(encoded)
            } catch (failure: VaultFormatException) {
                return@withLock VaultOpenResult.Corrupted(failure.message ?: "Invalid vault file")
            }

            val passwordChars = masterPassword.toCharArray()
            val derivedKey = try {
                protection.derive(file, passwordChars)
            } catch (failure: Throwable) {
                passwordChars.fill('\u0000')
                if (failure is CancellationException) throw failure
                return@withLock VaultOpenResult.StorageFailure(failure.message ?: "Key derivation failed")
            } finally {
                passwordChars.fill('\u0000')
            }

            val vaultKey = try {
                protection.unwrap(file, derivedKey)
            } catch (_: VaultAuthenticationException) {
                return@withLock VaultOpenResult.InvalidCredentials
            } finally {
                crypto.clear(derivedKey)
            }

            if (vaultKey.size != KEY_BYTES) {
                crypto.clear(vaultKey)
                return@withLock VaultOpenResult.Corrupted("Invalid vault key length")
            }

            val decodedSnapshot = try {
                decryptSnapshot(vaultKey, file.encryptedSnapshot)
            } catch (_: VaultAuthenticationException) {
                crypto.clear(vaultKey)
                return@withLock VaultOpenResult.Corrupted("Vault contents failed authentication")
            } catch (failure: SerializationException) {
                crypto.clear(vaultKey)
                return@withLock VaultOpenResult.Corrupted(failure.message ?: "Invalid vault contents")
            }

            val protectedFile = try {
                val updated = protection.rewrap(file, vaultKey, masterPassword)
                if (updated !== file) {
                    currentCoroutineContext().ensureActive()
                    checkSessionUnchanged(expectedAccess)
                    val observed = storage.read()
                    try { require(observed?.contentEquals(encoded) == true) { "Vault changed during password upgrade" } }
                    finally { observed?.let(crypto::clear) }
                    currentCoroutineContext().ensureActive()
                    checkSessionUnchanged(expectedAccess)
                    val upgradedBytes = VaultFileCodec.encode(updated)
                    try { storage.writeIfUnchanged(upgradedBytes, encoded) } finally { crypto.clear(upgradedBytes) }
                }
                updated
            } catch (failure: Throwable) {
                crypto.clear(vaultKey)
                if (failure is CancellationException) throw failure
                return@withLock VaultOpenResult.StorageFailure(failure.message ?: "Password protection upgrade failed")
            }
            if (!replaceSession(vaultKey, protectedFile, decodedSnapshot, expectedAccess)) {
                return@withLock VaultOpenResult.StorageFailure("Vault session changed during unlock")
            }
            VaultOpenResult.Success
        }
    }

    suspend fun getAll(): List<VaultEntry> = withVaultLock withLock@{
        if (!isUnlocked) emptyList() else snapshot.entries.toList()
    }

    internal suspend fun loginNoteHistory() = withVaultLock {
        requireUnlocked()
        snapshot.loginNoteHistory
    }

    internal suspend fun deleteLoginNoteVersion(entry: VaultEntry, version: LoginNoteVersion, generation: Long) = withVaultLock {
        requireUnlocked()
        check(generation == sessionGeneration && entry in snapshot.entries)
        val versions = snapshot.loginNoteHistory[entry.id].orEmpty()
        require(version in versions)
        val updated = snapshot.loginNoteHistory + (entry.id to (versions - version))
        persist(snapshot.copy(revision = snapshot.revision + 1, loginNoteHistory = updated))
    }

    suspend fun getCategories(): List<VaultCategory> = withVaultLock withLock@{
        if (!isUnlocked) emptyList() else snapshot.categories.sortedBy(VaultCategory::sortOrder)
    }

    suspend fun getSecureItems(): List<VaultSecureItem> = withVaultLock withLock@{
        if (!isUnlocked) emptyList() else snapshot.secureItems.toList()
    }

    suspend fun getPasskeys(): List<VaultPasskey> = withVaultLock withLock@{
        if (!isUnlocked) emptyList() else snapshot.passkeys.toList()
    }

    suspend fun getUiPreferences(): VaultUiPreferences = withVaultLock withLock@{
        if (!isUnlocked) VaultUiPreferences() else snapshot.uiPreferences
    }

    suspend fun getProviderConnections() = withVaultLock { requireUnlocked(); snapshot.providerConnections }

    suspend fun getAutomaticBackupConfig() = withVaultLock { requireUnlocked(); snapshot.automaticBackup }

    suspend fun saveAutomaticBackupConfig(value: com.monicapass.kmp.providers.backup.AutomaticBackupConfig, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        check(sessionGeneration == expectedGeneration) { "Backup session changed" }
        persist(snapshot.copy(revision = snapshot.revision + 1, automaticBackup = value))
    }

    suspend fun saveProviderConnections(value: com.monicapass.kmp.providers.ProviderConnections, expectedGeneration: Long,
        expected: com.monicapass.kmp.providers.ProviderConnections) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Provider session changed" }
        val current = snapshot.providerConnections
        val next = current.applyUpdate(expected, value)
        if (next != current) persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
        next
    }

    suspend fun forgetProviderConnection(key: String, expected: com.monicapass.kmp.providers.ProviderConnections,
        expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Provider session changed" }
        val next = snapshot.providerConnections.withoutConnection(key, expected)
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
        next
    }

    suspend fun saveCloudLibrary(value: com.monicapass.kmp.providers.cloud.SavedCloudLibrary,
        expected: com.monicapass.kmp.providers.cloud.SavedCloudLibrary?, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Cloud session changed" }
        val current = snapshot.providerConnections
        check(expected == null || expected.key == value.key)
        check(current.cloudLibraries.filter { it.key == value.key } == listOfNotNull(expected)) { "Cloud library changed" }
        check(current.cloudAccounts.count { it.identity == value.key.accountIdentity } == 1) { "Cloud account changed" }
        val saved = value.copy(revision = (expected?.revision ?: 0) + 1)
        val libraries = current.cloudLibraries.filterNot { it.key == value.key } + saved
        require(libraries.size <= 64 && libraries.sumOf { it.keyFileBase64?.length?.toLong() ?: 0L } <= 22_369_632L)
        val next = current.copy(cloudLibraries = libraries)
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
        next
    }

    suspend fun removeCloudLibrary(expected: com.monicapass.kmp.providers.cloud.SavedCloudLibrary, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Cloud session changed" }
        val current = snapshot.providerConnections
        check(current.cloudLibraries.filter { it.key == expected.key } == listOf(expected)) { "Cloud library changed" }
        val next = current.copy(cloudLibraries = current.cloudLibraries.filterNot { it.key == expected.key })
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
        next
    }

    /** Patch only one cloud account. Reject a stale refresh, disconnect or vault session. */
    suspend fun saveCloudAccount(
        value: com.monicapass.kmp.providers.cloud.SavedCloudAccount,
        expected: com.monicapass.kmp.providers.cloud.SavedCloudAccount?,
        expectedGeneration: Long,
    ) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Cloud session changed" }
        val current = snapshot.providerConnections
        check(expected == null || expected.identity == value.identity)
        check(current.cloudAccounts.filter { it.identity == value.identity } == listOfNotNull(expected)) { "Cloud account changed" }
        val accounts = current.cloudAccounts.filterNot { it.identity == value.identity } + value
        require(accounts.size <= 32)
        val next = current.copy(cloudAccounts = accounts)
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
        next
    }

    suspend fun removeCloudAccount(
        expected: com.monicapass.kmp.providers.cloud.SavedCloudAccount,
        expectedGeneration: Long,
    ) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Cloud session changed" }
        val current = snapshot.providerConnections
        check(current.cloudAccounts.filter { it.identity == expected.identity } == listOf(expected)) { "Cloud account changed" }
        val next = current.copy(cloudAccounts = current.cloudAccounts.filterNot { it.identity == expected.identity })
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
        next
    }

    suspend fun beginCloudWrite(value: com.monicapass.kmp.providers.cloud.CloudWriteIntent, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Cloud session changed" }
        val current = snapshot.providerConnections
        check(current.cloudAccounts.count { it.identity == value.key.accountIdentity } == 1) { "Cloud account changed" }
        val source = value.key.identity
        check(source !in current.pendingCloudWrites) { "Cloud write requires review" }
        check(current.cloudRecoveryHistory.size + current.pendingCloudWrites.size < 64) { "Cloud recovery storage is full" }
        check(current.cloudRecoveryHistory.none { it.intent.id == value.id } && current.pendingCloudWrites.values.none { it.id == value.id })
        val next = current.copy(pendingCloudWrites = current.pendingCloudWrites + (source to value))
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
    }

    suspend fun beginCloudFolder(value: com.monicapass.kmp.providers.cloud.PendingCloudFolder, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Cloud session changed" }
        val current = snapshot.providerConnections
        check(current.cloudAccounts.count { it.identity == value.parent.accountIdentity } == 1) { "Cloud account changed" }
        check(current.pendingCloudFolders.values.none { it.parent == value.parent }) { "Cloud folder creation requires review" }
        require(current.pendingCloudFolders.size < 32 && value.id !in current.pendingCloudFolders)
        val next = current.copy(pendingCloudFolders = current.pendingCloudFolders + (value.id to value))
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
    }

    suspend fun finishCloudFolder(expected: com.monicapass.kmp.providers.cloud.PendingCloudFolder, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Cloud session changed" }
        val current = snapshot.providerConnections
        check(current.pendingCloudFolders[expected.id] == expected) { "Cloud folder creation changed" }
        val next = current.copy(pendingCloudFolders = current.pendingCloudFolders - expected.id)
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
    }

    suspend fun finishCloudWrite(expected: com.monicapass.kmp.providers.cloud.CloudWriteIntent,
        status: com.monicapass.kmp.providers.cloud.CloudRecoveryStatus, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration) { "Cloud session changed" }
        val current = snapshot.providerConnections
        val source = expected.key.identity
        check(current.pendingCloudWrites[source] == expected) { "Cloud write changed" }
        val next = current.copy(pendingCloudWrites = current.pendingCloudWrites - source,
            cloudRecoveryHistory = current.cloudRecoveryHistory + com.monicapass.kmp.providers.cloud.CloudRecoveryPoint(expected, status))
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
    }

    /** Patch only this source's app-local ID/order metadata under the snapshot lock. */
    suspend fun saveMdbxTokenStacks(source: String, expected: List<com.monicapass.kmp.providers.mdbx.MdbxTokenStack>,
        value: List<com.monicapass.kmp.providers.mdbx.MdbxTokenStack>, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == expectedGeneration)
        val current = snapshot.providerConnections
        check(current.mdbxTokenStacks.filter { it.source == source } == expected)
        require(value.size <= 4096 && value.all { it.source == source && it.ids.size in 2..32 && it.ids.all(String::isNotBlank) })
        require(value.flatMap { it.ids }.let { it.size == it.toSet().size })
        val next = current.copy(mdbxTokenStacks = current.mdbxTokenStacks.filterNot { it.source == source } + value)
        persist(snapshot.copy(revision = snapshot.revision + 1, providerConnections = next)) { maintenanceGuard(access) }
        next
    }

    suspend fun getCommonAccountTemplates() = withVaultLock { requireUnlocked(); snapshot.commonAccountTemplates.toList() }
    suspend fun getCommonBillingAddress() = withVaultLock { requireUnlocked(); snapshot.commonBillingAddress }

    suspend fun saveCommonAccountTemplate(template: com.monicapass.kmp.domain.VaultCommonAccountTemplate) = withVaultLock {
        requireUnlocked()
        template.validate()
        val items = snapshot.commonAccountTemplates.associateByTo(linkedMapOf()) { it.id }
        items[template.id] = template
        persist(snapshot.copy(revision = snapshot.revision + 1, commonAccountTemplates = items.values.toList()))
    }

    /** Explicit independent template save. Deduplicate inside the same lock as the encrypted write. */
    suspend fun saveCommonNameTemplate(name: String, localizedNameType: String, expectedGeneration: Long) = withVaultLock withLock@{
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        val normalized = com.monicapass.kmp.domain.normalizeCommonName(name)
        require(normalized.isNotEmpty()) { "Name is required" }
        val key = com.monicapass.kmp.domain.commonNameKey(normalized)
        snapshot.commonAccountTemplates.firstOrNull {
            com.monicapass.kmp.domain.isCommonNameTemplate(it.type, localizedNameType) &&
                com.monicapass.kmp.domain.commonNameKey(it.content) == key
        }?.let { return@withLock it }
        val template = com.monicapass.kmp.domain.VaultCommonAccountTemplate(createEntryId(), "NAME", normalized)
        template.validate()
        persist(snapshot.copy(revision = snapshot.revision + 1, commonAccountTemplates = snapshot.commonAccountTemplates + template))
        template
    }

    suspend fun deleteCommonAccountTemplate(id: String) = withVaultLock {
        requireUnlocked()
        persist(snapshot.copy(revision = snapshot.revision + 1, commonAccountTemplates = snapshot.commonAccountTemplates.filterNot { it.id == id }))
    }

    suspend fun saveCommonBillingAddress(address: com.monicapass.kmp.domain.VaultBillingAddressData?) = withVaultLock {
        requireUnlocked()
        persist(snapshot.copy(revision = snapshot.revision + 1, commonBillingAddress = address))
    }

    suspend fun saveUiPreferences(preferences: VaultUiPreferences) = withVaultLock withLock@{
        requireUnlocked()
        // Send credentials and submission intents have their own guarded writer. A queued
        // appearance/navigation save must never replace them with an older UI snapshot.
        persist(snapshot.copy(revision = snapshot.revision + 1,
            uiPreferences = preferences.copy(bitwardenSend = snapshot.uiPreferences.bitwardenSend,
                agentReadPolicy = snapshot.uiPreferences.agentReadPolicy,
                steamOperations = snapshot.uiPreferences.steamOperations,
                steamEnrollments = snapshot.uiPreferences.steamEnrollments)))
    }

    internal suspend fun saveAgentReadPolicy(expected: com.monicapass.kmp.domain.AgentReadPolicy,
        next: com.monicapass.kmp.domain.AgentReadPolicy, generation: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == generation && snapshot.uiPreferences.agentReadPolicy == expected)
        persist(snapshot.copy(revision = snapshot.revision + 1,
            uiPreferences = snapshot.uiPreferences.copy(agentReadPolicy = next))) { maintenanceGuard(access) }
    }

    internal suspend fun saveSteamEnrollment(value: com.monicapass.kmp.steam.SteamEnrollment,
        expected: com.monicapass.kmp.steam.SteamEnrollment?, generation: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(generation == access.generation)
        val records = snapshot.uiPreferences.steamEnrollments
        check(records.singleOrNull { it.id == value.id } == expected) { "Steam activation changed" }
        check(snapshot.secureItems.none { it.authenticator?.steamId == value.session.steamId }) { "Steam account already exists" }
        check(records.none { it.id != value.id && it.session.steamId == value.session.steamId }) { "Steam activation already exists" }
        require(records.size < 100 || expected != null)
        val next = snapshot.copy(revision = snapshot.revision + 1, uiPreferences = snapshot.uiPreferences.copy(
            steamEnrollments = if (expected == null) records + value else records.map { if (it.id == value.id) value else it }))
        val expectedCommit = snapshotForPersistence(next)
        try { persist(next) { maintenanceGuard(access) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { if (sessionAccess.value != access || snapshot != expectedCommit) throw failure }
    }

    internal suspend fun checkSteamEnrollment(expected: com.monicapass.kmp.steam.SteamEnrollment, generation: Long) = withVaultLock {
        requireUnlocked()
        check(sessionGeneration == generation && snapshot.uiPreferences.steamEnrollments.singleOrNull { it.id == expected.id } == expected)
        check(snapshot.secureItems.none { it.authenticator?.steamId == expected.session.steamId }) { "Steam account already exists" }
    }

    internal suspend fun dismissRejectedSteamEnrollment(expected: com.monicapass.kmp.steam.SteamEnrollment, generation: Long) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == generation && expected.stage == com.monicapass.kmp.steam.SteamEnrollmentStage.REJECTED && expected.payload.isEmpty())
        check(snapshot.uiPreferences.steamEnrollments.singleOrNull { it.id == expected.id } == expected)
        persist(snapshot.copy(revision = snapshot.revision + 1, uiPreferences = snapshot.uiPreferences.copy(
            steamEnrollments = snapshot.uiPreferences.steamEnrollments.filterNot { it.id == expected.id }))) { maintenanceGuard(access) }
    }

    /** Confirmed enrollment publishes the new account and retires its recovery journal in one commit. */
    internal suspend fun completeSteamEnrollment(expected: com.monicapass.kmp.steam.SteamEnrollment,
        generation: Long, now: Long): VaultSecureItem = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(generation == access.generation && expected.stage == com.monicapass.kmp.steam.SteamEnrollmentStage.CONFIRMED)
        check(snapshot.uiPreferences.steamEnrollments.singleOrNull { it.id == expected.id } == expected)
        check(snapshot.secureItems.none { it.id == expected.id || it.authenticator?.steamId == expected.session.steamId })
        val root = kotlinx.serialization.json.Json.parseToJsonElement(expected.payload) as kotlinx.serialization.json.JsonObject
        val raw = kotlinx.serialization.json.JsonObject(root + ("fully_enrolled" to kotlinx.serialization.json.JsonPrimitive(true))).toString()
        val bytes = raw.encodeToByteArray()
        val policy = com.monicapass.kmp.exchange.LocalSteamImportPolicy
        val payload = try { policy.resolve(com.monicapass.kmp.exchange.SteamMaFileParser.parse(bytes, "enrollment.maFile"), crypto::sha256) }
            finally { bytes.fill(0) }
        require(payload.steamId == expected.session.steamId && payload.deviceId == expected.deviceId)
        val order = snapshot.secureItems.maxOfOrNull { it.sortOrder } ?: -1
        require(order < Int.MAX_VALUE)
        val item = VaultSecureItem(id = expected.id, itemType = VaultSecureItemType.AUTHENTICATOR,
            title = expected.remark.trim().ifBlank { payload.accountName }, sortOrder = order + 1, createdAtEpochMillis = now, updatedAtEpochMillis = now,
            authenticator = policy.apply(policy.credentials(payload), payload, raw, policy.source(payload)))
        val next = snapshot.copy(revision = snapshot.revision + 1, secureItems = snapshot.secureItems + item,
            uiPreferences = snapshot.uiPreferences.copy(steamEnrollments = snapshot.uiPreferences.steamEnrollments.filterNot { it.id == expected.id }))
        val expectedCommit = snapshotForPersistence(next)
        try { persist(next) { maintenanceGuard(access) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { if (sessionAccess.value != access || snapshot != expectedCommit) throw failure }
        item
    }

    suspend fun saveSteamOperations(value: com.monicapass.kmp.steam.SteamOperationJournal,
        expected: com.monicapass.kmp.steam.SteamOperationJournal, expectedGeneration: Long) = withVaultLock {
        val access = sessionAccess.value
        maintenanceGuard(access)
        check(access.generation == expectedGeneration && snapshot.uiPreferences.steamOperations == expected)
        persist(snapshot.copy(revision = snapshot.revision + 1,
            uiPreferences = snapshot.uiPreferences.copy(steamOperations = value))) { maintenanceGuard(access) }
    }

    /** The submission journal commits before networking and updates only its own preference field. */
    suspend fun saveSendPreferences(preferences: com.monicapass.kmp.send.BitwardenSendPreferences,
        expectedGeneration: Long, expected: com.monicapass.kmp.send.BitwardenSendPreferences? = null) = withVaultLock {
        val access = sessionAccess.value
        maintenanceGuard(access)
        check(access.generation == expectedGeneration) { "Send session changed" }
        check(expected == null || snapshot.uiPreferences.bitwardenSend == expected) { "Send state changed; reopen the vault" }
        persist(snapshot.copy(revision = snapshot.revision + 1,
            uiPreferences = snapshot.uiPreferences.copy(bitwardenSend = preferences))) { maintenanceGuard(access) }
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    suspend fun exportPortableData(exportedAtEpochMillis: Long): PortableVaultData = withVaultLock withLock@{
        requireUnlocked()
        val access = sessionAccess.value
        val payloads = linkedMapOf<String, String>()
        var total = 0L
        for (attachment in (snapshot.entries.flatMap { it.attachments } + snapshot.secureItems.flatMap { it.attachments })
            .filter { !it.isDeleted && it.source == VaultAttachment.SOURCE_LOCAL }.distinctBy { it.id }) {
            val bytes = readSavedDetailAttachment(listOf(attachment), attachment.id)
            try {
                total += bytes.size
                require(total <= 64L * 1024 * 1024) { "Portable attachment export is too large" }
                payloads[attachment.id] = kotlin.io.encoding.Base64.Default.encode(bytes)
            } finally { crypto.clear(bytes) }
        }
        checkSessionUnchanged(access)
        PortableVaultData(
            exportedAtEpochMillis = exportedAtEpochMillis,
            entries = snapshot.entries.toList(),
            categories = snapshot.categories.toList(),
            secureItems = snapshot.secureItems.toList(),
            passkeys = snapshot.passkeys.toList(),
            attachmentPayloads = payloads,
            androidBackupExtras = snapshot.androidBackupExtras,
        ).also(PortableVaultData::validate)
    }

    internal suspend fun reviewPortableImport(data: PortableVaultData, mode: PortableImportMode, target: ImportTarget) = withVaultLock {
        validatePortableImport(data, mode, target)
        fun <T> affected(existing: List<T>, incoming: List<T>, id: (T) -> String): Int {
            if (mode == PortableImportMode.REPLACE) return existing.size
            val ids = incoming.mapTo(hashSetOf(), id)
            return existing.count { id(it) in ids }
        }
        affected(snapshot.entries, data.entries, VaultEntry::id) +
            affected(snapshot.categories, data.categories, VaultCategory::id) +
            affected(snapshot.secureItems, data.secureItems, VaultSecureItem::id) +
            affected(snapshot.passkeys, data.passkeys, VaultPasskey::id)
    }

    private fun validatePortableImport(data: PortableVaultData, mode: PortableImportMode, target: ImportTarget?) {
        requireUnlocked()
        if (target != null && (target.generation != sessionGeneration || target.revision != snapshot.revision))
            throw TransferBlocked(TransferIssue.CHANGED)
        data.validate()
        data.checkImportLinks(mode, snapshot.entries, snapshot.secureItems)
        data.passkeys.forEach(crypto::validatePasskeyMaterial)
        require(data.passkeys.filter { it.software }.distinctBy { it.credentialId }.size == data.passkeys.count { it.software })
        data.passkeys.forEach { incoming ->
            require(snapshot.passkeys.none { old -> (old.software || incoming.software) &&
                old.credentialId == incoming.credentialId && old.id != incoming.id }) { "Conflicting credential identity" }
        }
        if (mode == PortableImportMode.MERGE) {
            require(data.passkeys.none { incoming -> incoming.androidBackupMetadata != null && snapshot.passkeys.any { old ->
                (old.id == incoming.id || old.credentialId == incoming.credentialId) && old != incoming
            } }) { "Android Passkey conflicts with an existing credential; use a separate vault or explicit replacement" }
            require(data.entries.none { incoming -> incoming.androidBackupMetadata != null && snapshot.entries.any { old ->
                old.id == incoming.id && (old.copy(attachments = incoming.attachments) != incoming ||
                    !sameAndroidAttachments(old.attachments, incoming.attachments))
            } } && data.secureItems.none { incoming -> incoming.androidBackupMetadata != null && snapshot.secureItems.any { old ->
                old.id == incoming.id && (old.copy(attachments = incoming.attachments, imageReferences = incoming.imageReferences) != incoming ||
                    !sameAndroidAttachments(old.attachments, incoming.attachments) ||
                    old.androidImageTargets() != incoming.androidImageTargets())
            } }) { "Android record IDs conflict with existing content; use a separate vault or explicit replacement" }
            mergeAndroidAssets(snapshot.androidBackupExtras, data.androidBackupExtras)
        }
    }

    suspend fun importPortableData(
        data: PortableVaultData,
        mode: PortableImportMode,
        importedAtEpochMillis: Long,
        target: ImportTarget? = null,
    ) = withVaultLock withLock@{
        validatePortableImport(data, mode, target)
        val originalAttachmentIds = (data.entries.flatMap { it.attachments } + data.secureItems.flatMap { it.attachments }).mapTo(hashSetOf()) { it.id }
        val materialized = materializePortableAttachments(data)
        try {
        val importedSecureItems = materialized.secureItems.map { item ->
            item.normalized(
                nowEpochMillis = item.updatedAtEpochMillis.takeIf { it > 0 } ?: importedAtEpochMillis,
            )
        }
        val importedPasskeys = data.passkeys.map { passkey ->
            passkey.normalized(
                existing = snapshot.passkeys.firstOrNull { it.id == passkey.id },
                nowEpochMillis = passkey.lastUsedAtEpochMillis.takeIf { it > 0 }
                    ?: importedAtEpochMillis,
            )
        }
        val updated = when (mode) {
            PortableImportMode.REPLACE -> VaultSnapshot(
                providerConnections = snapshot.providerConnections,
                revision = snapshot.revision + 1,
                entries = materialized.entries,
                categories = data.categories,
                secureItems = importedSecureItems,
                passkeys = importedPasskeys,
                androidBackupExtras = data.androidBackupExtras,
            )
            PortableImportMode.MERGE -> snapshot.copy(
                revision = snapshot.revision + 1,
                entries = mergeById(snapshot.entries, materialized.entries, VaultEntry::id),
                loginNoteHistory = snapshot.loginNoteHistory - materialized.entries.map { it.id }.toSet(),
                categories = mergeById(snapshot.categories, data.categories, VaultCategory::id),
                secureItems = mergeById(
                    snapshot.secureItems,
                    importedSecureItems,
                    VaultSecureItem::id,
                ),
                passkeys = mergeById(snapshot.passkeys, importedPasskeys, VaultPasskey::id),
                androidBackupExtras = mergeAndroidAssets(snapshot.androidBackupExtras, data.androidBackupExtras),
            )
        }
        persist(updated)
        } catch (failure: Throwable) {
            // Keep blobs if the snapshot write committed before reporting failure, or its outcome is unknown.
            if (sessionAccess.value.unlocked) withContext(NonCancellable) {
                (materialized.entries.flatMap { it.attachments } + materialized.secureItems.flatMap { it.attachments })
                    .filter { attachment -> attachment.id !in originalAttachmentIds && !attachmentIsReferenced(attachment.id) }
                    .forEach { runCatching { attachmentStorage.delete(it.id) } }
            }
            throw failure
        }
    }

    // Materialization assigns a fresh local ID, key and path. The ordered files and their digests must still agree.
    private fun sameAndroidAttachments(saved: List<VaultAttachment>, incoming: List<VaultAttachment>): Boolean =
        saved.size == incoming.size && saved.indices.all { index ->
            val local = saved[index]
            val archive = incoming[index]
            !local.sha256Hex.isNullOrBlank() && local.copy(
                id = archive.id, wrappedCek = archive.wrappedCek, localPath = archive.localPath,
            ) == archive
        }

    // Resolve each image against its own record. Literal legacy names must never match a generated attachment ID.
    private fun VaultSecureItem.androidImageTargets(): List<Pair<Int?, String?>> {
        if (imageReferences.isEmpty()) return emptyList()
        val positions = attachments.withIndex().associate { it.value.id to it.index }
        return imageReferences.map { reference ->
            val position = positions[reference]
            position to reference.takeIf { position == null }
        }
    }

    private fun mergeAndroidAssets(old: Map<String, String>, incoming: Map<String, String>): Map<String, String> {
        require(incoming.keys.none { it in old && old[it] != incoming[it] }) {
            "Retained Android assets conflict; use a separate vault or replacement import"
        }
        return old + incoming
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private suspend fun materializePortableAttachments(data: PortableVaultData): PortableVaultData {
        val access = sessionAccess.value
        val created = mutableListOf<String>()
        val replacements = linkedMapOf<String, VaultAttachment>()
        val attachments = data.entries.flatMap { it.attachments } + data.secureItems.flatMap { it.attachments }
        require(attachments.groupBy { it.id }.values.all { values -> values.distinct().size == 1 }) { "Conflicting portable attachment identities" }
        require(data.attachmentPayloads.keys.all { id -> attachments.any { it.id == id && it.source == VaultAttachment.SOURCE_LOCAL } }) {
            "Unowned portable attachment payload"
        }
        try {
            for (attachment in attachments.distinctBy { it.id }) {
                val text = data.attachmentPayloads[attachment.id]
                if (text == null) {
                    if (attachment.source == VaultAttachment.SOURCE_LOCAL && !attachment.isDeleted) {
                        if ((snapshot.entries.flatMap { it.attachments } + snapshot.secureItems.flatMap { it.attachments }).none { it == attachment })
                            throw TransferBlocked(TransferIssue.ATTACHMENTS)
                        val bytes = readSavedDetailAttachment(listOf(attachment), attachment.id)
                        crypto.clear(bytes)
                    }
                    continue
                }
                require(text.length <= 45 * 1024 * 1024)
                val bytes = kotlin.io.encoding.Base64.Default.decode(text)
                try {
                    require(bytes.size.toLong() == attachment.sizeBytes && bytes.size <= 32 * 1024 * 1024)
                    val digest = crypto.sha256(bytes)
                    try { require(attachment.sha256Hex == null || digest.toHex().equals(attachment.sha256Hex, true)) { "Portable attachment digest differs" } }
                    finally { crypto.clear(digest) }
                    val id = "import-${createEntryId()}"
                    created += id
                    val blob = putAttachmentContentLocked(id, bytes, null, access.generation)
                    replacements[attachment.id] = attachment.copy(id = id, wrappedCek = blob.wrappedCek,
                        localPath = blob.encryptedPath, sha256Hex = blob.sha256Hex, downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED)
                } finally { crypto.clear(bytes) }
            }
            checkSessionUnchanged(access)
            return data.copy(entries = data.entries.map { entry -> entry.copy(attachments = entry.attachments.map { replacements[it.id] ?: it }) },
                secureItems = data.secureItems.map { item -> item.copy(attachments = item.attachments.map { replacements[it.id] ?: it },
                    imageReferences = item.imageReferences.map { replacements[it]?.id ?: it }) }, attachmentPayloads = emptyMap())
        } catch (failure: Throwable) {
            withContext(NonCancellable) { created.forEach { runCatching { attachmentStorage.delete(it) } } }
            throw failure
        }
    }

    /**
     * Decode a user-selected Monica Android migration file while the vault is
     * unlocked. This method deliberately does not persist anything; callers
     * must show the returned preview and invoke [importPortableData] only after
     * explicit confirmation.
     */
    suspend fun decodeMonicaAndroidMigration(
        encoded: ByteArray,
        password: String,
        importedAtEpochMillis: Long,
    ): MonicaAndroidMigrationResult = withVaultLock withLock@{
        requireUnlocked()
        val mdbxCodec = MdbxMigrationBundleCodec(crypto)
        if (mdbxCodec.isMdbxBundle(encoded)) {
            val imported = mdbxCodec.decode(encoded, password, importedAtEpochMillis)
            val usable = imported.data.passkeys.filter { it.software && it.signCount == 0L && it.isBackupEligible }
            val pendingPasskeys = imported.passkeyMaterials.filter { it.passkey !in usable }.mapIndexed { index, material ->
                MonicaMigrationSkippedItem(
                    recordNumber = index + 1,
                    legacyId = null,
                    itemType = "PASSKEY",
                    title = material.passkey.displayTitle(),
                    reason = "MDBX 私钥仍属于原平台，需在目标平台重新注册后才能使用",
                )
            }
            return@withLock MonicaAndroidMigrationResult(
                data = imported.data.copy(passkeys = usable),
                preview = MonicaMigrationPreview(
                    sourceName = "Monica MDBX-1 authenticated migration bundle",
                    authenticated = true,
                    passwordCount = imported.data.entries.size,
                    secureItemCount = imported.data.secureItems.size,
                    passkeyCount = usable.size,
                    skippedItems = pendingPasskeys + imported.skippedEntryIds.mapIndexed { index, entryId ->
                        MonicaMigrationSkippedItem(
                            recordNumber = pendingPasskeys.size + index + 1,
                            legacyId = null,
                            itemType = "MDBX",
                            title = entryId,
                            reason = "MDBX entry type is unsupported by the KMP domain",
                        )
                    },
                ),
            )
        }
        val androidCodec = MonicaAndroidMigrationCodec(crypto)
        if (androidCodec.isAuthenticatedBundle(encoded)) {
            androidCodec.decodeAuthenticatedBundle(encoded, password)
        } else if (
            androidCodec.isOriginalEncryptedBackup(encoded) ||
            androidCodec.looksLikeZip(encoded)
        ) {
            androidCodec.decodeOriginalAndroidBackup(encoded, password, importedAtEpochMillis)
        } else {
            androidCodec.decodeLegacyCsv(encoded, importedAtEpochMillis)
        }
    }

    private fun nearbyDigest(row: NearbyRecord): String {
        if (row.nativeId != null && row.isDeleted) return "trash:" + row.type
        val canonical = if (row.expanded) json.encodeToString(row.content())
            else json.encodeToString(checkNotNull(row.login).nearbyContent())
        val bytes = canonical.encodeToByteArray()
        return try { maintenanceHash(bytes) } finally { crypto.clear(bytes) }
    }

    private fun eligibleNearbyRows(): List<VaultEntry> {
        val bound = snapshot.passkeys.mapNotNull { it.boundPasswordId }.toSet() +
            snapshot.secureItems.mapNotNull { it.authenticator?.boundPasswordId }
        val legacy = snapshot.passkeys.mapNotNull { it.legacyBoundPasswordId }.toSet() +
            snapshot.secureItems.mapNotNull { it.authenticator?.legacyBoundPasswordId }
        return snapshot.entries.filter { it.simpleNearbyLogin() && it.id !in bound && it.legacyAndroidId !in legacy }
    }

    private fun nearbyRows(full: Boolean): List<NearbyRecord> = buildList {
        val folders = if (full) snapshot.categories.syncPaths() else emptyMap()
        for ((id, path) in folders) add(NearbyRecord(path = path, folderId = id))
        for (entry in eligibleNearbyRows()) {
            val row = NearbyRecord(login = entry, path = folders[entry.categoryId].orEmpty())
            if (full || !row.expanded) add(row)
        }
        if (full) for (item in snapshot.secureItems) {
            if (item.nearbyEligible()) add(NearbyRecord(secure = item, path = folders[item.categoryId].orEmpty()))
        }
    }

    private fun pairedDevices() = listOfNotNull(snapshot.nearbyPeer) + snapshot.nearbyDevices

    private fun checkPeer(generation: Long, peer: NearbyPeer) {
        requireUnlocked()
        check(generation == sessionGeneration && peer in pairedDevices())
    }

    private fun VaultSnapshot.withDevices(devices: List<NearbyPeer>) = copy(
        nearbyPeer = devices.firstOrNull(), nearbyDevices = devices.drop(1), revision = revision + 1,
    )

    private fun VaultSnapshot.withPeer(peer: NearbyPeer) = withDevices(
        pairedDevices().map { if (it.pairId == peer.pairId) peer else it },
    )

    internal suspend fun automaticDevices(generation: Long) = withVaultLock {
        if (!isUnlocked || generation != sessionGeneration) return@withVaultLock emptyList<String>()
        pairedDevices().filter { !it.rtc && it.automatic }.map { it.pairId }
    }

    internal suspend fun rtcDevices(generation: Long) = withVaultLock {
        requireUnlocked()
        check(generation == sessionGeneration)
        pairedDevices().filter { it.rtc }
    }

    internal suspend fun nearbySnapshot(generation: Long, pairId: String? = null, database: NearbyDatabase? = null): NearbySnapshot {
        val peer = withVaultLock {
            requireUnlocked()
            check(generation == sessionGeneration)
            if (pairId == null) pairedDevices().firstOrNull { !it.rtc } else pairedDevices().single { it.pairId == pairId }
        }
        val external = if (peer?.database != null && peer.database == database?.identity) {
            try { database.records() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        } else null
        return withVaultLock {
            requireUnlocked()
            check(generation == sessionGeneration)
            val devices = pairedDevices().filter { it.rtc == (peer?.rtc == true) }
            if (peer != null) checkPeer(generation, peer)
            if (peer?.database != null && external == null) {
                return@withVaultLock NearbySnapshot(peer, emptyList(), devices = devices, unavailable = true)
            }
            if (peer != null && external == null && peer.pairId in snapshot.cleanNearbyPairs) {
                return@withVaultLock NearbySnapshot(peer, emptyList(), devices = devices,
                    availableAssets = snapshot.cleanNearbyPairs.getValue(peer.pairId))
            }
            val availableAssets = mutableMapOf<String, VaultAttachment>()
            val rows = mutableListOf<NearbyRecord>()
            val changes = mutableListOf<NearbyChange>()
            val pending = peer?.reviews.orEmpty().toMutableMap()
            for (row in external ?: nearbyRows(peer?.fullVault == true)) {
                val baseline = peer?.received?.get(row.id)
                val remote = pending.remove(row.id)
                if (remote != null) {
                    changes += NearbyChange(row, remote, baseline == null || baseline != nearbyDigest(row))
                    continue
                }
                if (row.trash != null && row.id !in peer?.nativeSent.orEmpty()) continue
                if (baseline == null && (row.isDeleted || row.imported)) continue
                if (baseline != null && baseline == nearbyDigest(row)) {
                    // Advertise only verified bytes already shared with this peer.
                    if (external == null) for (file in row.files) {
                        val hash = checkNotNull(file.sha256Hex).lowercase()
                        if (hash in availableAssets || availableAssets.size >= 8_000) continue
                        // Acknowledged rows already passed hash verification on send/receive.
                        // Recheck the local blob only if a changed record needs it.
                        if (hash !in snapshot.unavailableNearbyAssets) availableAssets[hash] = file
                    }
                    continue
                }
                rows += row
            }
            if (external != null) pending.forEach { (id, row) ->
                if (id !in peer!!.received && !row.isDeleted) changes += NearbyChange(row.nativeCopy(id), row, addition = true)
            }
            if (peer != null && external == null && rows.isEmpty() && changes.isEmpty()) {
                snapshot.cleanNearbyPairs[peer.pairId] = availableAssets
            }
            val sourceEntries = snapshot.entries
            val sourceItems = snapshot.secureItems
            val (returning, entries) = rows.mapNotNull { it.login }.partition { it.id.startsWith("nearby-") }
            NearbySnapshot(peer, entries, returning, devices, changes, rows, availableAssets = availableAssets, readAsset = { row, file ->
                if (external != null) checkNotNull(database).readAsset(row, file) else withVaultLock {
                    checkPeer(generation, checkNotNull(peer))
                    check(peer.fullVault && sourceEntries === snapshot.entries && sourceItems === snapshot.secureItems)
                    readSavedDetailAttachment(row.files, file.id)
                }
            })
        }
    }

    private suspend fun removeNearbyBlobs(files: Collection<String>) = withContext(NonCancellable) {
        if (files.isEmpty()) return@withContext
        val unused = files.toHashSet()
        fun retain(files: List<VaultAttachment>) { files.forEach { unused.remove(it.id) } }
        snapshot.entries.forEach { retain(it.attachments) }
        snapshot.secureItems.forEach { retain(it.attachments) }
        snapshot.noteDrafts.forEach { retain(it.item.attachments) }
        pairedDevices().forEach { device -> device.reviews.values.forEach { retain(it.files) } }
        for (id in unused) {
            runCatching { attachmentStorage.delete(id) }.getOrNull()
        }
    }

    private suspend fun discardReviewed(peer: NearbyPeer) {
        removeNearbyBlobs(peer.reviews.values.flatMap { row -> row.files.map { it.id } })
    }

    internal suspend fun saveNearbyPeer(generation: Long, expected: NearbyPeer?, next: NearbyPeer?,
        checkAccess: suspend () -> Unit = {}) = withVaultLock {
        requireUnlocked()
        check(generation == sessionGeneration)
        val devices = pairedDevices()
        if (expected != null) checkPeer(generation, expected)
        if (next == expected) return@withVaultLock
        val updated = when {
            next == null -> devices - checkNotNull(expected)
            expected == null -> {
                check(devices.size < MAX_NEARBY_DEVICES && devices.none { it.pairId == next.pairId || it.rtc == next.rtc && it.remoteId == next.remoteId })
                listOf(next) + devices
            }
            else -> {
                check(next.pairId == expected.pairId && next.remoteId == expected.remoteId && next.rtc == expected.rtc)
                devices.map { if (it == expected) next else it }
            }
        }
        if (expected != null && next != null && (expected.database != next.database || expected.fullVault != next.fullVault)) {
            check(expected.reviews.isEmpty() && !next.automatic && next.checkpoint == null)
        }
        checkAccess()
        persist(snapshot.withDevices(updated))
        if (next == null) discardReviewed(checkNotNull(expected))
    }

    internal suspend fun confirmNearby(generation: Long, peer: NearbyPeer, sent: List<VaultEntry>) =
        confirmNearbyRecords(generation, peer, sent.map { NearbyRecord(login = it) })

    internal suspend fun confirmNearbyRecords(generation: Long, peer: NearbyPeer, sent: List<NearbyRecord>,
        checkAccess: suspend () -> Unit = {}) = withVaultLock {
        checkPeer(generation, peer)
        if (sent.isEmpty() && peer.checkpoint == null) return@withVaultLock peer
        val baseline = peer.received.toMutableMap()
        val remote = peer.remoteDigests.toMutableMap()
        // A simultaneous incoming edit still awaits a decision. Record only the
        // version actually sent, even if the user edited it again during transfer.
        val pending = peer.reviews
        val nativeSent = peer.nativeSent.toMutableSet()
        for (row in sent) if (row.id !in pending) {
            if (row.nativeId != null && row.folderId == null && !row.isDeleted) nativeSent.add(row.id)
            else nativeSent.remove(row.id)
            baseline[row.id] = nearbyDigest(row)
            remote.remove(row.id)
        }
        val next = peer.copy(received = baseline, remoteDigests = remote, checkpoint = null, nativeSent = nativeSent)
        checkAccess()
        if (next != peer) persist(snapshot.withPeer(next))
        next
    }

    private suspend fun stageNearby(row: NearbyRecord, incoming: NearbyReceived, generation: Long,
        created: MutableList<String>, local: NearbyRecord? = null): NearbyRecord {
        if (row.files.isEmpty()) return row
        val reusable = local?.files.orEmpty().mapTo(hashSetOf()) { it.id }
        val files = row.files.associate { file ->
            val retained = incoming.localAssets[file.sha256Hex]
            val bytes = if (retained == null) incoming.readAsset(file) else try {
                readSavedDetailAttachment(listOf(retained), retained.id)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                snapshot.cleanNearbyPairs.clear()
                snapshot.unavailableNearbyAssets.add(checkNotNull(file.sha256Hex))
                throw failure
            }
            try {
                require(bytes.size.toLong() == file.sizeBytes)
                // readSavedDetailAttachment already verified the digest. Reuse only a blob
                // owned by this record, at most once even if multiple files have the same hash.
                if (retained != null && retained.sha256Hex.equals(file.sha256Hex, true) && reusable.remove(retained.id)) {
                    return@associate file.id to retained.copy(fileName = file.fileName, mimeType = file.mimeType,
                        walletPhotoRole = file.walletPhotoRole, updatedAtEpochMillis = file.updatedAtEpochMillis)
                }
                require(maintenanceHash(bytes).equals(file.sha256Hex, true))
                val id = "nearby-file-" + createEntryId()
                val blob = putAttachmentContentLocked(id, bytes, null, generation) { created += id }
                file.id to file.copy(id = id, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                    downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED)
            } finally { crypto.clear(bytes) }
        }
        return row.replaceFiles(files)
    }

    internal suspend fun receiveNearby(generation: Long, peer: NearbyPeer, incoming: NearbyReceived,
        database: NearbyDatabase? = null, checkAccess: suspend () -> Unit = {}): NearbyReview {
        val external = if (peer.database != null) checkNotNull(database).also { check(it.identity == peer.database) }.records() else null
        return withVaultLock {
            checkPeer(generation, peer)
            if (incoming.records.isEmpty() && incoming.deferredVersions.isEmpty()) return@withVaultLock NearbyReview(peer, 0, incoming.skipped, emptyList())
            val eligible = (external ?: nearbyRows(peer.fullVault)).associateBy { it.id }
            val ids = (snapshot.entries.map { it.id } + snapshot.secureItems.map { it.id } + snapshot.categories.map { it.id }).toHashSet()
            fun identity(entry: VaultEntry) = Triple(entry.title.trim().lowercase(), entry.username, entry.website.trim())
            val known = snapshot.entries.mapTo(hashSetOf(), ::identity)
            val seen = hashSetOf<String>()
            val added = mutableListOf<NearbyRecord>()
            val folders = NearbyFolders(snapshot.categories, ::createEntryId)
            val changes = mutableListOf<NearbyChange>()
            val received = peer.received.toMutableMap()
            val pending = peer.reviews.toMutableMap()
            val clocks = peer.clocks.toMutableMap()
            val remoteDigests = peer.remoteDigests.toMutableMap()
            val versions = peer.wireVersions.toMutableMap()
            val deferred = peer.deferredVersions.toMutableMap()
            val extras = peer.wireExtras.toMutableMap()
            deferred.putAll(incoming.deferredVersions)
            require(deferred.size <= 50_000)
            fun rememberVersion(row: NearbyRecord, id: String) {
                val version = incoming.wireVersions[row.id] ?: return
                // Reserve room for attachment hashes and the envelope in the 8 MiB helper frame.
                val global = row.id.removePrefix("nearby-")
                deferred.remove(global)
                if (peer.rtc) {
                    val extra = incoming.extras[row.id]
                    if (extra == null) extras.remove(id) else extras[id] = extra
                }
                if (versions.size < 50_000 || global in versions) versions[global] = version
            }
            val created = mutableListOf<String>()
            var writing = false
            try {
                for (row in incoming.records.sortedBy { if (it.folderId == null) Int.MAX_VALUE else it.path.size }) {
                    if (!row.imported || (row.expanded && !peer.fullVault) || row.login?.simpleNearbyLogin() == false ||
                        row.secure?.nearbyEligible() == false || (row.folderId != null && row.folderDeleted)) continue
                    val id = incoming.bindings[row.id] ?: if (external != null) row.id.removePrefix("nearby-") else row.id
                    if (!seen.add(id)) continue
                    val observed = clocks[id]
                    val clock = incoming.clocks[row.id]
                    if (observed != null && clock != null && observed.covers(clock) &&
                        (observed != clock || id !in pending)) {
                        if (observed == clock && id in received) rememberVersion(row, id)
                        continue
                    }
                    val local = eligible[id]
                    val baseline = received[id]
                    val digest = nearbyDigest(row)
                    if (local != null) {
                        if (local.type != row.type) continue
                        val current = nearbyDigest(local)
                        if (baseline == null && (row.isDeleted || local.isDeleted ||
                            local.imported && (local.folderId == null || current != digest))) continue
                        when {
                            current == digest -> {
                                received[id] = digest
                                pending.remove(id)
                                remoteDigests.remove(id)
                            }
                            digest == baseline || digest == remoteDigests[id] -> pending.remove(id)
                            else -> {
                                val candidate = if (observed != null && observed == clock) pending.getValue(id)
                                    else stageNearby(row, incoming, generation, created, local.takeIf { external == null })
                                pending[id] = candidate
                                changes += NearbyChange(local, candidate, current != baseline)
                            }
                        }
                    } else if (external != null && !row.isDeleted && baseline == null && digest != remoteDigests[id]) {
                        val candidate = stageNearby(row, incoming, generation, created)
                        pending[id] = candidate
                        changes += NearbyChange(candidate.nativeCopy(id), candidate, addition = true)
                    } else if (external == null && !row.isDeleted && id == row.id && baseline == null && ids.add(id) &&
                        (row.login == null || known.add(identity(row.login)))) {
                        val installed = folders.install(stageNearby(row, incoming, generation, created))
                        added += installed
                        received[installed.id] = nearbyDigest(installed)
                    } else continue
                    if (clock != null) clocks[id] = clock
                    rememberVersion(row, id)
                }
                val next = peer.copy(received = received, pending = emptyMap(), queued = pending, clocks = clocks,
                    remoteDigests = remoteDigests, wireVersions = versions, deferredVersions = deferred, wireExtras = extras)
                if (added.isNotEmpty() || next != peer) {
                    checkAccess()
                    writing = true
                    persist(snapshot.copy(entries = snapshot.entries + added.mapNotNull { it.login },
                        secureItems = snapshot.secureItems + added.mapNotNull { it.secure }, categories = folders.values.values.toList()).withPeer(next))
                    discardReviewed(peer)
                }
                NearbyReview(next, added.size, incoming.skipped + incoming.records.size - added.size - changes.size, changes, added)
            } catch (failure: Throwable) {
                // A write may fail after atomic replacement. Only the reconciled snapshot
                // can tell us which staged files are safe to release after a write attempt.
                if (!writing || (isUnlocked && generation == sessionGeneration)) removeNearbyBlobs(created)
                throw failure
            }
        }
    }

    private fun mergeNearbyLogin(local: VaultEntry, remote: VaultEntry, now: Long): VaultEntry {
        val changed = local.copy(
            customFields = remote.customFields, attachments = remote.attachments,
            title = remote.title, username = remote.username, password = remote.password,
            website = remote.website, websites = if (local.website == remote.website) local.websites else emptyList(),
            notes = remote.notes, category = remote.category, isFavorite = remote.isFavorite,
            appPackageName = remote.appPackageName, appName = remote.appName, email = remote.email,
            phone = remote.phone, addressLine = remote.addressLine, city = remote.city, state = remote.state,
            zipCode = remote.zipCode, country = remote.country, isDeleted = remote.isDeleted,
            deletedAtEpochMillis = if (remote.isDeleted) local.deletedAtEpochMillis ?: now else null,
            updatedAtEpochMillis = now,
        )
        val history = (local.passwordHistory + remote.passwordHistory).distinctBy { it.password to it.lastUsedAtEpochMillis }
            .sortedByDescending { it.lastUsedAtEpochMillis }.toMutableList()
        if (local.password != remote.password && remote.passwordHistory.none { it.password == local.password }) {
            history.add(0, VaultPasswordHistoryEntry(createEntryId(), local.password, now))
        }
        return changed.copy(passwordHistory = history.take(maxOf(DEFAULT_HISTORY_LIMIT,
            local.passwordHistory.size, remote.passwordHistory.size)))
    }

    internal suspend fun applyNearby(generation: Long, review: NearbyReview, selected: Set<String>, now: Long,
        database: NearbyDatabase? = null) {
        val peer = review.peer
        val external = if (peer.database != null) checkNotNull(database).also { check(it.identity == peer.database) } else null
        val records = external?.records()?.associateBy { it.id }
        val accepted = mutableMapOf<String, NearbyRecord>()
        val pending = peer.reviews.toMutableMap()
        val received = peer.received.toMutableMap()
        val remoteDigests = peer.remoteDigests.toMutableMap()
        withVaultLock {
            checkPeer(generation, peer)
            val eligible = records ?: nearbyRows(peer.fullVault).associateBy { it.id }
            check(review.changes.isNotEmpty())
            for (change in review.changes) {
                val local = change.local
                val remote = change.remote
                val id = local.id
                if (change.addition) check(external != null && id !in eligible && id !in received)
                else check(eligible[id] == local)
                check(pending.remove(id) == remote)
                val digest = nearbyDigest(remote)
                remoteDigests[id] = digest
                if (id !in selected) {
                    if (!change.addition) received[id] = digest
                    continue
                }
                accepted[id] = when {
                    change.addition || local.trash != null -> remote.nativeCopy(id)
                    local.login != null -> remote.copy(login = mergeNearbyLogin(local.login, checkNotNull(remote.login), now))
                    local.secure != null -> remote.copy(secure = checkNotNull(remote.secure).copy(id = id,
                        createdAtEpochMillis = local.secure.createdAtEpochMillis, updatedAtEpochMillis = now,
                        legacyAndroidId = local.secure.legacyAndroidId, androidBackupMetadata = local.secure.androidBackupMetadata))
                    else -> remote.copy(folderId = id)
                }
            }
            check(accepted.keys == selected)
        }
        if (external != null && accepted.isNotEmpty()) {
            try {
                val ordered = accepted.map { (id, row) -> row.nativeCopy(id) }
                    .sortedBy { if (it.folderId == null) Int.MAX_VALUE else it.path.size }
                external.apply(checkNotNull(records), ordered, { withVaultLock { checkPeer(generation, peer) } }) { row, file ->
                    withVaultLock {
                        checkPeer(generation, peer)
                        readSavedDetailAttachment(row.files, file.id)
                    }
                }
                // Native restore first reveals the retained original. A different remote
                // body needs a fresh review against that original before overwriting it.
                val restored = accepted.keys.filter { records[it]?.trash != null && !accepted.getValue(it).isDeleted }
                if (restored.isNotEmpty()) {
                    val actual = external.records().associateBy { it.id }
                    for (id in restored) if (actual[id]?.let(::nearbyDigest) != remoteDigests[id]) {
                        pending[id] = peer.reviews.getValue(id)
                        remoteDigests.remove(id)
                        accepted.remove(id)
                    }
                }
            } finally { external.refresh() }
        }
        withVaultLock {
            checkPeer(generation, peer)
            val folders = NearbyFolders(snapshot.categories, ::createEntryId)
            val eligible = if (external == null) nearbyRows(peer.fullVault).associateBy { it.id } else emptyMap()
            val replacements = mutableMapOf<String, VaultEntry>()
            val items = mutableMapOf<String, VaultSecureItem>()
            for (change in review.changes) {
                val id = change.local.id
                if (external == null) check(eligible[id] == change.local)
                val row = accepted[id] ?: continue
                val installed = if (external != null) row.nativeCopy(id) else folders.install(row, id)
                received[id] = nearbyDigest(installed)
                if (received[id] == remoteDigests[id]) remoteDigests.remove(id)
                if (external == null) {
                    installed.login?.let { replacements[id] = it }
                    installed.secure?.let { items[id] = it }
                }
            }
            val next = peer.copy(received = received, remoteDigests = remoteDigests, pending = emptyMap(), queued = pending,
                nativeSent = peer.nativeSent - selected)
            val notes = snapshot.loginNoteHistory.recordNoteChanges(snapshot.entries.associateBy { it.id }, replacements.values.toList(), now)
            val updatedEntries = snapshot.entries.map { original ->
                val entry = replacements[original.id] ?: original
                val folder = folders.values[entry.categoryId]
                if (folder?.nearbyPath.isNullOrEmpty() || entry.category == folder?.name) entry
                else entry.copy(category = checkNotNull(folder).name)
            }
            persist(snapshot.copy(entries = updatedEntries, categories = folders.values.values.toList(),
                secureItems = snapshot.secureItems.map { items[it.id] ?: it }, loginNoteHistory = notes).withPeer(next))
            discardReviewed(peer)
            if (external == null) {
                removeNearbyBlobs(accepted.keys.flatMap { id -> eligible.getValue(id).files.map { it.id } })
            }
        }
    }

    suspend fun upsert(entry: VaultEntry) = withVaultLock withLock@{
        val entries = snapshot.entries.associateByTo(linkedMapOf(), VaultEntry::id)
        requireUnlocked()
        entries[entry.id] = entry
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = entries.values.toList()))
    }

    suspend fun saveEntry(
        entry: VaultEntry,
        changedAtEpochMillis: Long,
        historyLimit: Int = DEFAULT_HISTORY_LIMIT,
        expectedSessionGeneration: Long? = null,
    ) = withVaultLock withLock@{
        require(historyLimit >= 0)
        requireUnlocked()
        if (expectedSessionGeneration != null && sessionAccess.value.generation != expectedSessionGeneration) {
            throw VaultLockedException()
        }
        val entries = snapshot.entries.associateByTo(linkedMapOf(), VaultEntry::id)
        val existing = entries[entry.id]
        val normalized = savedPasswordEntry(entry, existing, changedAtEpochMillis, historyLimit, ::createEntryId)
        val notes = snapshot.loginNoteHistory.recordNoteChanges(entries, listOf(normalized), changedAtEpochMillis)
        entries[entry.id] = normalized
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = entries.values.toList(), loginNoteHistory = notes))
    }


    suspend fun applyLocalMutation(mutation: com.monicapass.kmp.domain.LocalVaultMutation, now: Long) = withVaultLock {
        requireUnlocked()
        val updated = com.monicapass.kmp.domain.applyLocalVaultMutation(snapshot.entries, snapshot.categories, snapshot.secureItems, mutation, now, ::createEntryId)
        if (updated != snapshot.entries) persist(snapshot.copy(revision = snapshot.revision + 1, entries = updated))
    }

    suspend fun savePasswordProject(
        values: List<VaultEntry>, existingIds: Set<String>, now: Long, removedEntryIds: Set<String> = emptySet(), expectedEntries: List<VaultEntry>? = null,
        attachmentDraftOwners: Map<String, String> = emptyMap(),
        acceptObservedCommit: Boolean = false,
        expectedProjectMembers: List<VaultEntry>? = null,
        expectedNoteVersion: LoginNoteVersion? = null,
        expectedRevision: Long? = null,
        accessIsCurrent: () -> Boolean = { true },
    ) = withVaultLock {
        requireUnlocked()
        require(accessIsCurrent()) { "Password editor changed" }
        require(expectedRevision == null || snapshot.revision == expectedRevision) { "Vault changed" }
        expectedProjectMembers?.let { verifyPasswordProjectMembersLocked(it) }
        expectedNoteVersion?.let { version ->
            val entry = values.single()
            require(entry.notes == version.text && version in snapshot.loginNoteHistory[entry.id].orEmpty())
        }
        val savingGeneration = sessionGeneration
        require(values.isNotEmpty() && values.map { it.id }.distinct().size == values.size)
        require(values.none { it.id in removedEntryIds })
        val entries = snapshot.entries.associateByTo(linkedMapOf(), VaultEntry::id)
        require((existingIds + removedEntryIds).all { id -> entries[id]?.let { !it.isDeleted && it.resolveOwnership() == com.monicapass.kmp.domain.VaultPasswordOwnership.MonicaLocal } == true }) { "Project changed; reopen before saving" }
        expectedEntries?.let { baseline ->
            require(baseline.map { it.id }.toSet() == existingIds + removedEntryIds && baseline.all { entries[it.id] == it }) {
                "Project changed; reopen before saving"
            }
        }
        if (removedEntryIds.isNotEmpty()) {
            val oldMembers = (existingIds + removedEntryIds).map { entries.getValue(it) }
            require(existingIds.isNotEmpty() && oldMembers.map { it.localPasswordProjectIdentity() }.distinct().size == 1) {
                "Cannot remove an entry from another project"
            }
        }
        val previousAttachments = existingIds.flatMap { entries.getValue(it).attachments }
        validateEmbeddedWalletAttachmentsLocked(values)
        values.forEach { value ->
            require(value.attachments.map { it.id }.distinct().size == value.attachments.size)
            value.attachments.forEach { attachment ->
                attachmentDrafts[attachment.id]?.let { draft ->
                    require(draft.itemId == attachmentDraftOwners[value.id] && draft.generation == sessionGeneration) {
                        "Attachment belongs to another editor session"
                    }
                }
            }
            require(value.id in existingIds || value.id !in entries) { "New project member already exists" }
            require(value.title.isNotBlank() && value.resolveOwnership() == com.monicapass.kmp.domain.VaultPasswordOwnership.MonicaLocal)
            val saved = savedPasswordEntry(value, entries[value.id], now, DEFAULT_HISTORY_LIMIT, ::createEntryId)
            entries[value.id] = if (expectedProjectMembers != null && value.id != values.first().id && value.id in existingIds)
                saved.copy(customFields = value.customFields, attachments = value.attachments) else saved
        }
        removedEntryIds.forEach { id -> entries[id] = checkNotNull(entries[id]).copy(isDeleted = true, deletedAtEpochMillis = now, updatedAtEpochMillis = now) }
        require(accessIsCurrent()) { "Password editor changed before saving" }
        expectedProjectMembers?.let { verifyPasswordProjectMembersLocked(it) }
        val savedAttachmentIds = values.flatMap { it.attachments }.mapTo(hashSetOf()) { it.id }
        savedAttachmentIds.forEach { attachmentDrafts[it]?.saveAttempted = true }
        val notes = snapshot.loginNoteHistory.recordNoteChanges(snapshot.entries.associateBy { it.id }, values, now)
        val committedSnapshot = snapshot.copy(revision = snapshot.revision + 1, entries = entries.values.toList(), loginNoteHistory = notes)
        val expectedCommit = snapshotForPersistence(committedSnapshot)
        try {
            persist(committedSnapshot) { require(accessIsCurrent()) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Independent new rows must not remain retryable after a confirmed atomic replacement.
            // The persistence layer adopts this exact snapshot only after observing its file bytes.
            if (!acceptObservedCommit || !isUnlocked || sessionGeneration != savingGeneration || snapshot != expectedCommit) throw failure
        }
        savedAttachmentIds.forEach(attachmentDrafts::remove)
        attachmentDraftOwners.values.distinct().forEach { discardAttachmentDraftsLocked(it) }
        previousAttachments.filter { it.id !in savedAttachmentIds }.forEach { attachment ->
            if (attachment.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL && !attachmentIsReferenced(attachment.id)) {
                runCatching { attachmentStorage.delete(attachment.id) }
            }
        }
    }

    suspend fun updateSecureItemSortOrders(orderedIds: List<String>, now: Long) = withVaultLock {
        requireUnlocked()
        require(orderedIds.distinct().size == orderedIds.size)
        val selected = snapshot.secureItems.filter { it.id in orderedIds }
        require(selected.size == orderedIds.size && selected.none { it.isDeleted })
        val all = snapshot.secureItems.sortedWith(compareBy<VaultSecureItem> { it.sortOrder }.thenBy { it.createdAtEpochMillis }.thenBy { it.id })
        val selectedSet = orderedIds.toSet()
        val slots = all.indices.filter { all[it].id in selectedSet }
        val replacements = orderedIds.zip(slots).toMap()
        val original = all.mapIndexed { index, item -> item.id to index }.toMap()
        val updated = snapshot.secureItems.map { item ->
            val next = replacements[item.id] ?: original.getValue(item.id)
            if (item.sortOrder == next) item else item.copy(sortOrder = next, updatedAtEpochMillis = now)
        }
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = updated))
    }

    /** A released authenticator drag is conditional on the exact source list and unlocked session. */
    suspend fun reorderAuthenticators(orderedIds: List<String>, expectedItems: List<VaultSecureItem>,
        expectedGeneration: Long, now: Long) = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        require(snapshot.secureItems == expectedItems) { "Authenticator list changed; try again" }
        require(orderedIds.isNotEmpty() && orderedIds.distinct().size == orderedIds.size)
        val all = snapshot.secureItems.filter { !it.isDeleted && it.itemType == VaultSecureItemType.AUTHENTICATOR }
            .sortedWith(compareBy<VaultSecureItem> { it.sortOrder }.thenBy { it.title.lowercase() }.thenBy { it.id })
        val selected = orderedIds.toSet()
        require(all.count { it.id in selected } == orderedIds.size)
        if (all.filter { it.id in selected }.map { it.id } == orderedIds) return@withVaultLock
        val slots = all.indices.filter { all[it].id in selected }
        val replacements = orderedIds.zip(slots).toMap()
        val original = all.mapIndexed { index, item -> item.id to index }.toMap()
        val updated = snapshot.secureItems.map { item ->
            val next = replacements[item.id] ?: original[item.id] ?: return@map item
            if (item.sortOrder == next) item else item.copy(sortOrder = next, updatedAtEpochMillis = now)
        }
        val committed = snapshot.copy(revision = snapshot.revision + 1, secureItems = updated)
        val expectedCommit = snapshotForPersistence(committed)
        try { persist(committed) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            // The writer only adopts this exact snapshot after observing its committed file bytes.
            if (!isUnlocked || sessionGeneration != expectedGeneration || snapshot != expectedCommit) throw failure
        }
    }

    suspend fun incrementHotpCounter(id: String, now: Long) = withVaultLock {
        requireUnlocked()
        val current = requireNotNull(snapshot.secureItems.firstOrNull { it.id == id && !it.isDeleted })
        val data = requireNotNull(current.authenticator)
        require(data.otpType == com.monicapass.kmp.domain.VaultOtpType.HOTP && data.counter < Long.MAX_VALUE)
        val updated = current.copy(authenticator = data.copy(counter = data.counter + 1), updatedAtEpochMillis = now)
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = snapshot.secureItems.map { if (it.id == id) updated else it }))
    }

    internal suspend fun pendingMdbxTree() = withVaultLock { requireUnlocked(); snapshot.mdbxTreeIntent }
    internal suspend fun updateMdbxTree(expected: com.monicapass.kmp.providers.mdbx.MdbxTreeIntent?,
        next: com.monicapass.kmp.providers.mdbx.MdbxTreeIntent?, generation: Long) = withVaultLock {
        requireUnlocked(); val access = sessionAccess.value
        check(access.generation == generation && snapshot.mdbxTreeIntent == expected)
        persist(snapshot.copy(revision = snapshot.revision + 1, mdbxTreeIntent = next)) { maintenanceGuard(access) }
    }

    internal suspend fun mdbxPasskeyTransfer() = withVaultLock {
        requireUnlocked(); snapshot.mdbxPasskeyIntent
    }
    /** Commit the source change and completion receipt together, preserving the original for independent recovery. */
    internal suspend fun advanceMdbxPasskeyTransfer(expected: com.monicapass.kmp.providers.mdbx.MdbxPasskeyIntent?,
        next: com.monicapass.kmp.providers.mdbx.MdbxPasskeyIntent?, generation: Long, restore: Boolean = false) = withVaultLock {
        requireUnlocked()
        val access = sessionAccess.value
        check(access.generation == generation && snapshot.mdbxPasskeyIntent == expected)
        val source = requireNotNull(next ?: expected).original
        val current = snapshot.passkeys.singleOrNull { it.id == source.id }
        val keys = when {
            expected == null -> {
                check(next != null && !next.complete && current == source && snapshot.entries.all { com.monicapass.kmp.providers.mdbx.hasNoMdbxKeyBinding(it.passkeyBindings, source.credentialId) })
                snapshot.passkeys
            }
            next?.complete == true -> {
                check(!expected.complete && next == expected.copy(complete = true) && current == source &&
                    snapshot.entries.all { com.monicapass.kmp.providers.mdbx.hasNoMdbxKeyBinding(it.passkeyBindings, source.credentialId) })
                if (next.move) snapshot.passkeys.filterNot { it.id == source.id } else snapshot.passkeys
            }
            next == null && restore && expected.complete && expected.move -> {
                check(current == null && snapshot.passkeys.none { it.credentialId == source.credentialId })
                snapshot.passkeys + source
            }
            next == null -> { check(expected.complete || current != null); snapshot.passkeys }
            else -> error("Invalid MDBX transfer transition")
        }
        persist(snapshot.copy(revision = snapshot.revision + 1, passkeys = keys, mdbxPasskeyIntent = next)) { maintenanceGuard(access) }
    }

    suspend fun deletePasskeysVerified(ids: Set<String>, expectedGeneration: Long) = withVaultLock {
        requireUnlocked()
        if (sessionAccess.value.generation != expectedGeneration) throw VaultLockedException()
        require(ids.all { id -> snapshot.passkeys.any { it.id == id } })
        persist(snapshot.copy(revision = snapshot.revision + 1, passkeys = snapshot.passkeys.filterNot { it.id in ids }))
    }

    suspend fun getNoteDrafts(): List<com.monicapass.kmp.domain.VaultNoteDraft> = withVaultLock {
        requireUnlocked()
        snapshot.noteDrafts.toList()
    }

    suspend fun saveNoteDraft(draft: com.monicapass.kmp.domain.VaultNoteDraft) = withVaultLock {
        requireUnlocked()
        saveNoteDraftLocked(draft)
    }

    private suspend fun saveNoteDraftLocked(draft: com.monicapass.kmp.domain.VaultNoteDraft, revokedAccess: VaultSessionAccess? = null) {
        require(draft.item.itemType == com.monicapass.kmp.domain.VaultSecureItemType.NOTE)
        require(draft.key == draft.item.id || draft.key == com.monicapass.kmp.domain.VaultNoteDraft.NEW_NOTE_KEY)
        val old = snapshot.noteDrafts.firstOrNull { it.key == draft.key }
        val meaningful = draft.item.title.isNotBlank() || draft.item.note?.content?.isNotBlank() == true ||
            draft.item.note?.tags?.isNotEmpty() == true || draft.item.attachments.isNotEmpty() ||
            draft.item.note?.customFields?.isNotEmpty() == true
        val ids = draft.item.attachments.mapTo(hashSetOf()) { it.id }
        ids.forEach { id -> attachmentDrafts[id]?.let {
            val expectedGeneration = revokedAccess?.let { access -> access.generation - 1 } ?: sessionGeneration
            require(it.itemId == draft.item.id && it.generation == expectedGeneration)
        } }
        ids.forEach { attachmentDrafts[it]?.saveAttempted = true }
        val next = snapshot.copy(revision = snapshot.revision + 1,
            noteDrafts = snapshot.noteDrafts.filterNot { it.key == draft.key } + if (meaningful) listOf(draft) else emptyList())
        if (revokedAccess == null) persist(next) else {
            val file = checkNotNull(currentFile).copy(encryptedSnapshot = encryptSnapshot(checkNotNull(sessionKey), next))
            checkSessionUnchanged(revokedAccess)
            writeFilePreservingObservedCommit(file, next, revokedAccess)
        }
        ids.forEach(attachmentDrafts::remove)
        old?.item?.attachments.orEmpty().forEach { attachment ->
            if (attachment.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL && !attachmentIsReferenced(attachment.id)) {
                runCatching { attachmentStorage.delete(attachment.id) }
            }
        }
    }

    suspend fun discardNoteDraft(key: String) = withVaultLock {
        requireUnlocked()
        val old = snapshot.noteDrafts.firstOrNull { it.key == key } ?: return@withVaultLock
        persist(snapshot.copy(revision = snapshot.revision + 1, noteDrafts = snapshot.noteDrafts.filterNot { it.key == key }))
        old.item.attachments.forEach { attachment ->
            if (attachment.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL && !attachmentIsReferenced(attachment.id)) {
                runCatching { attachmentStorage.delete(attachment.id) }
            }
        }
    }

    /** Commit a reviewed local Google import as one snapshot; never partially import a selection. */
    suspend fun importAuthenticatorMigrationBatch(
        plan: com.monicapass.kmp.domain.AuthenticatorMigrationPlan,
        selectedIds: Set<String>,
    ): Int = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != plan.generation) throw VaultLockedException()
        require(selectedIds.isNotEmpty() && selectedIds.all { id -> plan.items.any { it.id == id } })
        val rebuilt = com.monicapass.kmp.domain.buildAuthenticatorMigrationPlan(plan.items, emptyList(), plan.generation, plan.fromEditor)
        require(selectedIds.none { it in rebuilt.duplicateIds })
        val selected = plan.items.filter { it.id in selectedIds }
        selected.forEach { item ->
            require(item.categoryId == null || snapshot.categories.any { it.id == item.categoryId }) { "Import category changed" }
        }
        val existing = snapshot.secureItems.associateBy { it.id }
        val committed = selected.count { existing[it.id] == it }
        if (committed == selected.size) return@withVaultLock selected.size
        if (committed != 0 || selected.any { it.id in existing }) throw com.monicapass.kmp.domain.AuthenticatorMigrationReviewChangedException()
        selected.forEach { item ->
            if (com.monicapass.kmp.domain.migrationExistingIds(item, snapshot.secureItems) != plan.existingIds[item.id]) {
                throw com.monicapass.kmp.domain.AuthenticatorMigrationReviewChangedException()
            }
        }
        try {
            persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = snapshot.secureItems + selected))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // persist reconciles a storage exception after replacement against observed bytes.
            // Report success only when that exact entire selection is now the committed snapshot.
            if (!isUnlocked || sessionGeneration != plan.generation || selected.any { item -> snapshot.secureItems.none { it == item } }) throw failure
        }
        selected.size
    }

    /** Local maFile upsert is conditional on the source seen before the picker and the lock generation. */
    suspend fun upsertLocalSteamImport(payload: com.monicapass.kmp.exchange.SteamMaFilePayload,
        expectedItems: List<VaultSecureItem>, expectedGeneration: Long, now: Long): VaultSecureItem = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        require(snapshot.secureItems == expectedItems) { "Vault changed during Steam import; retry after reviewing the current account" }
        val policy = com.monicapass.kmp.exchange.LocalSteamImportPolicy
        val incoming = policy.resolve(payload, crypto::sha256)
        val source = policy.source(incoming)
        val matches = snapshot.secureItems.filter { item -> policy.local(item) && requireNotNull(item.authenticator).let {
            it.steamId == incoming.steamId || policy.legacyMatches(it, incoming)
        } }
        require(matches.size <= 1) { "Multiple local Steam accounts match; existing accounts were preserved" }
        val previous = matches.singleOrNull()
        require(previous?.isDeleted != true) { "Matching Steam account is deleted; restore it explicitly before importing" }
        val updated = if (previous != null) {
            val data = requireNotNull(previous.authenticator)
            // A repeat of the same accepted source never restores old values over later local edits.
            if (data.steamImportSourceJson == source) return@withVaultLock previous
            val priorSource = data.steamImportSourceJson
            val baseline = if (priorSource.isBlank()) incoming else {
                val bytes = priorSource.encodeToByteArray()
                try { policy.resolve(com.monicapass.kmp.exchange.SteamMaFileParser.parse(bytes, "baseline.maFile"), crypto::sha256) }
                finally { bytes.fill(0) }
            }
            val comparable = if (data.steamId.isBlank()) data.copy(steamId = incoming.steamId) else data
            require(policy.projection(comparable) == policy.projection(policy.credentials(baseline))) {
                "Steam credentials have local changes or no matching import baseline; existing account was preserved"
            }
            if (data.steamRawJson.isNotBlank()) {
                val bytes = data.steamRawJson.encodeToByteArray()
                val rawBaseline = try {
                    val parsed = com.monicapass.kmp.exchange.SteamMaFileParser.parse(bytes, "existing.maFile")
                    // Older imports can have an ID obtained from the original filename only.
                    // Supply that already-verified structured context solely when raw ID is absent.
                    // Explicit IDs and conflicting aliases are never replaced by this fallback.
                    policy.resolve(if (parsed.steamId.isBlank()) parsed.copy(steamId = baseline.steamId) else parsed, crypto::sha256)
                } finally { bytes.fill(0) }
                require(policy.projection(policy.credentials(rawBaseline)) == policy.projection(policy.credentials(baseline))) {
                    "Steam source metadata has local changes; existing account was preserved"
                }
            }
            val raw = policy.mergeRaw(data.steamRawJson, incoming)
            previous.copy(authenticator = policy.apply(data, incoming, raw, source), updatedAtEpochMillis = now)
        } else {
            val maxOrder = snapshot.secureItems.filter { !it.isDeleted && it.authenticator != null }.maxOfOrNull { it.sortOrder } ?: -1
            require(maxOrder < Int.MAX_VALUE) { "Authenticator order is full" }
            val title = incoming.displayName.ifBlank { incoming.accountName.ifBlank { incoming.steamId } }
            VaultSecureItem(id = createEntryId(), itemType = VaultSecureItemType.AUTHENTICATOR, title = title,
                sortOrder = maxOrder + 1, createdAtEpochMillis = now, updatedAtEpochMillis = now,
                authenticator = policy.apply(policy.credentials(incoming), incoming, policy.mergeRaw("", incoming), source))
        }
        val next = snapshot.copy(revision = snapshot.revision + 1, secureItems = if (previous == null) snapshot.secureItems + updated
            else snapshot.secureItems.map { if (it.id == previous.id) updated else it })
        val expectedCommit = snapshotForPersistence(next)
        try { persist(next) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            // The persistence layer only adopts an exact byte-observed commit. Unknown state locks.
            if (!isUnlocked || sessionGeneration != expectedGeneration || snapshot != expectedCommit) throw failure
        }
        updated
    }

    /** A remark changes only the reviewed local record and never restores a stale credential. */
    suspend fun updateLocalSteamRemark(expectedItem: VaultSecureItem, remark: String,
        expectedGeneration: Long, now: Long): VaultSecureItem = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        require(com.monicapass.kmp.exchange.LocalSteamImportPolicy.local(expectedItem) && !expectedItem.isDeleted)
        require(snapshot.secureItems.singleOrNull { it.id == expectedItem.id } == expectedItem) {
            "Steam account changed; reopen the remark to review its current value"
        }
        val title = remark.trim().ifBlank { requireNotNull(expectedItem.authenticator).accountName.ifBlank { "Steam" } }
        if (title == expectedItem.title) return@withVaultLock expectedItem
        val updated = expectedItem.copy(title = title, updatedAtEpochMillis = now)
        val next = snapshot.copy(revision = snapshot.revision + 1,
            secureItems = snapshot.secureItems.map { if (it.id == expectedItem.id) updated else it })
        val expectedCommit = snapshotForPersistence(next)
        try { persist(next) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (!isUnlocked || sessionGeneration != expectedGeneration || snapshot != expectedCommit) throw failure
        }
        updated
    }

    /** Bind only the reviewed local authenticator to the exact password the user selected. */
    internal suspend fun updateLocalSteamBinding(expectedItem: VaultSecureItem, expectedTarget: VaultEntry?,
        expectedGeneration: Long, now: Long): VaultSecureItem = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        require(com.monicapass.kmp.domain.isLocalSteamItem(expectedItem) && !expectedItem.isDeleted)
        require(snapshot.secureItems.singleOrNull { it.id == expectedItem.id } == expectedItem) {
            "Steam account changed; reopen the binding to review its current value"
        }
        expectedTarget?.let { target ->
            require(!target.isDeleted && !target.isArchived && snapshot.entries.singleOrNull { it.id == target.id } == target) {
                "Password changed; reopen the binding to review its current value"
            }
        }
        val data = requireNotNull(expectedItem.authenticator)
        if (data.boundPasswordId == expectedTarget?.id) return@withVaultLock expectedItem
        val updated = expectedItem.copy(authenticator = data.copy(boundPasswordId = expectedTarget?.id), updatedAtEpochMillis = now)
        val next = snapshot.copy(revision = snapshot.revision + 1,
            secureItems = snapshot.secureItems.map { if (it.id == expectedItem.id) updated else it })
        val expectedCommit = snapshotForPersistence(next)
        try { persist(next) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (!isUnlocked || sessionGeneration != expectedGeneration || snapshot != expectedCommit) throw failure
        }
        updated
    }

    internal suspend fun moveLocalSteamItems(ids: Set<String>, target: VaultCategory?, expectedItems: List<VaultSecureItem>,
        expectedGeneration: Long, now: Long) = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        require(snapshot.secureItems == expectedItems) { "Steam accounts changed; review the selection again" }
        require(ids.isNotEmpty() && localSteamAccounts(snapshot.secureItems).count { it.id in ids } == ids.size)
        if (target != null) require(target.isLocalSteamCategory() && snapshot.categories.singleOrNull { it.id == target.id } == target) {
            "Category changed; choose it again"
        }
        val updated = snapshot.secureItems.map { item ->
            if (item.id in ids && item.categoryId != target?.id) item.copy(categoryId = target?.id, updatedAtEpochMillis = now) else item
        }
        if (updated == snapshot.secureItems) return@withVaultLock
        val next = snapshot.copy(revision = snapshot.revision + 1, secureItems = updated)
        val expectedCommit = snapshotForPersistence(next)
        try { persist(next) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { if (!isUnlocked || sessionGeneration != expectedGeneration || snapshot != expectedCommit) throw failure }
    }

    /** Replace only the visible local Steam slots; hidden categories keep their positions. */
    internal suspend fun reorderLocalSteamAccounts(orderedIds: List<String>, expectedItems: List<VaultSecureItem>,
        expectedGeneration: Long, now: Long) = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        require(snapshot.secureItems == expectedItems) { "Steam accounts changed; try again" }
        val local = localSteamAccounts(snapshot.secureItems)
        val selected = orderedIds.toSet()
        require(orderedIds.isNotEmpty() && selected.size == orderedIds.size && local.count { it.id in selected } == selected.size)
        if (local.filter { it.id in selected }.map { it.id } == orderedIds) return@withVaultLock
        val incoming = orderedIds.iterator()
        val slots = local.map { if (it.id in selected) incoming.next() else it.id }
        // Normalize only local Steam ranks so duplicate/sparse legacy orders are also reorderable.
        val ranks = slots.withIndex().associate { it.value to it.index }
        val updated = snapshot.secureItems.map { item ->
            val rank = ranks[item.id]
            if (rank != null && item.sortOrder != rank) item.copy(sortOrder = rank, updatedAtEpochMillis = now) else item
        }
        val next = snapshot.copy(revision = snapshot.revision + 1, secureItems = updated)
        val expectedCommit = snapshotForPersistence(next)
        try { persist(next) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { if (!isUnlocked || sessionGeneration != expectedGeneration || snapshot != expectedCommit) throw failure }
    }

    internal suspend fun saveSteamSession(expected: VaultSecureItem, authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession,
        expectedGeneration: Long, changedAtEpochMillis: Long) = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        check(snapshot.secureItems.firstOrNull { it.id == expected.id } == expected && !expected.isDeleted) { "Steam account changed" }
        val data = requireNotNull(expected.authenticator)
        require(data.otpType == com.monicapass.kmp.domain.VaultOtpType.STEAM)
        require(authenticated.steamId.matches(Regex("[0-9]{17}")) && authenticated.accessToken.isNotBlank())
        require(data.steamId.isBlank() || data.steamId == authenticated.steamId) { "Steam account mismatch" }
        val updated = expected.copy(authenticator = data.copy(
            accountName = data.accountName.ifBlank { authenticated.accountName }, steamId = authenticated.steamId,
            steamAccessToken = authenticated.accessToken,
            steamRefreshToken = authenticated.refreshToken.ifBlank { data.steamRefreshToken },
            steamLoginSecure = authenticated.steamLoginSecure,
        ).normalized()).normalized(changedAtEpochMillis, expected)
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = snapshot.secureItems.map { if (it.id == expected.id) updated else it }))
    }

    suspend fun saveSecureItem(item: VaultSecureItem, changedAtEpochMillis: Long, faceOriginal: VaultSecureItem? = null) = withVaultLock withLock@{
        requireUnlocked()
        val items = snapshot.secureItems.associateByTo(linkedMapOf(), VaultSecureItem::id)
        val previous = items[item.id]
        if (faceOriginal != null) check(previous == faceOriginal && !previous.isDeleted)
        val previousDraftAttachments = snapshot.noteDrafts.filter { it.item.id == item.id }.flatMap { it.item.attachments }
        val attachmentIds = item.attachments.mapTo(mutableSetOf()) { it.id }
        attachmentIds.forEach { id ->
            attachmentDrafts[id]?.let { draft ->
                require(draft.itemId == item.id && draft.generation == sessionGeneration)
                // A storage failure may occur after replacement. Keep these blobs until an explicit
                // successful save establishes ownership; cancellation must never damage that file.
                draft.saveAttempted = true
            }
        }
        items[item.id] = item.normalized(changedAtEpochMillis, items[item.id])
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = items.values.toList(),
            noteDrafts = snapshot.noteDrafts.filterNot { it.item.id == item.id }))
        attachmentIds.forEach(attachmentDrafts::remove)
        // A face-only save leaves other photos and files owned by the open editor.
        if (faceOriginal == null) discardAttachmentDraftsLocked(item.id)
        (previous?.attachments.orEmpty() + previousDraftAttachments).distinctBy { it.id }.filter { it.id !in attachmentIds }.forEach { attachment ->
            if (attachment.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL && !attachmentIsReferenced(attachment.id)) {
                runCatching { attachmentStorage.delete(attachment.id) }
            }
        }
    }

    suspend fun savePasskey(passkey: VaultPasskey, changedAtEpochMillis: Long) = withVaultLock withLock@{
        requireUnlocked()
        crypto.validatePasskeyMaterial(passkey)
        val passkeys = snapshot.passkeys.associateByTo(linkedMapOf(), VaultPasskey::id)
        val duplicate = passkeys.values.firstOrNull {
            it.id != passkey.id && it.credentialId == passkey.credentialId &&
                it.keepassDatabaseId == passkey.keepassDatabaseId &&
                it.bitwardenVaultId == passkey.bitwardenVaultId
        }
        require(duplicate == null) { "Passkey credential already exists in this storage scope" }
        passkeys[passkey.id] = passkey.normalized(changedAtEpochMillis, passkeys[passkey.id])
        persist(snapshot.copy(revision = snapshot.revision + 1, passkeys = passkeys.values.toList()))
    }

    /** Secrets never leave the worker transaction to populate a pending confirmation. */
    internal suspend fun <T> inspectPasskeys(generation: Long, inspect: (List<VaultPasskey>) -> T): T = withVaultLock {
        requireUnlocked()
        if (generation != sessionGeneration) throw VaultLockedException()
        inspect(snapshot.passkeys)
    }

    internal suspend fun <T> inspectCredentialEntries(generation: Long, inspect: (List<VaultEntry>) -> T): T = withVaultLock {
        requireUnlocked()
        if (generation != sessionGeneration) throw VaultLockedException()
        inspect(snapshot.entries)
    }

    internal suspend fun <T> inspectCredentialSources(generation: Long,
        inspect: suspend (List<VaultEntry>, com.monicapass.kmp.providers.ProviderConnections, List<VaultSecureItem>, Long) -> T): T = withVaultLock {
        val access = sessionAccess.value
        requireUnlocked()
        if (access.generation != generation) throw VaultLockedException()
        val result = inspect(snapshot.entries, snapshot.providerConnections, snapshot.secureItems, snapshot.revision)
        currentCoroutineContext().ensureActive(); checkSessionUnchanged(access)
        result
    }

    /** A single explicit read, bound to the active MDK, file and caller through publication. */
    internal suspend fun executeCredentialRead(generation: Long, password: String, checkActive: () -> Unit,
        publish: (List<VaultEntry>) -> Unit) = executeCredentialSourceRead(generation, password, checkActive,
            read = { entries, _, _, _ -> entries }, publish = publish)

    internal suspend fun <T> executeCredentialSourceRead(generation: Long, password: String, checkActive: () -> Unit,
        read: suspend (List<VaultEntry>, com.monicapass.kmp.providers.ProviderConnections, List<VaultSecureItem>, Long) -> T, publish: (T) -> Unit) = withVaultLock {
        val context = currentCoroutineContext()
        val access = sessionAccess.value
        val key = requireUnlocked()
        if (access.generation != generation) throw VaultLockedException()
        context.ensureActive(); checkActive(); checkObservedPasskeyFile()
        val file = checkNotNull(currentFile)
        val chars = password.toCharArray()
        val derived = try { protection.derive(file, chars) } finally { chars.fill('\u0000') }
        try {
            val proof = try { protection.unwrap(file, derived) }
                catch (_: VaultAuthenticationException) { throw PasskeyPasswordRejectedException() }
            try {
                require(proof.size == key.size && proof.indices.fold(0) { diff, i -> diff or (proof[i].toInt() xor key[i].toInt()) } == 0) {
                    "Password does not authenticate this session"
                }
            } finally { crypto.clear(proof) }
        } finally { crypto.clear(derived) }
        checkObservedPasskeyFile()
        context.ensureActive(); checkSessionUnchanged(access); checkActive()
        val result = read(snapshot.entries, snapshot.providerConnections, snapshot.secureItems, snapshot.revision)
        checkObservedPasskeyFile()
        context.ensureActive(); checkSessionUnchanged(access); checkActive()
        publish(result)
    }

    /** Password proof is bound to this session's MDK and observed vault file, not just any valid vault. */
    internal suspend fun <T> executePasskeyOperation(
        generation: Long,
        password: String,
        now: Long,
        checkActive: () -> Unit,
        operate: (List<VaultPasskey>) -> PasskeyMutation<T>,
        publish: (T) -> Unit,
    ) = withVaultLock {
        val operationContext = currentCoroutineContext()
        val access = sessionAccess.value
        val key = requireUnlocked()
        if (access.generation != generation) throw VaultLockedException()
        operationContext.ensureActive()
        checkActive()
        checkObservedPasskeyFile()
        val file = checkNotNull(currentFile)
        val chars = password.toCharArray()
        val derived = try { protection.derive(file, chars) } finally { chars.fill('\u0000') }
        try {
            val proof = try { protection.unwrap(file, derived) }
                catch (_: VaultAuthenticationException) { throw PasskeyPasswordRejectedException() }
            try {
                require(proof.size == key.size && proof.indices.fold(0) { diff, i -> diff or (proof[i].toInt() xor key[i].toInt()) } == 0) {
                    "Password does not authenticate this session"
                }
            } finally { crypto.clear(proof) }
        } finally { crypto.clear(derived) }
        checkSessionUnchanged(access)
        operationContext.ensureActive()
        checkActive()
        val mutation = operate(snapshot.passkeys)
        checkSessionUnchanged(access)
        operationContext.ensureActive()
        checkActive()
        val record = mutation.record.normalized(now, snapshot.passkeys.firstOrNull { it.id == mutation.record.id })
        crypto.validatePasskeyMaterial(record)
        require(snapshot.passkeys.none { it.id != record.id && it.credentialId == record.credentialId }) { "Credential ID already exists" }
        val next = snapshot.copy(revision = snapshot.revision + 1,
            passkeys = snapshot.passkeys.filterNot { it.id == record.id } + record)
        // A commit may survive cancellation or a post-replacement error. Never delete that key.
        persist(next) {
            operationContext.ensureActive(); checkSessionUnchanged(access); checkActive()
            checkObservedPasskeyFile()
            operationContext.ensureActive(); checkSessionUnchanged(access); checkActive()
        }
        checkSessionUnchanged(access)
        operationContext.ensureActive()
        checkActive()
        publish(mutation.result)
    }

    private suspend fun checkObservedPasskeyFile() {
        val expected = VaultFileCodec.encode(checkNotNull(currentFile))
        val observed = try { storage.read() } catch (failure: Exception) { crypto.clear(expected); throw failure }
        try {
            if (observed?.contentEquals(expected) != true) {
                clearSession()
                error("Vault changed outside this session")
            }
        } finally { crypto.clear(expected); observed?.let(crypto::clear) }
    }

    suspend fun setFavorite(id: String, favorite: Boolean, changedAtEpochMillis: Long) =
        updateEntry(id) { entry ->
            entry.copy(isFavorite = favorite, updatedAtEpochMillis = changedAtEpochMillis)
        }

    suspend fun setArchived(id: String, archived: Boolean, changedAtEpochMillis: Long) =
        updateEntry(id) { entry ->
            entry.copy(
                isArchived = archived,
                archivedAtEpochMillis = if (archived) changedAtEpochMillis else null,
                updatedAtEpochMillis = changedAtEpochMillis,
            )
        }

    suspend fun softDelete(id: String, changedAtEpochMillis: Long) = updateEntry(id) { entry ->
        entry.copy(
            isDeleted = true,
            deletedAtEpochMillis = changedAtEpochMillis,
            updatedAtEpochMillis = changedAtEpochMillis,
        )
    }

    internal suspend fun restorePasswordGroup(expectedIds: Set<String>, generation: Long, now: Long) = withVaultLock {
        requireUnlocked()
        check(generation == sessionGeneration)
        val selected = snapshot.entries.filter { it.id in expectedIds }
        require(selected.isNotEmpty() && selected.size == expectedIds.size && selected.all { it.isDeleted })
        val identity = selected.first().localPasswordProjectIdentity()
        require(snapshot.entries.filter { it.isDeleted && it.localPasswordProjectIdentity() == identity }.map { it.id }.toSet() == expectedIds)
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = snapshot.entries.map {
            if (it.id in expectedIds) it.copy(isDeleted = false, deletedAtEpochMillis = null, updatedAtEpochMillis = now) else it
        }))
    }

    suspend fun restore(id: String, changedAtEpochMillis: Long) = updateEntry(id) { entry ->
        entry.copy(
            isDeleted = false,
            deletedAtEpochMillis = null,
            updatedAtEpochMillis = changedAtEpochMillis,
        )
    }

    suspend fun setSecureItemFavorite(id: String, favorite: Boolean, changedAtEpochMillis: Long) =
        updateSecureItem(id) { item ->
            item.copy(isFavorite = favorite, updatedAtEpochMillis = changedAtEpochMillis)
        }

    suspend fun setSecureItemsFavorite(ids: Set<String>, favorite: Boolean, now: Long) = withVaultLock {
        requireUnlocked()
        val selected = snapshot.secureItems.filter { it.id in ids && !it.isDeleted }
        require(ids.isNotEmpty() && selected.size == ids.size)
        val updated = snapshot.secureItems.map { item ->
            if (item.id in ids && item.isFavorite != favorite) item.copy(isFavorite = favorite, updatedAtEpochMillis = now) else item
        }
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = updated))
    }

    suspend fun setPasskeysFavorite(ids: Set<String>, favorite: Boolean) = withVaultLock {
        requireUnlocked()
        require(ids.isNotEmpty() && snapshot.passkeys.count { it.id in ids } == ids.size)
        val updated = snapshot.passkeys.map { passkey ->
            if (passkey.id in ids) passkey.copy(isFavorite = favorite) else passkey
        }
        persist(snapshot.copy(revision = snapshot.revision + 1, passkeys = updated))
    }

    suspend fun setSecureItemsCategory(ids: Set<String>, categoryId: String?, changedAtEpochMillis: Long) = withVaultLock withLock@{
        requireUnlocked()
        if (ids.isEmpty()) return@withLock
        val updated = snapshot.secureItems.map { item ->
            if (item.id in ids) item.copy(categoryId = categoryId, updatedAtEpochMillis = changedAtEpochMillis) else item
        }
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = updated))
    }

    suspend fun setPasskeysCategory(ids: Set<String>, categoryId: String?, changedAtEpochMillis: Long) = withVaultLock withLock@{
        requireUnlocked()
        if (ids.isEmpty()) return@withLock
        val updated = snapshot.passkeys.map { passkey ->
            if (passkey.id in ids) passkey.copy(categoryId = categoryId) else passkey
        }
        persist(snapshot.copy(revision = snapshot.revision + 1, passkeys = updated))
    }

    suspend fun softDeleteSecureItem(id: String, changedAtEpochMillis: Long) =
        updateSecureItem(id) { item ->
            item.copy(
                isDeleted = true,
                deletedAtEpochMillis = changedAtEpochMillis,
                updatedAtEpochMillis = changedAtEpochMillis,
            )
        }

    suspend fun restoreSecureItem(id: String, changedAtEpochMillis: Long) =
        updateSecureItem(id) { item ->
            item.copy(
                isDeleted = false,
                deletedAtEpochMillis = null,
                updatedAtEpochMillis = changedAtEpochMillis,
            )
        }

    suspend fun permanentlyDeleteSecureItem(id: String) = withVaultLock withLock@{
        requireUnlocked()
        val removedAttachments = (snapshot.secureItems.firstOrNull { it.id == id }
            ?.attachments.orEmpty() + snapshot.noteDrafts.filter { it.item.id == id }.flatMap { it.item.attachments })
            .filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }
        persist(
            snapshot.copy(
                revision = snapshot.revision + 1,
                secureItems = snapshot.secureItems.filterNot { it.id == id },
                noteDrafts = snapshot.noteDrafts.filterNot { it.item.id == id },
                entries = snapshot.entries.map { entry ->
                    if (entry.boundNoteId == id) {
                        entry.copy(boundNoteId = null, legacyBoundNoteId = null)
                    } else {
                        entry
                    }
                },
            ),
        )
        removedAttachments.distinctBy { it.id }.filterNot { attachmentIsReferenced(it.id) }.forEach { attachmentStorage.delete(it.id) }
    }

    suspend fun permanentlyDeletePasskey(id: String) = withVaultLock withLock@{
        requireUnlocked()
        persist(
            snapshot.copy(
                revision = snapshot.revision + 1,
                passkeys = snapshot.passkeys.filterNot { it.id == id },
            ),
        )
    }

    suspend fun clearPasswordHistory(id: String, changedAtEpochMillis: Long) =
        updateEntry(id) { entry ->
            entry.copy(passwordHistory = emptyList(), updatedAtEpochMillis = changedAtEpochMillis)
        }

    suspend fun deletePasswordHistory(
        entryId: String,
        historyId: String,
        changedAtEpochMillis: Long,
    ) = updateEntry(entryId) { entry ->
        entry.copy(
            passwordHistory = entry.passwordHistory.filterNot { it.id == historyId },
            updatedAtEpochMillis = changedAtEpochMillis,
        )
    }

    suspend fun upsertCategory(category: VaultCategory) = withVaultLock withLock@{
        requireUnlocked()
        require(category.name.isNotBlank())
        val categories = snapshot.categories.associateByTo(linkedMapOf(), VaultCategory::id)
        categories[category.id] = category.copy(name = category.name.trim())
        persist(snapshot.copy(revision = snapshot.revision + 1, categories = categories.values.toList()))
    }

    suspend fun createCategoryFromMenu(expected: List<VaultCategory>, path: String, generation: Long) = withVaultLock {
        requireUnlocked()
        require(generation == sessionGeneration && snapshot.categories.sortedBy(VaultCategory::sortOrder) == expected)
        val name = path.trim().trim('/')
        require(name.isNotBlank() && name.length <= 512 && name.split('/').all { it.isNotBlank() && it !in setOf(".", "..") })
        require(expected.none { it.name.equals(name, true) })
        persist(snapshot.copy(revision = snapshot.revision + 1,
            categories = expected + VaultCategory(createEntryId(), name, expected.size)))
    }

    /** One encrypted commit; stale menus and foreign categories cannot redirect a folder operation. */
    suspend fun changeCategoryTree(expected: List<VaultCategory>, id: String, path: String?, generation: Long) = withVaultLock {
        requireUnlocked()
        require(generation == sessionGeneration && snapshot.categories.sortedBy(VaultCategory::sortOrder) == expected)
        val root = expected.single { it.id == id }
        fun local(c: VaultCategory) = c.bitwardenVaultId == null && c.bitwardenFolderId == null && c.mdbxDatabaseId == null
        val affected = expected.filter { it.id == id || it.name.startsWith(root.name + "/") }
        require(affected.all(::local))
        val ids = affected.mapTo(hashSetOf()) { it.id }
        val nextPath = path?.trim()?.trim('/')
        if (nextPath != null) {
            require(nextPath.isNotBlank() && nextPath.length <= 512 && nextPath.split('/').all { it.isNotBlank() && it !in setOf(".", "..") })
            require(nextPath != root.name && !nextPath.startsWith(root.name + "/"))
        }
        val renamed = affected.associate { c -> c.id to nextPath?.let { it + c.name.removePrefix(root.name) } }
        require(expected.filter { it.id !in ids }.none { c -> renamed.values.any { it.equals(c.name, true) } })
        require(snapshot.entries.none { it.categoryId in ids && it.resolveOwnership() !is com.monicapass.kmp.domain.VaultPasswordOwnership.MonicaLocal })
        require(snapshot.secureItems.none { it.categoryId in ids && (it.keepassDatabaseId != null || it.bitwardenVaultId != null || it.mdbxDatabaseId != null) })
        require(snapshot.passkeys.none { it.categoryId in ids && (it.keepassDatabaseId != null || it.bitwardenVaultId != null || it.mdbxDatabaseId != null) })
        val entries = snapshot.entries.map { entry ->
            val category = affected.singleOrNull { it.id == entry.categoryId } ?: affected.singleOrNull {
                entry.categoryId == null && entry.resolveOwnership() is com.monicapass.kmp.domain.VaultPasswordOwnership.MonicaLocal && entry.category == it.name
            }
            if (category == null) entry else entry.copy(categoryId = if (nextPath == null) null else category.id,
                category = renamed[category.id] ?: "未分类")
        }
        val categories = expected.mapNotNull { c -> if (c.id !in ids) c else renamed[c.id]?.let { c.copy(name = it) } }
        persist(snapshot.copy(revision = snapshot.revision + 1, categories = categories, entries = entries,
            secureItems = snapshot.secureItems.map { if (nextPath == null && it.categoryId in ids) it.copy(categoryId = null) else it },
            passkeys = snapshot.passkeys.map { if (nextPath == null && it.categoryId in ids) it.copy(categoryId = null) else it }))
    }

    suspend fun deleteCategory(categoryId: String) = withVaultLock withLock@{
        requireUnlocked()
        val categories = snapshot.categories.filterNot { it.id == categoryId }
        val entries = snapshot.entries.map { entry ->
            if (entry.categoryId == categoryId) {
                entry.copy(categoryId = null, category = "未分类")
            } else {
                entry
            }
        }
        val secureItems = snapshot.secureItems.map { item ->
            if (item.categoryId == categoryId) item.copy(categoryId = null) else item
        }
        val passkeys = snapshot.passkeys.map { passkey ->
            if (passkey.categoryId == categoryId) passkey.copy(categoryId = null) else passkey
        }
        persist(
            snapshot.copy(
                revision = snapshot.revision + 1,
                categories = categories,
                entries = entries,
                secureItems = secureItems,
                passkeys = passkeys,
            ),
        )
    }

    suspend fun permanentlyDelete(id: String) = withVaultLock withLock@{
        requireUnlocked()
        val removedAttachments = snapshot.entries.firstOrNull { it.id == id }
            ?.attachments
            .orEmpty()
            .filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }
        val entries = snapshot.entries.filterNot { it.id == id }
        val secureItems = snapshot.secureItems.map { item ->
            val authenticator = item.authenticator
            if (authenticator?.boundPasswordId == id) {
                item.copy(authenticator = authenticator.copy(boundPasswordId = null))
            } else {
                item
            }
        }
        val passkeys = snapshot.passkeys.map { passkey ->
            if (passkey.boundPasswordId == id) passkey.copy(boundPasswordId = null, legacyBoundPasswordId = null) else passkey
        }
        persist(
            snapshot.copy(
                revision = snapshot.revision + 1,
                entries = entries,
                secureItems = secureItems,
                passkeys = passkeys,
            ),
        )
        removedAttachments.filterNot { attachmentIsReferenced(it.id) }.forEach { attachmentStorage.delete(it.id) }
    }

    suspend fun delete(id: String) = permanentlyDelete(id)

    suspend fun lock() {
        invalidateSessionAccess()
        clearRevokedSession()
    }

    /** Deferred UI cleanup must not revoke a newer successful unlock. */
    suspend fun clearRevokedSession(pendingNoteDrafts: List<com.monicapass.kmp.domain.VaultNoteDraft> = emptyList(), previousGeneration: Long? = null) = withVaultLock {
        val revoked = sessionAccess.value
        if (!revoked.unlocked && previousGeneration != null && revoked.generation == previousGeneration + 1 && sessionKey != null) {
            for (draft in pendingNoteDrafts) {
                if (sessionAccess.value != revoked) break
                try { saveNoteDraftLocked(draft, revoked) }
                catch (_: Exception) { /* Preserve uncommitted blobs if the file commit cannot be observed. */ }
            }
        }
        attachmentDrafts.entries.filter { it.value.generation != sessionGeneration }.map { it.key }.forEach { id ->
            val draft = attachmentDrafts.remove(id)
            if (draft?.saveAttempted == false && !attachmentIsReferenced(id)) runCatching { attachmentStorage.delete(id) }
        }
        if (!isUnlocked) clearSessionData()
    }

    fun close() {
        clearSession()
    }

    fun createEntryId(): String = crypto.randomBytes(16).joinToString("") { byte ->
        (byte.toInt() and 0xff).toString(16).padStart(2, '0')
    }

    fun generatePassword(policy: PasswordGeneratorPolicy = PasswordGeneratorPolicy()): String {
        requireUnlocked()
        return generateSecurePassword(policy, crypto::randomBytes)
    }

    fun generateSimilarPassword(policy: PasswordGeneratorPolicy, weight: Int): String {
        requireUnlocked()
        return com.monicapass.kmp.domain.generateMonicaSimilarPassword(
            snapshot.entries.filter { !it.isDeleted && it.password.isNotBlank() }, policy.length,
            policy.includeUppercase, policy.includeLowercase, policy.includeDigits, policy.includeSymbols,
            policy.customSymbols.takeIf(String::isNotEmpty), policy.excludeSimilar, policy.excludeAmbiguous,
            weight, crypto::randomBytes)
    }

    fun generateWordPassword(policy: com.monicapass.kmp.domain.WordPasswordPolicy): String {
        requireUnlocked()
        return com.monicapass.kmp.domain.generateMonicaWordPassword(policy.length, policy.firstLetterUppercase,
            policy.includeNumbers, policy.separator, policy.separatorCountsTowardsLength, policy.segmentLength, crypto::randomBytes)
    }

    fun generateToken(length: Int, alphabet: String = "0123456789"): String {
        requireUnlocked()
        return generateSecureToken(length, alphabet, crypto::randomBytes)
    }

    fun generatePassphrase(
        wordCount: Int,
        separator: String = "-",
        capitalize: Boolean = false,
        includeNumber: Boolean = false,
        customWord: String? = null,
        customWords: List<String> = emptyList(),
    ): String {
        requireUnlocked()
        return generateSecurePassphrase(
            wordCount = wordCount,
            separator = separator,
            capitalize = capitalize,
            includeNumber = includeNumber,
            customWord = customWord,
            customWords = customWords,
            randomBytes = crypto::randomBytes,
        )
    }

    suspend fun putAttachmentContent(attachmentId: String, plaintext: ByteArray, draftItemId: String? = null, expectedGeneration: Long = sessionGeneration): VaultAttachmentBlob = withVaultLock {
        putAttachmentContentLocked(attachmentId, plaintext, draftItemId, expectedGeneration)
    }

    private suspend fun putAttachmentContentLocked(attachmentId: String, plaintext: ByteArray, draftItemId: String?, expectedGeneration: Long,
        onCreated: (() -> Unit)? = null): VaultAttachmentBlob {
        require(attachmentId.isNotBlank())
        val vaultKey = requireUnlocked()
        val expectedAccess = sessionAccess.value
        if (expectedAccess.generation != expectedGeneration) throw VaultLockedException()
        require(!attachmentIsReferenced(attachmentId) && attachmentId !in attachmentDrafts) { "Attachment already exists" }
        require(attachmentStorage.read(attachmentId)?.also(crypto::clear) == null) { "Attachment already exists" }
        if (draftItemId != null) attachmentDrafts[attachmentId] = AttachmentDraft(draftItemId, expectedAccess.generation)
        val contentKey = crypto.randomBytes(KEY_BYTES)
        return try {
            val wrappedKey = crypto.encrypt(
                key = vaultKey,
                plaintext = contentKey,
                authenticatedData = attachmentKeyAad(attachmentId),
            )
            val encryptedContent = crypto.encrypt(contentKey, plaintext, attachmentContentAad(attachmentId))
            val digest = crypto.sha256(plaintext)
            val encoded = AttachmentBlobCodec.encode(
                EncryptedAttachmentFile(
                    wrappedKey = wrappedKey,
                    encryptedContent = encryptedContent,
                    plaintextSize = plaintext.size,
                    sha256 = digest,
                ),
            )
            try {
                val path = if (onCreated == null) attachmentStorage.write(attachmentId, encoded)
                    else attachmentStorage.create(attachmentId, encoded).also { onCreated() }
                checkSessionUnchanged(expectedAccess)
                VaultAttachmentBlob(
                    encryptedPath = path,
                    wrappedCek = (wrappedKey.nonce + wrappedKey.ciphertext).toHex(),
                    sha256Hex = digest.toHex(),
                    plaintextSize = plaintext.size.toLong(),
                )
            } finally {
                crypto.clear(encoded)
                crypto.clear(digest)
            }
        } finally {
            crypto.clear(contentKey)
        }
    }

    /** Source inventory, decrypt, independent copies and final generation check share one vault lock. */
    internal suspend fun prepareLocalEmbeddedWalletCopy(source: VaultSecureItem, draftOwnerId: String,
        expectedGeneration: Long, now: Long): PreparedLocalWalletCopy {
        require(draftOwnerId.isNotBlank())
        val created = mutableListOf<String>()
        var prepared: PreparedLocalWalletCopy? = null
        try {
            withVaultLock {
                val key = requireUnlocked()
                val access = sessionAccess.value
                if (access.generation != expectedGeneration) throw VaultLockedException()
                require(snapshot.secureItems.singleOrNull { it.id == source.id } == source) { "Source changed; choose it again" }
                val plan = planLocalWalletCopy(source, ::createEntryId)
                val copied = plan.assets.map { asset ->
                    currentCoroutineContext().ensureActive()
                    checkSessionUnchanged(access)
                    val encoded = requireNotNull(attachmentStorage.read(asset.source.id)) { "Source attachment is missing" }
                    val bytes = try { decryptAttachmentContent(encoded, asset.source.id, key) } finally { crypto.clear(encoded) }
                    try {
                        require(bytes.size.toLong() == asset.source.sizeBytes) { "Source attachment size differs" }
                        val digest = crypto.sha256(bytes)
                        try { require(asset.source.sha256Hex == null || asset.source.sha256Hex == digest.toHex()) { "Source attachment hash differs" } }
                        finally { crypto.clear(digest) }
                        checkSessionUnchanged(access)
                        // Record before write: a storage exception can occur after the blob was replaced.
                        // The random ID is cleaned only if its matching draft was actually registered.
                        require(asset.name !in attachmentDrafts && !attachmentIsReferenced(asset.name)) { "Attachment already exists" }
                        created += asset.name
                        val blob = putAttachmentContentLocked(asset.name, bytes, draftOwnerId, expectedGeneration)
                        VaultAttachment(asset.name, VaultAttachment.SOURCE_LOCAL, asset.source.fileName, asset.source.mimeType,
                            blob.plaintextSize, sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                            downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = now,
                            updatedAtEpochMillis = now, walletPhotoRole = asset.source.walletPhotoRole)
                    } finally { crypto.clear(bytes) }
                }
                checkSessionUnchanged(access)
                currentCoroutineContext().ensureActive()
                prepared = PreparedLocalWalletCopy(draftOwnerId, expectedGeneration, plan.fieldName, plan.completedSnapshot(copied), copied)
            }
            return requireNotNull(prepared)
        } catch (failure: Throwable) {
            withContext(NonCancellable) { withVaultLock { discardLocalWalletCopyLocked(draftOwnerId, expectedGeneration, created) } }
            throw failure
        }
    }

    internal suspend fun createLocalWalletDraftAttachment(ownerId: String, generation: Long, bytes: ByteArray,
        fileName: String, mimeType: String, role: String?, now: Long): VaultAttachment {
        require(ownerId.isNotBlank() && bytes.size <= 32 * 1024 * 1024)
        var createdId: String? = null
        try {
            return withVaultLock {
                requireUnlocked()
                if (sessionGeneration != generation) throw VaultLockedException()
                val id = "wallet-${createEntryId()}"
                require(id !in attachmentDrafts && !attachmentIsReferenced(id)) { "Attachment already exists" }
                createdId = id
                val blob = putAttachmentContentLocked(id, bytes, ownerId, generation)
                VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, fileName, mimeType, blob.plaintextSize,
                    sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                    downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = now,
                    updatedAtEpochMillis = now, walletPhotoRole = role)
            }
        } catch (failure: Throwable) {
            createdId?.let { id -> withContext(NonCancellable) {
                withVaultLock { discardLocalWalletCopyLocked(ownerId, generation, listOf(id)) }
            } }
            throw failure
        }
    }

    internal suspend fun discardLocalEmbeddedWalletCopy(copy: PreparedLocalWalletCopy) = withVaultLock {
        discardLocalWalletCopyLocked(copy.ownerId, copy.generation, copy.attachments.map { it.id })
    }

    internal suspend fun discardLocalWalletAttachmentDrafts(ownerId: String, generation: Long, ids: List<String>) = withVaultLock {
        discardLocalWalletCopyLocked(ownerId, generation, ids)
    }

    private suspend fun discardLocalWalletCopyLocked(ownerId: String, generation: Long, ids: List<String>) {
        ids.forEach { id ->
            val draft = attachmentDrafts[id]
            if (draft?.itemId == ownerId && draft.generation == generation && !draft.saveAttempted && !attachmentIsReferenced(id)) {
                if (runCatching { attachmentStorage.delete(id) }.isSuccess) attachmentDrafts.remove(id)
            }
        }
    }

    private suspend fun validateEmbeddedWalletAttachmentsLocked(values: List<VaultEntry>) {
        val key = requireUnlocked()
        val access = sessionAccess.value
        val checked = mutableMapOf<String, Pair<Long, String>>()
        values.forEach { entry ->
            val original = snapshot.entries.firstOrNull { it.id == entry.id }
            // A title-only edit must preserve opaque/damaged old content without inventing a new
            // validation prerequisite. New metadata or an altered asset inventory is validated.
            val fields = if (original != null && entry.attachments == original.attachments)
                entry.customFields.filterNot { it in original.customFields } else entry.customFields
            embeddedWalletAssetRequirements(fields).forEach { requirement ->
                val attachment = resolveEmbeddedWalletAttachment(requirement, entry.attachments)
                val actual = checked[attachment.id] ?: run {
                    val encoded = requireNotNull(attachmentStorage.read(attachment.id)) { "Parent wallet attachment is missing" }
                    val bytes = try { decryptAttachmentContent(encoded, attachment.id, key) } finally { crypto.clear(encoded) }
                    try {
                        val digest = crypto.sha256(bytes)
                        try { bytes.size.toLong() to digest.toHex() } finally { crypto.clear(digest) }
                    } finally { crypto.clear(bytes) }
                }.also { checked[attachment.id] = it }
                require(actual.first == requirement.size && actual.second == requirement.sha256) { "Parent wallet asset bytes differ" }
                checkSessionUnchanged(access)
            }
        }
    }

    suspend fun discardSecureItemAttachmentDrafts(itemId: String) = withVaultLock {
        discardAttachmentDraftsLocked(itemId)
    }

    suspend fun readPasswordDraftAttachment(ownerId: String, attachmentId: String): ByteArray = withVaultLock {
        val key = requireUnlocked()
        val draft = requireNotNull(attachmentDrafts[attachmentId])
        require(draft.itemId == ownerId && draft.generation == sessionGeneration)
        val encoded = requireNotNull(attachmentStorage.read(attachmentId))
        try { decryptAttachmentContent(encoded, attachmentId, key) } finally { crypto.clear(encoded) }
    }

    suspend fun readSecureItemDraftAttachment(itemId: String, attachmentId: String): ByteArray = withVaultLock {
        val key = requireUnlocked()
        val draft = attachmentDrafts[attachmentId]
        require((draft?.itemId == itemId && draft.generation == sessionGeneration) ||
            snapshot.secureItems.any { item -> item.id == itemId && item.attachments.any { it.id == attachmentId } } ||
            snapshot.noteDrafts.any { it.item.id == itemId && it.item.attachments.any { file -> file.id == attachmentId } })
        val encoded = requireNotNull(attachmentStorage.read(attachmentId))
        try { decryptAttachmentContent(encoded, attachmentId, key) } finally { crypto.clear(encoded) }
    }

    suspend fun softDeletePasswordEntriesVerified(ids: Set<String>, expectedGeneration: Long, now: Long) = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        val updated = com.monicapass.kmp.domain.applyLocalVaultMutation(snapshot.entries, snapshot.categories,
            snapshot.secureItems, com.monicapass.kmp.domain.LocalVaultMutation.Delete(ids), now, ::createEntryId)
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = updated))
    }

    suspend fun softDeleteSecureItemsVerified(ids: Set<String>, expectedGeneration: Long, now: Long) = withVaultLock {
        requireUnlocked()
        if (sessionGeneration != expectedGeneration) throw VaultLockedException()
        require(ids.all { id -> snapshot.secureItems.any { it.id == id && !it.isDeleted } })
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = snapshot.secureItems.map { item ->
            if (item.id in ids) item.copy(isDeleted = true, deletedAtEpochMillis = now, updatedAtEpochMillis = now) else item
        }))
    }

    private fun attachmentIsReferenced(id: String): Boolean =
        snapshot.entries.any { entry -> entry.attachments.any { it.id == id } } ||
            snapshot.secureItems.any { item -> item.attachments.any { it.id == id } } ||
            snapshot.noteDrafts.any { draft -> draft.item.attachments.any { it.id == id } } ||
            pairedDevices().any { peer -> peer.queued.values.any { row -> row.files.any { it.id == id } } }

    private suspend fun discardAttachmentDraftsLocked(itemId: String) {
        attachmentDrafts.filterValues { it.itemId == itemId }.keys.toList().forEach { id ->
            val draft = attachmentDrafts.remove(id)
            if (draft?.saveAttempted == false && !attachmentIsReferenced(id)) runCatching { attachmentStorage.delete(id) }
        }
    }

    internal suspend fun readEmbeddedWalletAttachment(parent: VaultEntry, requirement: EmbeddedWalletAssetRequirement,
        generation: Long, expectedProjectMembers: List<VaultEntry>? = null): ByteArray = withVaultLock {
        val key = requireUnlocked()
        val access = sessionAccess.value
        expectedProjectMembers?.let { verifyPasswordProjectMembersLocked(it) }
        require(generation == sessionGeneration && !parent.isDeleted && snapshot.entries.firstOrNull { it.id == parent.id } == parent) {
            "Parent wallet content changed"
        }
        require(requirement in embeddedWalletAssetRequirements(parent.customFields)) { "Attachment is outside this embedded content" }
        val attachment = resolveEmbeddedWalletAttachment(requirement, parent.attachments)
        val encoded = attachmentStorage.read(attachment.id) ?: error("Parent wallet attachment is missing")
        val bytes = try { decryptAttachmentContent(encoded, attachment.id, key) } finally { crypto.clear(encoded) }
        try {
            val digest = crypto.sha256(bytes)
            try { require(bytes.size.toLong() == requirement.size && digest.toHex() == requirement.sha256) {
                "Parent wallet asset bytes differ"
            } } finally { crypto.clear(digest) }
            checkSessionUnchanged(access)
            bytes
        } catch (failure: Throwable) { crypto.clear(bytes); throw failure }
    }

    internal suspend fun readPasswordDetailAttachment(expected: VaultEntry, id: String, generation: Long,
        expectedProjectMembers: List<VaultEntry>? = null): ByteArray = withVaultLock {
        requireUnlocked()
        expectedProjectMembers?.let { verifyPasswordProjectMembersLocked(it) }
        require(generation == sessionGeneration && !expected.isDeleted &&
            snapshot.entries.firstOrNull { it.id == expected.id } == expected) { "Password detail changed" }
        readSavedDetailAttachment(expected.attachments, id)
    }

    /** Checking individual rows alone misses newly joined members or a moved content owner. */
    private fun verifyPasswordProjectMembersLocked(expected: List<VaultEntry>) {
        require(expected.isNotEmpty() && expected.none { it.isDeleted } && expected.map { it.id }.distinct().size == expected.size)
        val identity = expected.first().localPasswordProjectIdentity()
        require(expected.all { it.localPasswordProjectIdentity() == identity } &&
            snapshot.entries.filter { !it.isDeleted && it.localPasswordProjectIdentity() == identity }.sortedBy { it.id } == expected.sortedBy { it.id }) {
            "Password project changed; reopen before continuing"
        }
    }

    internal suspend fun verifyPasswordProjectMembers(expected: List<VaultEntry>, generation: Long) = withVaultLock {
        requireUnlocked()
        require(generation == sessionGeneration) { "Password session changed" }
        verifyPasswordProjectMembersLocked(expected)
    }

    internal suspend fun bindPasswordContentNote(owner: VaultEntry, expectedMembers: List<VaultEntry>,
        noteId: String?, generation: Long, now: Long, accessIsCurrent: () -> Boolean) = withVaultLock {
        requireUnlocked()
        require(generation == sessionGeneration && accessIsCurrent()) { "Password detail changed" }
        verifyPasswordProjectMembersLocked(expectedMembers)
        require(owner in expectedMembers && owner.resolveOwnership() == com.monicapass.kmp.domain.VaultPasswordOwnership.MonicaLocal)
        require(noteId == null || snapshot.secureItems.any { it.id == noteId && !it.isDeleted && it.itemType == VaultSecureItemType.NOTE })
        val updated = owner.copy(boundNoteId = noteId, updatedAtEpochMillis = now)
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = snapshot.entries.map { if (it.id == owner.id) updated else it }))
    }

    internal suspend fun readSecureItemDetailAttachment(expected: VaultSecureItem, id: String, generation: Long): ByteArray = withVaultLock {
        requireUnlocked()
        require(generation == sessionGeneration && !expected.isDeleted &&
            snapshot.secureItems.firstOrNull { it.id == expected.id } == expected) { "Item detail changed" }
        readSavedDetailAttachment(expected.attachments, id)
    }

    /** Called only under the vault lock after checking the complete saved owner. */
    private suspend fun readSavedDetailAttachment(attachments: List<VaultAttachment>, id: String): ByteArray {
        val key = requireUnlocked()
        val access = sessionAccess.value
        val attachment = attachments.singleOrNull { it.id == id && !it.isDeleted } ?: error("Attachment is outside this detail")
        require(attachment.source == VaultAttachment.SOURCE_LOCAL && attachment.sizeBytes <= 32L * 1024 * 1024)
        val encoded = attachmentStorage.read(id) ?: error("Detail attachment is missing")
        val bytes = try { decryptAttachmentContent(encoded, id, key) } finally { crypto.clear(encoded) }
        try {
            require(bytes.size.toLong() == attachment.sizeBytes) { "Detail attachment size changed" }
            attachment.sha256Hex?.takeIf(String::isNotBlank)?.let { expectedHash ->
                val hash = crypto.sha256(bytes)
                try { require(hash.toHex().equals(expectedHash, ignoreCase = true)) { "Detail attachment digest changed" } }
                finally { crypto.clear(hash) }
            }
            checkSessionUnchanged(access)
            return bytes
        } catch (failure: Throwable) { crypto.clear(bytes); throw failure }
    }

    suspend fun readAttachmentContent(attachmentId: String): ByteArray = withVaultLock withLock@{
        val vaultKey = requireUnlocked()
        val encoded = attachmentStorage.read(attachmentId) ?: error("Attachment content is missing")
        try {
            decryptAttachmentContent(encoded, attachmentId, vaultKey)
        } finally {
            crypto.clear(encoded)
        }
    }

    private fun decryptAttachmentContent(encoded: ByteArray, attachmentId: String, vaultKey: ByteArray): ByteArray {
        val file = AttachmentBlobCodec.decode(encoded)
        var contentKey: ByteArray? = null
        return try {
            contentKey = crypto.decrypt(vaultKey, file.wrappedKey, attachmentKeyAad(attachmentId))
            val plaintext = crypto.decrypt(contentKey, file.encryptedContent, attachmentContentAad(attachmentId))
            val digest = crypto.sha256(plaintext)
            val valid = plaintext.size == file.plaintextSize && digest.contentEquals(file.sha256)
            crypto.clear(digest)
            if (!valid) {
                crypto.clear(plaintext)
                error("Attachment content failed integrity validation")
            }
            plaintext
        } finally {
            contentKey?.let(crypto::clear)
            crypto.clear(file.sha256)
            crypto.clear(file.wrappedKey.nonce)
            crypto.clear(file.wrappedKey.ciphertext)
            crypto.clear(file.encryptedContent.nonce)
            crypto.clear(file.encryptedContent.ciphertext)
        }
    }

    suspend fun deleteAttachmentContent(attachmentId: String) = withVaultLock withLock@{
        requireUnlocked()
        require(!attachmentIsReferenced(attachmentId)) { "Attachment is still referenced" }
        attachmentStorage.delete(attachmentId)
    }

    private suspend fun updateEntry(id: String, transform: (VaultEntry) -> VaultEntry) = withVaultLock withLock@{
        requireUnlocked()
        val entries = snapshot.entries.associateByTo(linkedMapOf(), VaultEntry::id)
        val existing = entries[id] ?: return@withLock
        entries[id] = transform(existing)
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = entries.values.toList()))
    }

    private suspend fun updateSecureItem(
        id: String,
        transform: (VaultSecureItem) -> VaultSecureItem,
    ) = withVaultLock withLock@{
        requireUnlocked()
        val items = snapshot.secureItems.associateByTo(linkedMapOf(), VaultSecureItem::id)
        val existing = items[id] ?: return@withLock
        items[id] = transform(existing)
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = items.values.toList()))
    }

    private fun snapshotForPersistence(updated: VaultSnapshot): VaultSnapshot {
        // Include the generated backup revision when reconciling an observed commit.
        // Backup receipts and retry timestamps must not trigger a new backup.
        val contentChanged = updated != snapshot.copy(revision = updated.revision,
            nearbyPeer = updated.nearbyPeer, nearbyDevices = updated.nearbyDevices, automaticBackup = updated.automaticBackup, folderBackup = updated.folderBackup)
        if (!contentChanged) return updated
        val notes = if (updated.loginNoteHistory.isEmpty() || updated.entries === snapshot.entries) updated.loginNoteHistory else {
            val present = updated.entries.mapTo(hashSetOf()) { it.id }
            updated.loginNoteHistory.filterKeys { it in present }
        }
        return updated.copy(folderContentRevision = snapshot.folderContentRevision + 1, loginNoteHistory = notes)
    }

    private suspend fun persist(updated: VaultSnapshot, beforeWrite: suspend () -> Unit = {}) {
        val expectedAccess = sessionAccess.value
        val key = requireUnlocked()
        val file = checkNotNull(currentFile)
        val next = snapshotForPersistence(updated)
        val updatedFile = file.copy(encryptedSnapshot = encryptSnapshot(key, next))
        checkSessionUnchanged(expectedAccess)
        beforeWrite()
        writeFilePreservingObservedCommit(updatedFile, next, expectedAccess)
    }

    /** An exception after atomic replacement must not let a later save overwrite that commit. */
    private suspend fun writeFilePreservingObservedCommit(file: VaultFile, value: VaultSnapshot, expected: VaultSessionAccess) {
        val encoded = VaultFileCodec.encode(file)
        val previous = currentFile?.let(VaultFileCodec::encode)
        try {
            if (previous == null) storage.write(encoded) else storage.writeIfUnchanged(encoded, previous)
            checkSessionUnchanged(expected)
            currentFile = file
            snapshot = value
        } catch (failure: Throwable) {
            if (sessionAccess.value == expected) {
                val observed = try { withContext(kotlinx.coroutines.NonCancellable) { storage.read() } }
                    catch (_: Exception) { null }
                try {
                    if (sessionAccess.value == expected) {
                        when {
                            observed?.contentEquals(encoded) == true -> { currentFile = file; snapshot = value }
                            previous != null && observed?.contentEquals(previous) == true -> Unit
                            else -> clearSession()
                        }
                    }
                } finally { observed?.let(crypto::clear) }
            }
            throw failure
        } finally {
            crypto.clear(encoded)
            previous?.let(crypto::clear)
        }
    }

    private fun encryptSnapshot(key: ByteArray, value: VaultSnapshot): EncryptedPayload {
        val plaintext = json.encodeToString(value).encodeToByteArray()
        return try {
            require(plaintext.size <= 64 * 1024 * 1024 - 16) { "Vault snapshot is too large" }
            crypto.encrypt(
                key = key,
                plaintext = plaintext,
                authenticatedData = snapshotAad(),
            )
        } finally {
            crypto.clear(plaintext)
        }
    }

    private fun decryptSnapshot(key: ByteArray, payload: EncryptedPayload): VaultSnapshot {
        val plaintext = crypto.decrypt(key, payload, snapshotAad())
        return try {
            json.decodeFromString<VaultSnapshot>(plaintext.decodeToString())
        } finally {
            crypto.clear(plaintext)
        }
    }

    private suspend fun replaceSession(
        key: ByteArray,
        file: VaultFile,
        value: VaultSnapshot,
        expectedAccess: VaultSessionAccess,
    ): Boolean {
        try {
            currentCoroutineContext().ensureActive()
        } catch (cancelled: CancellationException) {
            crypto.clear(key)
            throw cancelled
        }
        if (sessionAccess.value != expectedAccess) {
            crypto.clear(key)
            return false
        }
        clearSessionData()
        sessionKey = key
        currentFile = file
        snapshot = value
        if (!sessionAccess.compareAndSet(
                expectedAccess,
                VaultSessionAccess(expectedAccess.generation + 1L, unlocked = true),
            )) {
            clearSessionData()
            return false
        }
        return true
    }

    private fun clearSession() {
        invalidateSessionAccess()
        clearSessionData()
    }

    private fun clearSessionData() {
        sessionKey?.let(crypto::clear)
        sessionKey = null
        currentFile = null
        snapshot = VaultSnapshot()
    }

    private fun requireUnlocked(): ByteArray {
        if (!isUnlocked) throw VaultLockedException()
        return sessionKey ?: throw VaultLockedException()
    }

    private fun checkSessionUnchanged(expected: VaultSessionAccess) {
        if (sessionAccess.value != expected) throw VaultLockedException()
    }

    private fun isValidMasterPassword(password: String): Boolean =
        password.length >= MIN_MASTER_PASSWORD_LENGTH && password.none(Char::isISOControl)

    private fun snapshotAad(): ByteArray = "MONICA-KMP|VAULT-DATA|1".encodeToByteArray()

    private fun attachmentKeyAad(attachmentId: String): ByteArray =
        "MONICA-KMP|ATTACHMENT-KEY|1|$attachmentId".encodeToByteArray()

    private fun attachmentContentAad(attachmentId: String): ByteArray =
        "MONICA-KMP|ATTACHMENT-DATA|1|$attachmentId".encodeToByteArray()

    private companion object {
        const val MIN_MASTER_PASSWORD_LENGTH = 3
        const val SALT_BYTES = 16
        const val KEY_BYTES = 32
        const val DEFAULT_HISTORY_LIMIT = 20
    }
}

private fun normalizeRecoveryKey(input: String) = input.filterNot { it == '-' || it.isWhitespace() }.uppercase()

private fun ByteArray.toHex(): String = toHexString()

@Serializable
private data class VaultSnapshot(
    val nearbyPeer: NearbyPeer? = null,
    val nearbyDevices: List<NearbyPeer> = emptyList(),
    val loginNoteHistory: Map<String, List<LoginNoteVersion>> = emptyMap(),
    val folderBackup: com.monicapass.kmp.providers.backup.FolderBackupConfig = com.monicapass.kmp.providers.backup.FolderBackupConfig(),
    val folderContentRevision: Long = 0,
    val automaticBackup: com.monicapass.kmp.providers.backup.AutomaticBackupConfig = com.monicapass.kmp.providers.backup.AutomaticBackupConfig(),
    val providerConnections: com.monicapass.kmp.providers.ProviderConnections = com.monicapass.kmp.providers.ProviderConnections(),
    val noteDrafts: List<com.monicapass.kmp.domain.VaultNoteDraft> = emptyList(),
    val maintenanceRecovery: List<VaultMaintenanceRecovery> = emptyList(),
    val revision: Long = 0,
    val entries: List<VaultEntry> = emptyList(),
    val categories: List<VaultCategory> = emptyList(),
    val secureItems: List<VaultSecureItem> = emptyList(),
    val passkeys: List<VaultPasskey> = emptyList(),
    val uiPreferences: VaultUiPreferences = VaultUiPreferences(),
    val commonAccountTemplates: List<com.monicapass.kmp.domain.VaultCommonAccountTemplate> = emptyList(),
    val commonBillingAddress: com.monicapass.kmp.domain.VaultBillingAddressData? = null,
    val androidBackupExtras: Map<String, String> = emptyMap(),
    val mdbxPasskeyIntent: com.monicapass.kmp.providers.mdbx.MdbxPasskeyIntent? = null,
    val mdbxTreeIntent: com.monicapass.kmp.providers.mdbx.MdbxTreeIntent? = null,
) {
    // Only accessed under the vault mutex. Copying or decoding a snapshot drops
    // these empty-scan results, including on changes to bindings or trust.
    @kotlinx.serialization.Transient
    val cleanNearbyPairs = mutableMapOf<String, Map<String, VaultAttachment>>()
    @kotlinx.serialization.Transient
    val unavailableNearbyAssets = mutableSetOf<String>()
}

private fun <T> mergeById(existing: List<T>, incoming: List<T>, id: (T) -> String): List<T> {
    val merged = existing.associateByTo(linkedMapOf(), id)
    incoming.forEach { item -> merged[id(item)] = item }
    return merged.values.toList()
}
