package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*
import kotlinx.coroutines.*
import uniffi.mdbx_ffi.*

class NativeMdbxSessionTest {
    private val password = "synthetic-desktop-session-password"
    private fun fixture(test: suspend (Path) -> Unit) = runBlocking {
        MdbxNativeRuntime.ensureLoaded()
        val root = Files.createTempDirectory("monica-native-session-")
        try { test(root) } finally {
            Files.walk(root).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    @Test fun windowsIdentityDetectsReplacementEvenWithSameSizeAndTimestamp() = fixture { root ->
        org.junit.Assume.assumeTrue(com.sun.jna.Platform.isWindows())
        val path = root.resolve("identity.bin")
        Files.write(path, byteArrayOf(1, 2, 3))
        val before = windowsFileIdentity(path)
        val time = Files.getLastModifiedTime(path)
        val replacement = root.resolve("replacement.bin")
        Files.write(replacement, byteArrayOf(4, 5, 6))
        Files.setLastModifiedTime(replacement, time)
        Files.move(replacement, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        assertNotEquals(before, windowsFileIdentity(path))
    }

    @Test fun guardedEditCreatesIndependentEncryptedRecoveryAndRejectsStaleReview() = fixture { root ->
        val path = root.resolve("source.mdbx")
        val session = journaledSession(path, "session-test")
        try {
            val empty = session.create(password)
            val project = UUID.randomUUID().toString(); val entry = UUID.randomUUID().toString()
            val first = session.write(empty, listOf(MdbxWriteCommand.CreateProject(project, "Work"),
                MdbxWriteCommand.CreateEntry(entry, project, "login", "First", """{"password":"first-secret","custom":{"keep":true}}""")))
            val page = session.objects(project, first.revision)
            assertEquals("First", page.items.single().title)
            assertFalse(page.toString().contains("first-secret"))
            val second = session.write(first.revision, listOf(MdbxWriteCommand.UpdateEntry(entry, project, "login", "Changed",
                """{"password":"next-secret","custom":{"keep":true}}""")))
            assertEquals(NativeMdbxFailure.CHANGED, assertFailsWith<NativeMdbxException> {
                session.write(first.revision, listOf(MdbxWriteCommand.DeleteEntry(entry, project)))
            }.reason)
            assertTrue(session.reveal(entry, second.revision).payload.contains("next-secret"))
            openVault(second.recoveryPath, password, "recovery-check").use {
                assertTrue(assertNotNull(it.getObject(project, entry)).payloadJson.contains("first-secret"))
            }
            assertFalse(Files.readAllBytes(Path.of(second.recoveryPath)).toString(Charsets.ISO_8859_1).contains("first-secret"))
            session.lock()
            assertEquals(NativeMdbxFailure.LOCKED, assertFailsWith<NativeMdbxException> { session.collections() }.reason)
        } finally { session.close() }
        journaledSession(path, "cold-test").let { cold ->
            try { val rev = cold.open(password); assertEquals("Work", cold.collections(expected = rev).items.single().title) }
            finally { cold.close() }
        }
    }

    @Test fun otherNativeWriterInvalidatesDisplayedRevisionAndUnknownPayloadSurvives() = fixture { root ->
        val path = root.resolve("source.mdbx")
        var project = ""; var unknown = ""
        createVault(path.toString(), password, "seed").use {
            project = it.createProject("Work").projectId
            unknown = it.createObject(project, "com.future.example", "Future", """{"unknown":[1,1,2]}""", 9u).objectId
        }
        val session = journaledSession(path, "session")
        try {
            val stale = session.open(password)
            openVault(path.toString(), password, "other-writer").use { it.createEntry(project, "note", "Other", "{}") }
            assertEquals(NativeMdbxFailure.CHANGED, assertFailsWith<NativeMdbxException> { session.objects(project, stale) }.reason)
            val fresh = session.collections().revision
            val changed = session.write(fresh, listOf(MdbxWriteCommand.RenameProject(project, "Renamed")))
            assertEquals(9u, session.objects(project, changed.revision).items.single { it.id == unknown }.schemaVersion)
            assertEquals("""{"unknown":[1,1,2]}""", session.reveal(unknown, changed.revision).payload)
        } finally { session.close() }
    }

    @Test fun revokedQueuedUnlockCannotPublishAndKeyInputIsNotRetained() = fixture { root ->
        val path = root.resolve("glitter.mdbx")
        val key = ByteArray(32) { 19 }
        val seed = journaledSession(path, "seed")
        try { seed.create(password, key, glitter = true) } finally { seed.close() }
        val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val block = CoroutineScope(worker).launch { entered.countDown(); check(release.await(10, TimeUnit.SECONDS)) }
        check(entered.await(5, TimeUnit.SECONDS))
        val session = journaledSession(path, "queued", worker)
        try {
            supervisorScope {
                val pending = async(start = CoroutineStart.UNDISPATCHED) { session.open(password, key) }
                session.lock(); release.countDown(); block.join()
                assertEquals(NativeMdbxFailure.LOCKED, assertFailsWith<NativeMdbxException> { pending.await() }.reason)
            }
            assertContentEquals(ByteArray(32) { 19 }, key)
            assertEquals(NativeMdbxFailure.LOCKED, assertFailsWith<NativeMdbxException> { session.collections() }.reason)
        } finally { release.countDown(); session.close(); worker.close(); key.fill(0) }
    }

    @Test fun sealedMdbx2UpgradesOnlyWithVerifiedPassword() = fixture { root ->
        val path = root.resolve("upgrade.mdbx")
        java.util.zip.GZIPInputStream(checkNotNull(javaClass.getResourceAsStream("/synthetic-mdbx2.gz"))).use { Files.copy(it, path) }
        val original = inspectVaultMigration(path.toString())
        assertEquals("MDBX-2", original.formatVersion)
        val session = journaledSession(path, "verified-upgrade")
        try {
            assertFails { session.open("wrong-password") }
            assertEquals(original, inspectVaultMigration(path.toString()))
            val revision = session.open("Synthetic-Legacy-Only!")
            assertEquals("MDBX-3", inspectVaultMigration(path.toString()).formatVersion)
            assertEquals(revision.vaultId, session.open("Synthetic-Legacy-Only!").vaultId)
        } finally { session.close() }
    }

    @Test fun legacyFileIsInspectedWithoutAutomaticMigrationOrByteChanges() = fixture { root ->
        val source = Path.of("native/crates/mdbx-storage/test-data/mdbx1-release-1.0.mdbx")
        val path = root.resolve("legacy.mdbx")
        Files.copy(source, path)
        val before = Files.readAllBytes(path)
        val session = journaledSession(path, "legacy-check")
        try {
            assertEquals(NativeMdbxFailure.MIGRATION_REQUIRED,
                assertFailsWith<NativeMdbxException> { session.open("mdbx1-golden-password") }.reason)
            assertContentEquals(before, Files.readAllBytes(path))
        } finally { session.close() }
    }
}
