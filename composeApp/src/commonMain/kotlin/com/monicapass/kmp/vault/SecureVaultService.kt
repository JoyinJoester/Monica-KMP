package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.domain.generateSecurePassword
import com.monicapass.kmp.domain.generateSecureToken
import com.monicapass.kmp.domain.generateSecurePassphrase
import com.monicapass.kmp.domain.VaultAttachmentBlob
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.exchange.MdbxMigrationBundleCodec
import com.monicapass.kmp.exchange.MonicaAndroidMigrationCodec
import com.monicapass.kmp.exchange.MonicaAndroidMigrationResult
import com.monicapass.kmp.exchange.MonicaMigrationPreview
import com.monicapass.kmp.exchange.MonicaMigrationSkippedItem
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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
    data class StorageFailure(val message: String) : VaultRestoreResult
}

class SecureVaultService(
    private val storage: VaultStorage,
    private val crypto: VaultCrypto,
    private val attachmentStorage: AttachmentBlobStorage = UnavailableAttachmentBlobStorage,
) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var sessionKey: ByteArray? = null
    private var currentFile: VaultFile? = null
    private var snapshot = VaultSnapshot()

    val isUnlocked: Boolean
        get() = sessionKey != null

    suspend fun hasVault(): Boolean = storage.exists()

    /** Verifies a password without replacing or clearing the current unlocked session. */
    suspend fun verifyMasterPassword(masterPassword: String): Boolean = mutex.withLock {
        val encoded = storage.read() ?: return@withLock false
        val file = runCatching { VaultFileCodec.decode(encoded) }.getOrNull() ?: return@withLock false
        val passwordChars = masterPassword.toCharArray()
        val derivedKey = try {
            crypto.deriveKey(passwordChars, file.salt, file.iterations)
        } catch (_: Throwable) {
            return@withLock false
        } finally {
            passwordChars.fill('\u0000')
        }
        try {
            val vaultKey = crypto.decrypt(derivedKey, file.wrappedKey, keyAad(file.iterations))
            try {
                if (vaultKey.size != KEY_BYTES) return@withLock false
                decryptSnapshot(vaultKey, file.encryptedSnapshot)
                true
            } finally {
                crypto.clear(vaultKey)
            }
        } catch (_: Throwable) {
            false
        } finally {
            crypto.clear(derivedKey)
        }
    }

    suspend fun exportEncryptedBackup(): ByteArray = mutex.withLock {
        requireUnlocked()
        val encoded = storage.read() ?: throw VaultFormatException("Vault file is missing")
        VaultFileCodec.decode(encoded)
        val localAttachments = (snapshot.entries.flatMap { it.attachments } + snapshot.secureItems.flatMap { it.attachments })
            .filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }
            .associate { attachment ->
                attachment.id to (attachmentStorage.read(attachment.id)
                    ?: error("Attachment content is missing: ${attachment.id}"))
            }
        return@withLock try {
            VaultBackupBundleCodec.encode(VaultBackupBundle(encoded.copyOf(), localAttachments))
        } finally {
            localAttachments.values.forEach(crypto::clear)
        }
    }

    suspend fun restoreEncryptedBackup(
        encodedBackup: ByteArray,
        masterPassword: String,
    ): VaultRestoreResult = mutex.withLock {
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
            crypto.deriveKey(passwordChars, candidateFile.salt, candidateFile.iterations)
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            return@withLock VaultRestoreResult.StorageFailure(
                failure.message ?: "Key derivation failed",
            )
        } finally {
            passwordChars.fill('\u0000')
        }

        val candidateVaultKey = try {
            crypto.decrypt(
                derivedKey,
                candidateFile.wrappedKey,
                keyAad(candidateFile.iterations),
            )
        } catch (_: VaultAuthenticationException) {
            return@withLock VaultRestoreResult.InvalidCredentials
        } finally {
            crypto.clear(derivedKey)
        }
        if (candidateVaultKey.size != KEY_BYTES) {
            crypto.clear(candidateVaultKey)
            return@withLock VaultRestoreResult.Corrupted("Invalid vault key length")
        }

        val candidateSnapshot = try {
            decryptSnapshot(candidateVaultKey, candidateFile.encryptedSnapshot)
        } catch (_: VaultAuthenticationException) {
            crypto.clear(candidateVaultKey)
            return@withLock VaultRestoreResult.Corrupted("Backup contents failed authentication")
        } catch (failure: SerializationException) {
            crypto.clear(candidateVaultKey)
            return@withLock VaultRestoreResult.Corrupted(
                failure.message ?: "Invalid backup contents",
            )
        }

        if (bundle != null) {
            val requiredAttachments = (candidateSnapshot.entries.flatMap { it.attachments } + candidateSnapshot.secureItems.flatMap { it.attachments })
                .filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }
                .mapTo(mutableSetOf()) { it.id }
            if (!requiredAttachments.all(bundle.attachmentBlobs::containsKey)) {
                crypto.clear(candidateVaultKey)
                return@withLock VaultRestoreResult.Corrupted("Backup is missing attachment content")
            }
            try {
                bundle.attachmentBlobs.forEach { (id, blob) -> attachmentStorage.write(id, blob) }
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                crypto.clear(candidateVaultKey)
                return@withLock VaultRestoreResult.StorageFailure(
                    failure.message ?: "Attachment restore failed",
                )
            }
        }
        try {
            storage.write(candidateBytes.copyOf())
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            crypto.clear(candidateVaultKey)
            return@withLock VaultRestoreResult.StorageFailure(
                failure.message ?: "Backup replacement failed",
            )
        }
        replaceSession(candidateVaultKey, candidateFile, candidateSnapshot)
        VaultRestoreResult.Success
    }

    suspend fun create(masterPassword: String): VaultCreateResult = mutex.withLock {
        if (storage.exists()) return@withLock VaultCreateResult.AlreadyExists
        if (!isValidMasterPassword(masterPassword)) {
            return@withLock VaultCreateResult.InvalidPassword(MIN_MASTER_PASSWORD_LENGTH)
        }

        val passwordChars = masterPassword.toCharArray()
        val salt = crypto.randomBytes(SALT_BYTES)
        val vaultKey = crypto.randomBytes(KEY_BYTES)
        val derivedKey = try {
            crypto.deriveKey(passwordChars, salt, crypto.defaultKdfIterations)
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            passwordChars.fill('\u0000')
            crypto.clear(vaultKey)
            return@withLock VaultCreateResult.StorageFailure(failure.message ?: "Key derivation failed")
        } finally {
            passwordChars.fill('\u0000')
        }

        try {
            val wrapped = crypto.encrypt(
                key = derivedKey,
                plaintext = vaultKey,
                authenticatedData = keyAad(crypto.defaultKdfIterations),
            )
            val initialSnapshot = VaultSnapshot()
            val encryptedSnapshot = encryptSnapshot(vaultKey, initialSnapshot)
            val file = VaultFile(
                iterations = crypto.defaultKdfIterations,
                salt = salt,
                wrappedKey = wrapped,
                encryptedSnapshot = encryptedSnapshot,
            )
            storage.write(VaultFileCodec.encode(file))
            replaceSession(vaultKey, file, initialSnapshot)
            VaultCreateResult.Success
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            crypto.clear(vaultKey)
            VaultCreateResult.StorageFailure(failure.message ?: "Vault creation failed")
        } finally {
            crypto.clear(derivedKey)
        }
    }

    suspend fun unlock(masterPassword: String): VaultOpenResult = mutex.withLock {
        clearSession()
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
            crypto.deriveKey(passwordChars, file.salt, file.iterations)
        } catch (failure: Throwable) {
            passwordChars.fill('\u0000')
            return@withLock VaultOpenResult.StorageFailure(failure.message ?: "Key derivation failed")
        } finally {
            passwordChars.fill('\u0000')
        }

        val vaultKey = try {
            crypto.decrypt(derivedKey, file.wrappedKey, keyAad(file.iterations))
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

        replaceSession(vaultKey, file, decodedSnapshot)
        VaultOpenResult.Success
    }

    suspend fun getAll(): List<VaultEntry> = mutex.withLock {
        if (sessionKey == null) emptyList() else snapshot.entries.toList()
    }

    suspend fun getCategories(): List<VaultCategory> = mutex.withLock {
        if (sessionKey == null) emptyList() else snapshot.categories.sortedBy(VaultCategory::sortOrder)
    }

    suspend fun getSecureItems(): List<VaultSecureItem> = mutex.withLock {
        if (sessionKey == null) emptyList() else snapshot.secureItems.toList()
    }

    suspend fun getPasskeys(): List<VaultPasskey> = mutex.withLock {
        if (sessionKey == null) emptyList() else snapshot.passkeys.toList()
    }

    suspend fun getUiPreferences(): VaultUiPreferences = mutex.withLock {
        if (sessionKey == null) VaultUiPreferences() else snapshot.uiPreferences
    }

    suspend fun saveUiPreferences(preferences: VaultUiPreferences) = mutex.withLock {
        requireUnlocked()
        persist(snapshot.copy(revision = snapshot.revision + 1, uiPreferences = preferences))
    }

    suspend fun exportPortableData(exportedAtEpochMillis: Long): PortableVaultData = mutex.withLock {
        requireUnlocked()
        PortableVaultData(
            exportedAtEpochMillis = exportedAtEpochMillis,
            entries = snapshot.entries.toList(),
            categories = snapshot.categories.toList(),
            secureItems = snapshot.secureItems.toList(),
            passkeys = snapshot.passkeys.toList(),
        ).also(PortableVaultData::validate)
    }

    suspend fun importPortableData(
        data: PortableVaultData,
        mode: PortableImportMode,
        importedAtEpochMillis: Long,
    ) = mutex.withLock {
        requireUnlocked()
        data.validate()
        val importedSecureItems = data.secureItems.map { item ->
            item.normalized(
                nowEpochMillis = item.updatedAtEpochMillis.takeIf { it > 0 } ?: importedAtEpochMillis,
            )
        }
        val importedPasskeys = data.passkeys.map { passkey ->
            passkey.normalized(
                nowEpochMillis = passkey.lastUsedAtEpochMillis.takeIf { it > 0 }
                    ?: importedAtEpochMillis,
            )
        }
        val updated = when (mode) {
            PortableImportMode.REPLACE -> VaultSnapshot(
                revision = snapshot.revision + 1,
                entries = data.entries,
                categories = data.categories,
                secureItems = importedSecureItems,
                passkeys = importedPasskeys,
            )
            PortableImportMode.MERGE -> snapshot.copy(
                revision = snapshot.revision + 1,
                entries = mergeById(snapshot.entries, data.entries, VaultEntry::id),
                categories = mergeById(snapshot.categories, data.categories, VaultCategory::id),
                secureItems = mergeById(
                    snapshot.secureItems,
                    importedSecureItems,
                    VaultSecureItem::id,
                ),
                passkeys = mergeById(snapshot.passkeys, importedPasskeys, VaultPasskey::id),
            )
        }
        persist(updated)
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
    ): MonicaAndroidMigrationResult = mutex.withLock {
        requireUnlocked()
        val mdbxCodec = MdbxMigrationBundleCodec(crypto)
        if (mdbxCodec.isMdbxBundle(encoded)) {
            val imported = mdbxCodec.decode(encoded, password, importedAtEpochMillis)
            val pendingPasskeys = imported.passkeyMaterials.mapIndexed { index, material ->
                MonicaMigrationSkippedItem(
                    recordNumber = index + 1,
                    legacyId = null,
                    itemType = "PASSKEY",
                    title = material.passkey.displayTitle(),
                    reason = "MDBX 私钥仍属于原平台，需在目标平台重新注册后才能使用",
                )
            }
            return@withLock MonicaAndroidMigrationResult(
                data = imported.data.copy(passkeys = emptyList()),
                preview = MonicaMigrationPreview(
                    sourceName = "Monica MDBX-1 authenticated migration bundle",
                    authenticated = true,
                    passwordCount = imported.data.entries.size,
                    secureItemCount = imported.data.secureItems.size,
                    passkeyCount = 0,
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

    suspend fun upsert(entry: VaultEntry) = mutex.withLock {
        val entries = snapshot.entries.associateByTo(linkedMapOf(), VaultEntry::id)
        requireUnlocked()
        entries[entry.id] = entry
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = entries.values.toList()))
    }

    suspend fun saveEntry(
        entry: VaultEntry,
        changedAtEpochMillis: Long,
        historyLimit: Int = DEFAULT_HISTORY_LIMIT,
    ) = mutex.withLock {
        require(historyLimit >= 0)
        requireUnlocked()
        val entries = snapshot.entries.associateByTo(linkedMapOf(), VaultEntry::id)
        val existing = entries[entry.id]
        val history = if (
            existing != null && existing.password.isNotEmpty() && existing.password != entry.password
        ) {
            (
                listOf(
                    VaultPasswordHistoryEntry(
                        id = createEntryId(),
                        password = existing.password,
                        lastUsedAtEpochMillis = changedAtEpochMillis,
                    ),
                ) + existing.passwordHistory
                ).take(historyLimit)
        } else {
            existing?.passwordHistory ?: entry.passwordHistory
        }
        val normalized = entry.copy(
            createdAtEpochMillis = existing?.createdAtEpochMillis
                ?: entry.createdAtEpochMillis.takeIf { it > 0 }
                ?: changedAtEpochMillis,
            updatedAtEpochMillis = changedAtEpochMillis,
            hasAuthenticator = entry.authenticatorKey.isNotBlank() || entry.hasAuthenticator,
            customFields = entry.customFields
                .filter { it.shouldPersist() }
                .sortedBy { it.sortOrder },
            attachments = entry.attachments.filter { it.sizeBytes >= 0 },
            passwordHistory = history,
        )
        entries[entry.id] = normalized
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = entries.values.toList()))
    }

    suspend fun saveSecureItem(item: VaultSecureItem, changedAtEpochMillis: Long) = mutex.withLock {
        requireUnlocked()
        val items = snapshot.secureItems.associateByTo(linkedMapOf(), VaultSecureItem::id)
        items[item.id] = item.normalized(changedAtEpochMillis, items[item.id])
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = items.values.toList()))
    }

    suspend fun savePasskey(passkey: VaultPasskey, changedAtEpochMillis: Long) = mutex.withLock {
        requireUnlocked()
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

    suspend fun setSecureItemsCategory(ids: Set<String>, categoryId: String?, changedAtEpochMillis: Long) = mutex.withLock {
        requireUnlocked()
        if (ids.isEmpty()) return@withLock
        val updated = snapshot.secureItems.map { item ->
            if (item.id in ids) item.copy(categoryId = categoryId, updatedAtEpochMillis = changedAtEpochMillis) else item
        }
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = updated))
    }

    suspend fun setPasskeysCategory(ids: Set<String>, categoryId: String?, changedAtEpochMillis: Long) = mutex.withLock {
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

    suspend fun permanentlyDeleteSecureItem(id: String) = mutex.withLock {
        requireUnlocked()
        val removedAttachments = snapshot.secureItems.firstOrNull { it.id == id }
            ?.attachments.orEmpty()
            .filter { it.source == com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL }
        persist(
            snapshot.copy(
                revision = snapshot.revision + 1,
                secureItems = snapshot.secureItems.filterNot { it.id == id },
                entries = snapshot.entries.map { entry ->
                    if (entry.boundNoteId == id) {
                        entry.copy(boundNoteId = null, legacyBoundNoteId = null)
                    } else {
                        entry
                    }
                },
            ),
        )
        removedAttachments.forEach { attachmentStorage.delete(it.id) }
    }

    suspend fun permanentlyDeletePasskey(id: String) = mutex.withLock {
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

    suspend fun upsertCategory(category: VaultCategory) = mutex.withLock {
        requireUnlocked()
        require(category.name.isNotBlank())
        val categories = snapshot.categories.associateByTo(linkedMapOf(), VaultCategory::id)
        categories[category.id] = category.copy(name = category.name.trim())
        persist(snapshot.copy(revision = snapshot.revision + 1, categories = categories.values.toList()))
    }

    suspend fun deleteCategory(categoryId: String) = mutex.withLock {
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

    suspend fun permanentlyDelete(id: String) = mutex.withLock {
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
            if (passkey.boundPasswordId == id) passkey.copy(boundPasswordId = null) else passkey
        }
        persist(
            snapshot.copy(
                revision = snapshot.revision + 1,
                entries = entries,
                secureItems = secureItems,
                passkeys = passkeys,
            ),
        )
        removedAttachments.forEach { attachment -> attachmentStorage.delete(attachment.id) }
    }

    suspend fun delete(id: String) = permanentlyDelete(id)

    suspend fun lock() = mutex.withLock {
        clearSession()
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

    suspend fun putAttachmentContent(attachmentId: String, plaintext: ByteArray): VaultAttachmentBlob = mutex.withLock {
        require(attachmentId.isNotBlank())
        val vaultKey = requireUnlocked()
        val contentKey = crypto.randomBytes(KEY_BYTES)
        try {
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
                val path = attachmentStorage.write(attachmentId, encoded)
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

    suspend fun readAttachmentContent(attachmentId: String): ByteArray = mutex.withLock {
        val vaultKey = requireUnlocked()
        val encoded = attachmentStorage.read(attachmentId) ?: error("Attachment content is missing")
        val file = try {
            AttachmentBlobCodec.decode(encoded)
        } finally {
            crypto.clear(encoded)
        }
        val contentKey = crypto.decrypt(vaultKey, file.wrappedKey, attachmentKeyAad(attachmentId))
        return@withLock try {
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
            crypto.clear(contentKey)
            crypto.clear(file.sha256)
            crypto.clear(file.wrappedKey.nonce)
            crypto.clear(file.wrappedKey.ciphertext)
            crypto.clear(file.encryptedContent.nonce)
            crypto.clear(file.encryptedContent.ciphertext)
        }
    }

    suspend fun deleteAttachmentContent(attachmentId: String) = mutex.withLock {
        requireUnlocked()
        attachmentStorage.delete(attachmentId)
    }

    private suspend fun updateEntry(id: String, transform: (VaultEntry) -> VaultEntry) = mutex.withLock {
        requireUnlocked()
        val entries = snapshot.entries.associateByTo(linkedMapOf(), VaultEntry::id)
        val existing = entries[id] ?: return@withLock
        entries[id] = transform(existing)
        persist(snapshot.copy(revision = snapshot.revision + 1, entries = entries.values.toList()))
    }

    private suspend fun updateSecureItem(
        id: String,
        transform: (VaultSecureItem) -> VaultSecureItem,
    ) = mutex.withLock {
        requireUnlocked()
        val items = snapshot.secureItems.associateByTo(linkedMapOf(), VaultSecureItem::id)
        val existing = items[id] ?: return@withLock
        items[id] = transform(existing)
        persist(snapshot.copy(revision = snapshot.revision + 1, secureItems = items.values.toList()))
    }

    private suspend fun persist(updated: VaultSnapshot) {
        val key = requireUnlocked()
        val file = checkNotNull(currentFile)
        val updatedFile = file.copy(encryptedSnapshot = encryptSnapshot(key, updated))
        storage.write(VaultFileCodec.encode(updatedFile))
        currentFile = updatedFile
        snapshot = updated
    }

    private fun encryptSnapshot(key: ByteArray, value: VaultSnapshot): EncryptedPayload {
        val plaintext = json.encodeToString(value).encodeToByteArray()
        return try {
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

    private fun replaceSession(key: ByteArray, file: VaultFile, value: VaultSnapshot) {
        clearSession()
        sessionKey = key
        currentFile = file
        snapshot = value
    }

    private fun clearSession() {
        sessionKey?.let(crypto::clear)
        sessionKey = null
        currentFile = null
        snapshot = VaultSnapshot()
    }

    private fun requireUnlocked(): ByteArray = sessionKey ?: throw VaultLockedException()

    private fun isValidMasterPassword(password: String): Boolean =
        password.length >= MIN_MASTER_PASSWORD_LENGTH && password.none(Char::isISOControl)

    private fun keyAad(iterations: Int): ByteArray =
        "MONICA-KMP|VAULT-KEY|1|PBKDF2-HMAC-SHA256|$iterations".encodeToByteArray()

    private fun snapshotAad(): ByteArray = "MONICA-KMP|VAULT-DATA|1".encodeToByteArray()

    private fun attachmentKeyAad(attachmentId: String): ByteArray =
        "MONICA-KMP|ATTACHMENT-KEY|1|$attachmentId".encodeToByteArray()

    private fun attachmentContentAad(attachmentId: String): ByteArray =
        "MONICA-KMP|ATTACHMENT-DATA|1|$attachmentId".encodeToByteArray()

    private companion object {
        const val MIN_MASTER_PASSWORD_LENGTH = 8
        const val SALT_BYTES = 16
        const val KEY_BYTES = 32
        const val DEFAULT_HISTORY_LIMIT = 20
    }
}

private fun ByteArray.toHex(): String = joinToString("") { byte ->
    (byte.toInt() and 0xff).toString(16).padStart(2, '0')
}

@Serializable
private data class VaultSnapshot(
    val revision: Long = 0,
    val entries: List<VaultEntry> = emptyList(),
    val categories: List<VaultCategory> = emptyList(),
    val secureItems: List<VaultSecureItem> = emptyList(),
    val passkeys: List<VaultPasskey> = emptyList(),
    val uiPreferences: VaultUiPreferences = VaultUiPreferences(),
)

private fun <T> mergeById(existing: List<T>, incoming: List<T>, id: (T) -> String): List<T> {
    val merged = existing.associateByTo(linkedMapOf(), id)
    incoming.forEach { item -> merged[id(item)] = item }
    return merged.values.toList()
}
