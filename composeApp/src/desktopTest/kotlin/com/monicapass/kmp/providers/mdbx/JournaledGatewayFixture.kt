package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.providers.DesktopMdbxJournalAccess
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.vault.*
import java.nio.file.Files
import kotlinx.coroutines.runBlocking

/** Real local-vault encryption with synthetic state; no OS/user secret store. */
internal fun testMdbxGateway(files: DesktopExchangeFileGateway): DesktopMdbxWorkspaceGateway {
    val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
    runBlocking { check(vault.create("synthetic-local-journal-password") == VaultCreateResult.Success) }
    val secrets = object : SecureSecretStore {
        private val values = mutableMapOf<String, ByteArray>()
        override suspend fun put(alias: String, secret: ByteArray) { values[alias] = secret.copyOf() }
        override suspend fun get(alias: String) = values[alias]?.copyOf()
        override suspend fun contains(alias: String) = alias in values
        override suspend fun delete(alias: String) { values.remove(alias)?.fill(0) }
    }
    return DesktopMdbxWorkspaceGateway(files, DesktopMdbxJournalAccess(vault, Files.createTempDirectory("mdbx-test-installation-"), secrets))
}
