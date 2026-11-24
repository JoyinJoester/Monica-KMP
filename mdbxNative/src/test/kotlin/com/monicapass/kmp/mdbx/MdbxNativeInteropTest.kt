package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.test.*
import uniffi.mdbx_ffi.*

class MdbxNativeInteropTest {
    private val password = "synthetic-native-password"
    private val device = MdbxDeviceContext(MdbxDeviceAssurance.STANDARD, false, false, false)
    private fun fixture(test: (Path) -> Unit) {
        MdbxNativeRuntime.ensureLoaded()
        val directory = Files.createTempDirectory("monica-mdbx-test-")
        try { test(directory) } finally {
            Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    @Test fun packagedWindowsBindingCreatesAndReopensRealEncryptedRecords() = fixture { directory ->
        val path = directory.resolve("vault.mdbx").toString()
        var entryId = ""; var projectId = ""
        createVault(path, password, "pc-test").use { vault ->
            assertEquals("MDBX-2", mdbxRuntimeManifest().storageFormat)
            projectId = vault.createProject("Project").projectId
            entryId = vault.createEntry(projectId, "login", "Account", """{"username":"alice","password":"secret-marker-918"}""").entryId
            assertEquals(entryId, vault.listObjectSummaries(projectId, null, 50u, null).items.single().objectId)
        }
        assertFalse(Files.readAllBytes(Path.of(path)).toString(Charsets.ISO_8859_1).contains("secret-marker-918"))
        assertFailsWith<MdbxFfiException> { openVault(path, "wrong", "pc-test") }
        openVault(path, password, "pc-test").use { vault ->
            assertEquals(projectId, vault.listCollectionSummaries(50u, null).items.single().collectionId)
            val result = vault.revealObjectWithDeviceContext(entryId, device)
            assertTrue(result.authorization.outcome in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS))
            assertTrue(assertNotNull(result.`object`).payloadJson.contains("secret-marker-918"))
        }
    }

    @Test fun guardedWriteRejectsStaleRevisionAndRetainsUnknownNativeObject() = fixture { directory ->
        val path = directory.resolve("vault.mdbx").toString()
        createVault(path, password, "pc-test").use { vault ->
            val project = vault.createProject("Project").projectId
            val unknown = vault.createObject(project, "com.example.future.entry", "Future record", """{"nested":{"keep":true},"duplicate":[1,1,2]}""", 7u)
            val stale = vault.listBranches()
            val entry = vault.createEntry(project, "login", "First", """{"password":"first"}""")
            assertFailsWith<MdbxFfiException> {
                vault.executeGuardedWriteOperation(vault.info().vaultId, stale, UUID.randomUUID().toString(),
                    listOf(MdbxWriteCommand.UpdateEntry(entry.entryId, project, "login", "Wrong", "{}")))
            }
            assertEquals("First", vault.getObjectSummary(entry.entryId)!!.title)
            assertEquals(unknown.payloadJson, vault.revealObjectWithDeviceContext(unknown.objectId, device).`object`!!.payloadJson)
            assertEquals(7u, vault.getObjectSummary(unknown.objectId)!!.payloadSchemaVersion)
        }
    }

    @Test fun glitterRequiresBothFactorsAndUsesAuthorizedDisclosure() = fixture { directory ->
        val path = directory.resolve("glitter.mdbx").toString()
        val key = ByteArray(32) { 7 }
        var entryId = ""
        createVaultWithPasswordSecurityKey(path, password, key, "pc-test", MdbxTigaMode.GLITTER, device).use { vault ->
            val project = vault.createProject("Glitter").projectId
            entryId = vault.createEntry(project, "login", "Account", """{"password":"glitter-secret"}""").entryId
        }
        assertFailsWith<MdbxFfiException> { openVault(path, password, "pc-test") }
        assertFailsWith<MdbxFfiException> { openVaultWithSecurityKey(path, key, "pc-test") }
        assertFailsWith<MdbxFfiException> { openVaultWithPasswordSecurityKeyAndDeviceContext(path, password, ByteArray(32) { 8 }, "pc-test", device) }
        openVaultWithPasswordSecurityKeyAndDeviceContext(path, password, key, "pc-test", device).use { vault ->
            val summary = assertNotNull(vault.getObjectSummary(entryId))
            assertFailsWith<MdbxFfiException> { vault.getObject(summary.collectionId, entryId) }
            assertTrue(assertNotNull(vault.revealObjectWithDeviceContext(entryId, device).`object`).payloadJson.contains("glitter-secret"))
        }
        key.fill(0)
    }

    @Test fun creationNeverOverwritesExistingVaultAndClosedHandleCannotRead() = fixture { directory ->
        val path = directory.resolve("existing.mdbx").toString()
        val vault = createVault(path, password, "pc-test")
        vault.close()
        val bytes = Files.readAllBytes(Path.of(path))
        assertFails { vault.listCollectionSummaries(50u, null) }
        assertFailsWith<MdbxFfiException> { createVault(path, password, "pc-test") }
        assertContentEquals(bytes, Files.readAllBytes(Path.of(path)))
        val info = inspectVaultMigration(path)
        assertTrue(info.initialized); assertFalse(info.requiresUpgrade)
    }
}
