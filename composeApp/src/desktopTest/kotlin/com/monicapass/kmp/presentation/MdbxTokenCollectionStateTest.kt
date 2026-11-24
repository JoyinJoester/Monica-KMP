package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

class MdbxTokenCollectionStateTest {
    @Test fun lateSummaryPageAfterBackgroundCannotPublishTitlesOrSelection() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("local-master")
        val revision = object : MdbxRevision {}
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val session = object : MdbxWorkspaceSession {
            override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean) = revision
            override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) = MdbxPage(listOf(MdbxFolder("folder", "API", null, false)), null, revision)
            override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean): MdbxPage<MdbxItem> = error("not called")
            override suspend fun apiTokens(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = withContext(NonCancellable) {
                started.complete(Unit); release.await()
                MdbxPage(listOf(MdbxItem("id", folder, "api-token", "late private title", 1u, false, true)), null, revision)
            }
            override suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail = error("not called")
            override suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult = error("not called")
            override fun lock() {}
        }
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override fun session(location: String) = session
        }
        val state = MdbxWorkspaceState(vault, this, gateway)
        try {
            state.connect(SavedMdbxConnection("path", "source"), "password", null, false, false) {}; yield()
            state.showTokenCollection(null); started.await(); state.updateForeground(false); release.complete(Unit); yield(); delay(30)
            assertFalse(state.unlocked); assertTrue(state.items.isEmpty()); assertTrue(state.tokenSelection.isEmpty())
            assertFalse(state.tokenCollection); assertNull(state.tokenReview)
        } finally { release.complete(Unit); state.lock(true); vault.close() }
    }

    @Test fun stackMetadataIsEncryptedSourceQualifiedAndPatchesOnlyItsOwnSource() = runBlocking {
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("local-master")
        val a = MdbxTokenStack("native-A", listOf("token-one", "token-two"))
        val b = MdbxTokenStack("native-B", listOf("token-one", "token-two"))
        try {
            val generation = vault.sessionGeneration
            vault.saveMdbxTokenStacks(a.source, emptyList(), listOf(a), generation)
            val current = vault.getProviderConnections()
            vault.saveProviderConnections(current.copy(pendingWrites = setOf("retain-other-provider")), generation, expected = vault.getProviderConnections())
            vault.saveMdbxTokenStacks(b.source, emptyList(), listOf(b), generation)
            val updated = vault.saveMdbxTokenStacks(a.source, listOf(a), emptyList(), generation)
            assertEquals(setOf("retain-other-provider"), updated.pendingWrites); assertEquals(listOf(b), updated.mdbxTokenStacks)
            assertFails { vault.saveMdbxTokenStacks(b.source, emptyList(), emptyList(), generation) }
            vault.lock(); assertEquals(VaultOpenResult.Success, vault.unlock("local-master"))
            assertEquals(listOf(b), vault.getProviderConnections().mdbxTokenStacks)
            assertTrue(vault.getAll().isEmpty())
            assertFalse(requireNotNull(storage.read()).toString(Charsets.ISO_8859_1).contains("native-B"))
        } finally { vault.close() }
    }
}
