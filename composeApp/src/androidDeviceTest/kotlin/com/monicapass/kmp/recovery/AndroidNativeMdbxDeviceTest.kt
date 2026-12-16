package com.monicapass.kmp.mdbx

import android.os.Process
import android.content.ContentValues
import android.provider.MediaStore
import android.os.Environment
import androidx.test.core.app.ActivityScenario
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.providers.AndroidMdbxWorkspaceGateway
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.providers.AndroidMdbxInstallationStore
import com.monicapass.kmp.providers.NativeMdbxJournalAccess
import com.monicapass.kmp.providers.NativeMdbxWorkspaceSession
import com.monicapass.kmp.providers.NativeMdbxPackage
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.vault.*
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.mdbx_ffi.*
import kotlin.test.*

/** Uses the installed Android ABI and real application vault/journal crypto. */
@RunWith(AndroidJUnit4::class)
class AndroidNativeMdbxDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val args get() = InstrumentationRegistry.getArguments()
    private val password = "Synthetic-MDBX-20261129!"
    private fun root(name: String): File {
        require(context.packageName == "com.monicapass.kmp.recoverytest")
        require(args.getString("recoveryFixture") == "true")
        require(args.getString("fixtureUserId") == (Process.myUid() / 100_000).toString())
        require(name.matches(Regex("[a-zA-Z0-9_-]+")))
        MdbxNativeRuntime.initialize(context)
        assertTrue(MdbxNativeRuntime.isAvailable)
        MdbxNativeRuntime.ensureLoaded()
        return File(MdbxNativeRuntime.privateFilesDirectory(context).toFile(), "native-acceptance-20261129/$name").apply { mkdirs() }
    }
    private suspend fun local(root: File): SecureVaultService {
        val service = SecureVaultService(JvmFileVaultStorage(File(root, "local.mkv")), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        if (File(root, "local.mkv").exists()) assertIs<VaultOpenResult.Success>(service.unlock(password))
        else assertIs<VaultCreateResult.Success>(service.create(password))
        return service
    }

    @Test fun powerRefusesNewEntriesBeforePublishingFolderOrJournal() = runBlocking<Unit> {
        val directory = root("power-${UUID.randomUUID()}")
        val path = directory.toPath().resolve("power.mdbx")
        val service = local(directory)
        val access = NativeMdbxJournalAccess(service, directory.toPath(), AndroidMdbxInstallationStore(context))
        val session = NativeMdbxSession(path, access.deviceId(), journalFactory = access.journalFactory())
        try {
            createVaultWithTigaMode(path.toString(), password, "seed", MdbxTigaMode.POWER).close()
            val rev = session.open(password)
            repeat(2) {
                val project = UUID.randomUUID().toString()
                val entry = UUID.randomUUID().toString()
                assertEquals(NativeMdbxFailure.POLICY, assertFailsWith<NativeMdbxException> {
                    session.write(rev, listOf(MdbxWriteCommand.CreateProject(project, "Restricted"),
                        MdbxWriteCommand.CreateEntry(entry, project, "login", "Denied", "{}")))
                }.reason)
                assertTrue(session.pendingOperations().isEmpty())
                assertTrue(session.collections(expected = rev).items.isEmpty())
            }
        } finally { session.close(); service.close() }
        openVault(path.toString(), password, "verify").use { assertTrue(it.listCollectionSummaries(100u, null).items.isEmpty()) }
    }

    @Test fun androidPrivatePathIdentityAndTrustedRootAgree() = runBlocking<Unit> {
        val directory = root("path-${UUID.randomUUID()}").toPath()
        val trusted = MdbxNativeRuntime.durableStorageRoot
        val diagnostics = mutableListOf("data=${context.applicationInfo.dataDir}", "files=${context.filesDir}", "trusted=$trusted", "real=${directory.toRealPath()}")
        var part: java.nio.file.Path? = directory
        var invalid = false
        while (part != null) {
            val attributes = Files.readAttributes(part, java.nio.file.attribute.BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS)
            diagnostics += "$part directory=${attributes.isDirectory} symlink=${attributes.isSymbolicLink} other=${attributes.isOther}"
            invalid = invalid || attributes.isSymbolicLink || attributes.isOther
            part = part.parent
        }
        val file = directory.resolve("identity.bin")
        Files.write(file, byteArrayOf(1))
        diagnostics += "nlink=${Files.getAttribute(file, "unix:nlink", java.nio.file.LinkOption.NOFOLLOW_LINKS)}"
        instrumentation.sendStatus(0, android.os.Bundle().apply { putString("stream", diagnostics.joinToString("\n")+"\n") })
        assertTrue(directory.normalize().startsWith(trusted), diagnostics.joinToString("\n"))
        assertFalse(invalid, diagnostics.joinToString("\n"))
        assertEquals(1L, (Files.getAttribute(file, "unix:nlink", java.nio.file.LinkOption.NOFOLLOW_LINKS) as Number).toLong())
        val link = directory.resolve("untrusted-link")
        Files.createSymbolicLink(link, directory)
        val rejected = NativeMdbxSession(link.resolve("must-not-create.mdbx"), "synthetic-path-test")
        try {
            val error = assertFailsWith<NativeMdbxException> { rejected.create(password) }
            assertEquals(NativeMdbxFailure.INVALID_PATH, error.reason)
            assertFalse(Files.exists(directory.resolve("must-not-create.mdbx")))
        } finally { rejected.close() }
    }

    @Test fun androidJournalPlatformPreflight() = runBlocking<Unit> {
        val root = root("preflight-${UUID.randomUUID()}")
        val local = local(root)
        try {
            val access = NativeMdbxJournalAccess(local, root.toPath(), AndroidMdbxInstallationStore(context))
            val device = access.deviceId()
            assertEquals(device, NativeMdbxJournalAccess(local, root.toPath(), AndroidMdbxInstallationStore(context)).deviceId())
            val observed = mutableListOf<java.nio.file.Path>()
            NativeJournalDurability.ensureDirectories(root.toPath().resolve("absolute/path")) { observed.add(it) }
            assertTrue(observed.isNotEmpty())
            assertTrue(observed.all { it.isAbsolute && it.startsWith(MdbxNativeRuntime.durableStorageRoot) })
            assertEquals(MdbxNativeRuntime.durableStorageRoot, observed.first())
            access.journalFactory()("0".repeat(64)).exclusive { assertTrue(records().isEmpty()) }
        } finally { local.close() }
    }

    @Test fun installationIdentitySurvivesStoreRecreationAndRejectsInvalidOrCorruptInput() = runBlocking<Unit> {
        root("identity-${UUID.randomUUID()}")
        val store = AndroidMdbxInstallationStore(context)
        val alias = "mdbx-native-installation-v1"
        val initial = store.get(alias) ?: UUID.randomUUID().toString().toByteArray().also { store.put(alias, it) }
        val prefs = context.getSharedPreferences("monica_mdbx_installation", 0)
        val encrypted = requireNotNull(prefs.getString(alias, null))
        try {
            assertContentEquals(initial, AndroidMdbxInstallationStore(context).get(alias))
            assertFails { store.get("unrelated-credential") }
            assertFails { store.put("unrelated-credential", initial) }
            assertFails { store.put(alias, "not-a-UUID".toByteArray()) }
            assertEquals(encrypted, prefs.getString(alias, null))
            val corrupt = android.util.Base64.decode(encrypted, android.util.Base64.NO_WRAP)
            corrupt[corrupt.lastIndex] = (corrupt.last().toInt() xor 1).toByte()
            val encoded = android.util.Base64.encodeToString(corrupt, android.util.Base64.NO_WRAP)
            assertTrue(prefs.edit().putString(alias, encoded).commit())
            assertFails { AndroidMdbxInstallationStore(context).get(alias) }
            assertEquals(encoded, prefs.getString(alias, null))
        } finally {
            assertTrue(prefs.edit().putString(alias, encrypted).commit()); initial.fill(0)
        }
    }

    @Test fun installationIdentityKeyLossPreservesCiphertextAndRejectsReplacement() = runBlocking<Unit> {
        val owned = root("identity-key-loss-${UUID.randomUUID()}")
        require(args.getString("identityKeyLossFixture") == "true")
        val alias = "mdbx-native-installation-v1"
        val prefs = context.getSharedPreferences("monica_mdbx_installation", 0)
        // Only a fresh isolated test installation with no prior identity is accepted.
        require(!prefs.contains(alias))
        val store = AndroidMdbxInstallationStore(context)
        val value = UUID.randomUUID().toString().toByteArray()
        try {
            store.put(alias, value)
            val encrypted = requireNotNull(prefs.getString(alias, null))
            File(owned, "original-ciphertext.txt").writeText(encrypted)
            java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                .deleteEntry("monica.mdbx.installation-metadata-v1")
            assertFails { store.get(alias) }
            assertFails { store.put(alias, UUID.randomUUID().toString().toByteArray()) }
            assertEquals(encrypted, prefs.getString(alias, null))
        } finally { value.fill(0); store.delete(alias) }
    }

    @Test fun androidDirectoryInitializationRetriesParentFsyncBeforeNativeDispatch() = runBlocking<Unit> {
        val root = root("directory-${UUID.randomUUID()}").toPath()
        val local = local(root.toFile())
        val generation = local.sessionGeneration
        val cipher = object : NativeMdbxJournalCipher {
            override suspend fun seal(scope: String, plaintext: ByteArray) = local.sealNativeOperationIdentity(scope, plaintext, generation)
            override suspend fun open(scope: String, ciphertext: ByteArray) = local.openNativeOperationIdentity(scope, ciphertext, generation)
        }
        var retrying = false
        val journal = NativeMdbxJournal(root.resolve("new-parent/source"), cipher)
        val session = NativeMdbxSession(root.resolve("vault.mdbx"), "synthetic", journalFactory = {
            if (retrying) journal else NativeMdbxJournal(root.resolve("bootstrap"), cipher)
        })
        try {
            val revision = session.create(password); retrying = true
            var dispatched = false
            session.operationBoundaryObserver = { phase, _ -> if (phase == "EXECUTING") dispatched = true }
            journal.directorySyncObserver = { if (it == root) error("synthetic Android parent fsync failure") }
            repeat(2) {
                assertFails { session.write(revision, listOf(MdbxWriteCommand.CreateProject(UUID.randomUUID().toString(), "blocked"))) }
                assertTrue(Files.isDirectory(root.resolve("new-parent/source"))); assertFalse(dispatched)
                assertTrue(session.collections(expected=revision).items.isEmpty())
            }
            val observed = mutableListOf<java.nio.file.Path>()
            journal.directorySyncObserver = { observed.add(it) }
            val saved = session.write(revision, listOf(MdbxWriteCommand.CreateProject(UUID.randomUUID().toString(), "once")))
            assertTrue(dispatched); assertEquals(1, session.collections(expected=saved.revision).items.size)
            assertTrue(observed.indexOf(root) < observed.indexOf(root.resolve("new-parent")))
            session.acknowledgeOperation(saved.operationId!!, saved.proof!!, saved.commitId)
        } finally { session.close(); local.close() }
    }

    @Test fun mainActivityNativeGatewayImportsSafPackageAndRetainsWorkingCopyAfterSourceLoss() = runBlocking<Unit> {
        val owned = root("activity-${UUID.randomUUID()}")
        val local = AndroidVaultRuntime.get(context)
        if (local.hasVault()) assertIs<VaultOpenResult.Success>(local.unlock(password))
        else assertIs<VaultCreateResult.Success>(local.create(password))
        val access = NativeMdbxJournalAccess(local, MdbxNativeRuntime.privateFilesDirectory(context), AndroidMdbxInstallationStore(context))
        val source = NativeMdbxSession(owned.toPath().resolve("source.mdbx"), access.deviceId(), journalFactory=access.journalFactory())
        val complete = owned.toPath().resolve("complete").also { Files.createDirectory(it) }
        val zip = owned.toPath().resolve("source.zip")
        try {
            val revision = source.write(source.create(password), listOf(MdbxWriteCommand.CreateProject(UUID.randomUUID().toString(), "SAF synthetic"))).revision
            source.copyComplete(revision, complete.resolve("vault.mdbx"))
        } finally { source.close() }
        NativeMdbxPackage.pack(complete.resolve("vault.mdbx"), zip)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "Monica-native-${UUID.randomUUID()}.zip")
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        try {
            context.contentResolver.openOutputStream(uri)!!.use { output -> Files.newInputStream(zip).use { it.copyTo(output) } }
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                lateinit var gateway: AndroidMdbxWorkspaceGateway
                activity.onActivity { gateway = it.mdbxGateway }
                assertTrue(gateway.available)
                val selected = gateway.importSource(uri)
                assertTrue(selected.privateWorkingCopy); assertEquals(uri.toString(), selected.externalSource)
                val session = gateway.session(selected.location)
                try {
                    var revision = session.open(password, null, false, false)
                    assertEquals("SAF synthetic", session.folders(expected=revision).items.single().title)
                    assertEquals(1, context.contentResolver.delete(uri, null, null))
                    assertFails { gateway.importSource(uri) }
                    val result = session.write(revision, MdbxChange.Folder(title="private retained"))
                    result.operation?.let { session.acknowledgeOperation(it) }; revision=result.revision
                    assertEquals(2, session.folders(expected=revision).items.size)
                    session.lock()
                    assertFails { session.folders(expected=revision) }
                    revision=session.open(password, null, false, false)
                    assertEquals(2, session.folders(expected=revision).items.size)
                } finally { session.lock() }
            }
            println("ANDROID_MAIN_GATEWAY safContentUri=true completeImport=true sourceLossRetainsLocal=true")
        } finally { context.contentResolver.delete(uri, null, null); local.lock() }
    }

    @Test fun installedAbiSharedGatewayAndCompleteColdRestore() = runBlocking<Unit> {
        val root = root("functional-${UUID.randomUUID()}")
        val local = local(root)
        val access = NativeMdbxJournalAccess(local, root.toPath(), AndroidMdbxInstallationStore(context))
        val path = root.toPath().resolve("vault.mdbx")
        val archive = root.toPath().resolve("export.zip")
        val session = NativeMdbxWorkspaceSession(path, access) { source -> Files.copy(source, archive); archive.toString() }
        var id = ""; var folder = ""; var snapshot = ""
        val original = ByteArray(2 * 1024 * 1024) { (it % 241).toByte() }
        try {
            var revision = session.open(password, null, true, false)
            suspend fun accept(result: MdbxWriteResult) {
                revision = result.revision
                result.operation?.let { session.acknowledgeOperation(it) }
            }
            accept(session.write(revision, MdbxChange.Folder(title = "Synthetic")))
            folder = session.folders(expected = revision).items.single().id
            val upload = MdbxUpload("synthetic.bin", "application/octet-stream", original.copyOf())
            try { accept(session.write(revision, MdbxChange.Entry(folder = folder, type = "login", title = "Before",
                payload = "{\"password_plain\":\"synthetic\",\"future\":9007199254740993}", uploads = listOf(upload)))) }
            finally { upload.clear() }
            id = session.items(folder, revision).items.single().id
            val detail = session.reveal(id, revision)
            assertContentEquals(original, session.attachment(revision, detail.attachments.single()))
            accept(session.changeSnapshot(revision, MdbxSnapshotAction.CREATE, "Retained"))
            snapshot = session.snapshots(revision).items.single().id
            accept(session.write(revision, MdbxChange.Entry(id, folder, "login", "After", "{\"password_plain\":\"later\",\"future\":9007199254740993}")))
            val item = session.items(folder, revision).items.single()
            accept(session.write(revision, MdbxChange.Trash(item, false)))
            assertTrue(session.items(folder, revision).items.isEmpty())
            val trashed = session.items(folder, revision, deleted = true).items.single()
            accept(session.write(revision, MdbxChange.Trash(trashed, true)))
            assertTrue(session.history(revision).items.isNotEmpty())
            assertEquals(archive.toString(), session.exportComplete(revision))
            session.lock()
            assertFails { session.reveal(id, revision) }
            val unpacked = root.toPath().resolve("unpacked")
            Files.newInputStream(archive).use { NativeMdbxPackage.unpack(it, unpacked) }
            val imported = NativeMdbxSession(unpacked.resolve("vault.mdbx"), access.deviceId(), journalFactory = access.journalFactory())
            val restored = root.toPath().resolve("restored.mdbx")
            try {
                val importedRevision = imported.open(password)
                imported.copyComplete(importedRevision, restored, true)
                val retained = Files.readAllBytes(restored)
                val retainedManifest = Files.readAllBytes(restored.resolveSibling("restored.mdbx.backup.json"))
                assertFails { imported.copyComplete(importedRevision, restored, true) }
                assertContentEquals(retained, Files.readAllBytes(restored))
                assertContentEquals(retainedManifest, Files.readAllBytes(restored.resolveSibling("restored.mdbx.backup.json")))
            } finally { imported.close() }
            val cold = NativeMdbxWorkspaceSession(restored, access)
            try {
                var fresh = cold.open(password, null, false, false)
                assertEquals("After", cold.reveal(id, fresh).item.title)
                assertTrue(cold.reveal(id, fresh).payload.contains("9007199254740993"))
                assertContentEquals(original, cold.attachment(fresh, cold.reveal(id, fresh).attachments.single()))
                assertEquals(snapshot, cold.snapshots(fresh).items.single().id)
                val result = cold.changeSnapshot(fresh, MdbxSnapshotAction.RESTORE, snapshot)
                fresh = result.revision
                assertEquals("Before", cold.reveal(id, fresh).item.title)
                assertContentEquals(original, cold.attachment(fresh, cold.reveal(id, fresh).attachments.single()))
            } finally { cold.lock() }
            println("ANDROID_NATIVE_FUNCTIONAL pid=${Process.myPid()} abi=${android.os.Build.SUPPORTED_ABIS.first()} completeRestore=true retainedSnapshot=true blob=true")
        } finally { session.lock(); local.close(); original.fill(0) }
    }

    @Test fun processBoundary() = runBlocking<Unit> {
        val action = requireNotNull(args.getString("action")); require(action in listOf("create", "edit", "snapshot"))
        val phase = requireNotNull(args.getString("phase")); require(phase in listOf("PREPARED", "EXECUTING", "NATIVE_COMMITTED", "COMMITTED", "ACKED"))
        val mode = requireNotNull(args.getString("mode")); require(mode in listOf("seed", "execute", "recover"))
        val label = requireNotNull(args.getString("fixtureCase"))
        val root = root(label); val local = local(root)
        val access = NativeMdbxJournalAccess(local, root.toPath(), AndroidMdbxInstallationStore(context))
        fun haltAt(boundary: String) {
            if (mode == "execute" && boundary == phase) {
                File(root, "boundary.txt").outputStream().use { stream ->
                    stream.write("$boundary:${Process.myPid()}".toByteArray()); stream.fd.sync()
                }
                Process.killProcess(Process.myPid())
                error("Process kill did not terminate the synthetic executor")
            }
        }
        val journals = access.journalFactory()
        val session = NativeMdbxSession(root.toPath().resolve("vault.mdbx"), access.deviceId(), journalFactory = { source ->
            journals(source).also { journal -> journal.cleanupBoundaryObserver = { boundary, _ -> haltAt(boundary) } }
        })
        val ids = File(root, "ids.txt")
        try {
            if (mode == "seed") {
                check(!ids.exists())
                val values = List(4) { UUID.randomUUID().toString() }; ids.writeText(values.joinToString("\n"))
                val (project, entry, asset) = values
                val result = session.write(session.create(password), listOf(MdbxWriteCommand.CreateProject(project, "Fixture"),
                    MdbxWriteCommand.CreateEntry(entry, project, "login", "Before", "{\"future\":9007199254740993}")),
                    listOf(MdbxAttachmentBatchCommand.Create(asset, project, entry, "synthetic.bin", null, byteArrayOf(1,2,3))))
                session.acknowledgeOperation(result.operationId!!, result.proof!!, result.commitId)
                println("ANDROID_NATIVE_SEEDED pid=${Process.myPid()}")
            } else {
                val (project, entry, asset, created) = ids.readLines()
                val revision = session.open(password)
                if (mode == "execute") {
                    session.operationBoundaryObserver = { boundary, _ -> haltAt(boundary) }
                    val result = when (action) {
                        "create" -> session.write(revision, listOf(MdbxWriteCommand.CreateEntry(created, project, "login", "Created once", "{}")))
                        "edit" -> session.write(revision, listOf(MdbxWriteCommand.UpdateEntry(entry, project, "login", "After", "{\"future\":9007199254740993}")), listOf(MdbxAttachmentBatchCommand.Replace(asset, byteArrayOf(4,5,6,7))))
                        else -> session.changeSnapshot(revision, NativeMdbxSnapshotAction.CREATE, "Crash snapshot")
                    }
                    session.acknowledgeOperation(result.operationId!!, result.proof!!, result.commitId)
                    error("Boundary not reached")
                } else {
                    val old = File(root, "boundary.txt").readText().split(':')
                    assertEquals(phase, old[0]); assertNotEquals(Process.myPid().toString(), old[1])
                    val committed = phase !in listOf("PREPARED", "EXECUTING")
                    val pending = session.pendingOperations()
                    when (phase) {
                        "PREPARED" -> assertEquals(NativeMdbxOperationStatus.NOT_APPLIED, pending.single().status)
                        "EXECUTING" -> assertEquals(NativeMdbxOperationStatus.UNKNOWN, pending.single().status)
                        "ACKED" -> assertTrue(pending.isEmpty())
                        else -> assertEquals(NativeMdbxOperationStatus.COMMITTED, pending.single().status)
                    }
                    assertEquals(if (action == "create" && committed) 1 else 0, session.objects(project, revision).items.count { it.id == created })
                    val detail = session.reveal(entry, revision)
                    assertEquals(if (action == "edit" && committed) "After" else "Before", detail.item.title)
                    assertContentEquals(if (action == "edit" && committed) byteArrayOf(4,5,6,7) else byteArrayOf(1,2,3), session.attachment(revision, detail.attachments.single()))
                    assertEquals(if (action == "snapshot" && committed) 1 else 0, session.snapshots(revision).items.size)
                    val history = session.history(revision).items.map { it.id }
                    session.pendingOperations()
                    assertEquals(history, session.history(revision).items.map { it.id })
                    println("ANDROID_NATIVE_RECOVERED action=$action phase=$phase oldPid=${old[1]} newPid=${Process.myPid()} noReplay=true")
                }
            }
        } finally { session.close(); local.close() }
    }
}
