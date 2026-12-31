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

    @Test fun standardDeviceCannotCommitAnUnreadablePowerEntry() = fixture { root ->
        val path = root.resolve("power.mdbx")
        val project = createVaultWithTigaMode(path.toString(), password, "seed", MdbxTigaMode.POWER).use {
            it.createProject("Restricted").projectId
        }
        val session = journaledSession(path, "standard-device")
        try {
            val rev = session.open(password)
            assertFalse(rev.writeAllowed)
            assertFalse(session.collections(expected = rev).items.single { it.id == project }.writeAllowed)
            repeat(2) {
                val create = MdbxWriteCommand.CreateEntry(UUID.randomUUID().toString(), project, "login", "Denied", "{}")
                assertEquals(NativeMdbxFailure.POLICY, assertFailsWith<NativeMdbxException> {
                    session.write(rev, listOf(create))
                }.reason)
                assertTrue(session.pendingOperations().isEmpty())
                assertTrue(session.objects(project, rev).items.isEmpty())
            }
        } finally { session.close() }
        openVault(path.toString(), password, "independent").use {
            assertTrue(it.listObjectSummaries(project, null, 100u, null).items.isEmpty())
        }
    }

    @Test fun tenThousandEntriesPageWithoutGapsOrRepeatedIdsAfterReopen() = fixture { root ->
        val path = root.resolve("large.mdbx")
        val ids = List(10_000) { UUID.randomUUID().toString() }
        val project = createVault(path.toString(), password, "seed").use { vault ->
            val folder = vault.createProject("Large").projectId
            ids.chunked(250).forEach { batch ->
                vault.executeWriteOperation(UUID.randomUUID().toString(), "fixture", batch.map {
                    MdbxWriteCommand.CreateEntry(it, folder, "login", "Same title", "{}")
                })
            }
            folder
        }
        val session = journaledSession(path, "reader")
        try {
            val rev = session.open(password)
            val seen = mutableSetOf<String>()
            var cursor: String? = null
            do {
                val page = session.objects(project, rev, cursor)
                assertTrue(page.items.size in 1..100)
                page.items.forEach { assertTrue(seen.add(it.id)) }
                cursor = page.cursor
            } while (cursor != null)
            assertEquals(ids.toSet(), seen)
            // More than three empty scan windows must still reach the end of the folder.
            val last = seen.last()
            val updated = session.write(rev, listOf(MdbxWriteCommand.UpdateEntry(last, project, "login", "Needle 中文", "{}")))
            val after = updated.revision
            assertEquals(last, session.searchObjects(after, "nEeDle 中", project, "login").items.single().id)
            assertTrue(session.searchObjects(after, "Needle", project, "note").items.isEmpty())
            val absent = session.searchObjects(after, "missing", project)
            assertTrue(absent.items.isEmpty())
            assertNull(absent.cursor)
            val matches = mutableSetOf<String>()
            do {
                val page = session.searchObjects(after, "SAME", project, cursor = cursor)
                page.items.forEach { assertTrue(matches.add(it.id)) }
                cursor = page.cursor
            } while (cursor != null)
            assertEquals(seen - last, matches)
        } finally { session.close() }
    }

    @Test fun batchPreviewsAndRetirementKeepOneRecoverableTransaction() = fixture { root ->
        val session = journaledSession(root.resolve("batch.mdbx"), "session-test")
        try {
            val folder = UUID.randomUUID().toString()
            val other = UUID.randomUUID().toString()
            val ids = List(18) { UUID.randomUUID().toString() }
            val seed = session.write(session.create(password), buildList {
                add(MdbxWriteCommand.CreateProject(folder, "Work"))
                add(MdbxWriteCommand.CreateProject(other, "Other"))
                ids.forEach { add(MdbxWriteCommand.CreateEntry(it, if (it == ids.last()) other else folder, "login", "Login", "{}")) }
            })
            val rev = seed.revision
            val page = session.objects(folder, rev)
            assertEquals(ids.dropLast(1).toSet(), page.items.map { it.id }.toSet())
            assertTrue(page.items.all { it.writeAllowed })
            val batch = ids.take(16).reversed()
            assertEquals(batch, session.revealBatch(batch, rev, forExport = true).map { it.item.id })
            assertFailsWith<IllegalArgumentException> { session.revealBatch(ids, rev) }
            assertEquals(ids.toSet(), session.unlinkedLogins(ids, rev))
            assertEquals(NativeMdbxFailure.CHANGED, assertFailsWith<NativeMdbxException> {
                session.retireUnlinkedLogins(rev, ids, folder)
            }.reason)
            assertEquals(1, session.pendingOperations().size)
            assertEquals(page.items, session.objects(folder, rev).items)
            val removed = session.retireUnlinkedLogins(rev, batch, folder)
            val pending = session.pendingOperations()
            assertEquals(2, pending.size)
            assertEquals(batch.toSet(), pending.single { it.id == removed.operationId }.subjects.toSet())
            assertEquals(batch.toSet(), session.searchObjects(removed.revision, "login", folder, deleted = true).items.map { it.id }.toSet())
            assertEquals(ids[16], session.objects(folder, removed.revision).items.single().id)
            openVault(removed.recoveryPath, password, "recovery").use { vault ->
                assertEquals(17, vault.listObjectSummaries(folder, null, 100u, null).items.size)
            }
            session.acknowledgeOperation(removed.operationId!!, removed.proof!!, removed.commitId)
            assertEquals(seed.operationId, session.pendingOperations().single().id)
        } finally { session.close() }
    }

    @Test fun isolatedV1UpgradeAndBothBackupGenerationsRetainOriginalObjectAndAttachment() = fixture { root ->
        val golden = Path.of("native/crates/mdbx-storage/test-data/mdbx1-release-1.0.mdbx")
        val original = Files.readAllBytes(golden)
        val source = Files.write(root.resolve("original.mdbx"), original)
        val before = root.resolve("before.mdbx")
        val after = root.resolve("after.mdbx")
        val legacyPassword = "mdbx1-golden-password"
        val info = createPortableBackup(source.toString(), before.toString())
        assertEquals("MDBX-1", info.formatVersion)
        val wrong = Files.copy(before, root.resolve("wrong.mdbx"))
        assertFailsWith<MdbxFfiException> { openVault(wrong.toString(), "wrong", "negative").close() }
        val copies = listOf("working", "from-before", "from-after")
        var oldId: String? = null
        var oldPayload: String? = null
        for (name in copies) {
            val path = Files.copy(if (name == "from-after") after else before, root.resolve("$name.mdbx"))
            // Only the isolated copy goes through the migration-capable binding.
            if (name != "from-after") openVault(path.toString(), legacyPassword, "migrate").close()
            assertEquals("MDBX-3", inspectVaultMigration(path.toString()).formatVersion)
            val session = journaledSession(path, name)
            try {
                val rev = session.open(legacyPassword)
                assertEquals(info.vaultId, rev.vaultId)
                val project = session.collections(expected = rev).items.single().id
                val item = session.objects(project, rev).items.single()
                assertEquals("MDBX1 Golden Login", item.title)
                val detail = session.reveal(item.id, rev)
                assertEquals(oldId ?: item.id, item.id)
                assertEquals(oldPayload ?: detail.payload, detail.payload)
                oldId = item.id
                oldPayload = detail.payload
                assertEquals("MDBX1 golden attachment bytes\n", session.attachment(rev, detail.attachments.single()).decodeToString())
                if (name == "working") {
                    val added = UUID.randomUUID().toString()
                    val first = session.write(rev, listOf(MdbxWriteCommand.CreateEntry(added, project, "login", "New", "{}")))
                    val edit = session.write(first.revision, listOf(MdbxWriteCommand.UpdateEntry(added, project, "login", "Edited", "{}")))
                    val trash = session.write(edit.revision, listOf(MdbxWriteCommand.DeleteEntry(added, project)))
                    session.copyComplete(trash.revision, after)
                    session.lock()
                    assertFailsWith<NativeMdbxException> { session.collections() }
                } else if (name == "from-after") {
                    assertEquals("Edited", session.objects(project, rev, deleted = true).items.single().title)
                }
            } finally { session.close() }
        }
        assertContentEquals(original, Files.readAllBytes(source))
        assertEquals("MDBX-1", inspectVaultMigration(before.toString()).formatVersion)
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
