package com.monicapass.kmp.providers.cloud

import com.monicapass.kmp.providers.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalEncodingApi::class)
class CloudLibraryPersistenceTest {
    private fun fixture(test: suspend (CloudWorkspaceFixture) -> Unit): Unit = runBlocking {
        val f = CloudWorkspaceFixture()
        try { f.prepare(); test(f) } finally { f.close() }
    }
    private fun value(f: CloudWorkspaceFixture) = SavedCloudLibrary(f.file.key, "Personal", "Synthetic description", "synthetic-native-master",
        Base64.encode(ByteArray(32) { 7 }), true)

    @Test fun rememberedCredentialsColdReopenOnlyInsideEncryptedSnapshotAndNeverPortableData() = fixture { f ->
        val initial = value(f); f.vault.saveCloudLibrary(initial, null, f.vault.sessionGeneration)
        val saved = f.vault.getProviderConnections().cloudLibraries.single(); assertEquals(1, saved.revision)
        val ciphertext = f.storage.read()!!.decodeToString()
        for (secret in listOf(initial.name, initial.description, initial.password!!, initial.keyFileBase64!!)) assertFalse(ciphertext.contains(secret))
        val portable = Json.encodeToString(f.vault.exportPortableData(1000)); assertFalse(portable.contains(initial.password!!)); assertFalse(portable.contains(initial.keyFileBase64!!))
        f.vault.lock(); assertIs<VaultOpenResult.Success>(f.vault.unlock("synthetic-master")); assertEquals(saved, f.vault.getProviderConnections().cloudLibraries.single())
        assertFalse(saved.toString().contains("Personal")); assertFalse(saved.toString().contains("master"))
    }

    @Test fun staleWholePageCannotEraseRotateOrResurrectRememberedLibrary() = fixture { f ->
        val empty = f.vault.getProviderConnections(); f.vault.saveCloudLibrary(value(f), null, f.vault.sessionGeneration)
        val first = f.vault.getProviderConnections().cloudLibraries.single(); val cached = f.vault.getProviderConnections()
        f.vault.saveCloudLibrary(first.copy(name = "Renamed", password = "new-synthetic-password"), first, f.vault.sessionGeneration)
        val current = f.vault.getProviderConnections().cloudLibraries.single()
        assertEquals(2, current.revision)
        f.vault.saveProviderConnections(empty, f.vault.sessionGeneration, expected = f.vault.getProviderConnections()); f.vault.saveProviderConnections(cached, f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
        assertEquals(current, f.vault.getProviderConnections().cloudLibraries.single())
        assertFailsWith<IllegalStateException> { f.vault.saveCloudLibrary(first, first, f.vault.sessionGeneration) }
        assertFailsWith<IllegalStateException> { f.vault.removeCloudLibrary(first, f.vault.sessionGeneration) }
        f.vault.removeCloudLibrary(current, f.vault.sessionGeneration); f.vault.saveProviderConnections(cached, f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
        assertTrue(f.vault.getProviderConnections().cloudLibraries.isEmpty())
    }

    @Test fun accountDisconnectRetainsLibraryAndOldGenerationCannotChangeIt() = fixture { f ->
        val generation = f.vault.sessionGeneration; f.vault.saveCloudLibrary(value(f), null, generation)
        val saved = f.vault.getProviderConnections().cloudLibraries.single()
        f.vault.removeCloudAccount(f.account, generation); assertEquals(saved, f.vault.getProviderConnections().cloudLibraries.single())
        assertFailsWith<IllegalStateException> { f.vault.saveCloudLibrary(saved, saved, generation) }
        f.vault.lock(); f.vault.unlock("synthetic-master")
        assertFailsWith<IllegalStateException> { f.vault.removeCloudLibrary(saved, generation) }
        f.vault.saveCloudAccount(f.account, null, f.vault.sessionGeneration)
        f.vault.removeCloudLibrary(saved, f.vault.sessionGeneration)
        assertEquals(listOf(f.account), f.vault.getProviderConnections().cloudAccounts)
    }

    @Test fun fileIdsSeparateDuplicateNamesAndAccountRotationAndOtherConnectionsArePreserved() = fixture { f ->
        val generation = f.vault.sessionGeneration; val first = value(f); val second = first.copy(key = first.key.copy(itemId = "other-file"))
        f.vault.saveCloudLibrary(first, null, generation); f.vault.saveCloudLibrary(second, null, generation)
        val cached = f.vault.getProviderConnections(); val native = SavedKeePassConnection("local", "Local", "local.kdbx")
        f.vault.saveProviderConnections(cached.copy(localKeePass = listOf(native)), generation, expected = f.vault.getProviderConnections())
        f.vault.saveCloudAccount(f.account.copy(tokens = f.account.tokens.copy(accessToken = "rotated-synthetic")), f.account, generation)
        val current = f.vault.getProviderConnections(); assertEquals(2, current.cloudLibraries.size); assertEquals(listOf(native), current.localKeePass)
        assertEquals("rotated-synthetic", current.cloudAccounts.single().tokens.accessToken)
        val saved = current.cloudLibraries.first(); f.vault.removeCloudLibrary(saved, generation)
        assertEquals(1, f.vault.getProviderConnections().cloudLibraries.size); assertEquals(2, f.rows.size)
    }

    @Test fun unknownOldSnapshotsDefaultAndCredentialLimitsRejectAmbiguousOrUnboundedRecords() {
        assertTrue(Json.decodeFromString<ProviderConnections>("{}").cloudLibraries.isEmpty())
        val key = CloudFileKey("account", "drive", "file")
        val legacy = Json.parseToJsonElement(Json.encodeToString(SavedCloudLibrary(key, "Name")))
        assertTrue(Json.decodeFromString<SavedCloudLibrary>(legacy.toString()).passwordRequired)
        assertFailsWith<IllegalArgumentException> { SavedCloudLibrary(key, " name ") }
        assertFailsWith<IllegalArgumentException> { SavedCloudLibrary(key, "Name", password = "x".repeat(32_769)) }
        assertFailsWith<IllegalArgumentException> { SavedCloudLibrary(key, "Name", keyFileBase64 = "!!!!", keyFileRequired = true) }
        assertFailsWith<IllegalArgumentException> { SavedCloudLibrary(key, "Name", keyFileBase64 = "AQID", keyFileRequired = false) }
        assertFailsWith<IllegalArgumentException> { SavedCloudLibrary(key, "Name", description = "x".repeat(4097)) }
    }
}
