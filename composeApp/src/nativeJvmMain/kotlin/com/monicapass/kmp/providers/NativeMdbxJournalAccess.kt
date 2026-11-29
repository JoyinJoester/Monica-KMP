package com.monicapass.kmp.providers

import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultLockedException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Installation storage is independent of the selected .mkv/profile. All
 * aliases/profiles use the same source-identity journal and executor lease. */
open class NativeMdbxJournalAccess(private val vault: SecureVaultService,
    private val installationRoot: Path,
    private val secrets: SecureSecretStore) {
    private val mutex get() = installationMutex
    suspend fun deviceId(): String = mutex.withLock {
        val marker = installationRoot.resolve("native-installation.initialized")
        val alias = "mdbx-native-installation-v1"
        val old = secrets.get(alias)
        if (old != null) {
            try { "monica-kmp-" + UUID.fromString(old.toString(Charsets.UTF_8)).toString() }
            finally { old.fill(0) }
        } else {
            check(!Files.exists(marker)) { "Native installation identity is unavailable" }
            val id = UUID.randomUUID().toString()
            val bytes = id.toByteArray(Charsets.UTF_8)
            try {
                secrets.put(alias, bytes)
                secrets.withSecret(alias) { check(it != null && it.contentEquals(bytes)) }
                Files.createDirectories(installationRoot)
                try { Files.createFile(marker) } catch (_: java.nio.file.FileAlreadyExistsException) { }
            } finally { bytes.fill(0) }
            "monica-kmp-$id"
        }
    }

    fun journalFactory(): (String) -> NativeMdbxJournal {
        val generation = vault.sessionGeneration
        if (!vault.isUnlocked) throw VaultLockedException()
        return { source -> journal(source, generation) }
    }

    internal fun remoteSyncFiles(scope: String): Pair<Path, NativeMdbxJournalCipher> {
        require(scope.matches(Regex("[a-f0-9]{64}")))
        val generation = vault.sessionGeneration
        check(vault.isUnlocked)
        val destination = installationRoot.resolve("remote-sync").resolve(scope)
        return destination to object : NativeMdbxJournalCipher {
            override suspend fun seal(scope: String, plaintext: ByteArray) = vault.sealNativeOperationIdentity(scope, plaintext, generation)
            override suspend fun open(scope: String, ciphertext: ByteArray) = vault.openNativeOperationIdentity(scope, ciphertext, generation)
        }
    }

    private fun journal(source: String, generation: Long): NativeMdbxJournal {
        require(source.matches(Regex("[a-f0-9]{64}")))
        if (!vault.isUnlocked || vault.sessionGeneration != generation) throw VaultLockedException()
        return NativeMdbxJournal(installationRoot.resolve("native-operations").resolve(source), object : NativeMdbxJournalCipher {
            override suspend fun seal(scope: String, plaintext: ByteArray): ByteArray = vault.sealNativeOperationIdentity(scope, plaintext, generation)
            override suspend fun open(scope: String, ciphertext: ByteArray): ByteArray = vault.openNativeOperationIdentity(scope, ciphertext, generation)
        })
    }
    companion object { private val installationMutex = Mutex() }
}
