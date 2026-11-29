package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import javax.swing.JPanel
import com.monicapass.kmp.vault.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlin.test.*

class MdbxCompletePackageTest {
    private val password = "synthetic-complete-package"
    private fun secrets() = object : SecureSecretStore {
        val entries = mutableMapOf<String, ByteArray>()
        override suspend fun get(alias: String) = entries[alias]?.copyOf()
        override suspend fun put(alias: String, secret: ByteArray) { entries[alias] = secret.copyOf() }
        override suspend fun contains(alias: String) = alias in entries
        override suspend fun delete(alias: String) { entries.remove(alias)?.fill(0) }
    }

    @Test fun nativeLoginListingIsSummaryOnlyAndDisclosureRejectsStaleRevisionAndLock() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-native-login-")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val path = root.resolve("login.mdbx")
        val session = NativeMdbxWorkspaceSession(path, DesktopMdbxJournalAccess(local, root.resolve("install"), secrets()))
        try {
            local.create(password); var rev = session.open(password, null, true, false)
            suspend fun accept(result: MdbxWriteResult) { rev = result.revision; result.operation?.let { session.acknowledgeOperation(it) } }
            accept(session.write(rev, MdbxChange.Folder(title = "Folder")))
            val folder = session.folders(expected = rev).items.single().id
            val payload = MdbxLoginPayload.encode(null, MdbxLoginDraft("Login","user","native-secret","https://example.invalid"))
            accept(session.write(rev, MdbxChange.Entry(folder = folder,type = "login",title = "Login",payload = payload)))
            var live = true
            val source = mdbxLoginSource(SavedMdbxConnection(path.toString(),"Synthetic"),session,rev) { live }
            val summary = source.summaries().single(); assertTrue(summary.urls.isEmpty())
            assertEquals("native-secret", source.resolve(summary.id)?.password)
            accept(session.write(rev, MdbxChange.Entry(id = summary.id,folder = folder,type = "login",title = "Changed",payload = payload)))
            assertFails { source.resolve(summary.id) }; live = false
            assertFails { source.summaries() }; assertFails { source.resolve(summary.id) }
        } finally { session.lock(); local.close(); root.toFile().deleteRecursively() }
    }

    @Test fun exportedPackageRetainsCurrentAndHistoricalBlobsAndRejectsMissingCiphertext() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-complete-package-")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertIs<VaultCreateResult.Success>(local.create(password))
        val access = DesktopMdbxJournalAccess(local, root.resolve("installation"), secrets())
        val archive = root.resolve("independent.zip")
        val session = NativeMdbxWorkspaceSession(root.resolve("source.mdbx"), access) { from ->
            Files.copy(from, archive); archive.toString()
        }
        val original = ByteArray(2 * 1024 * 1024) { (it % 251).toByte() }
        try {
            var revision = session.open(password, null, true, false)
            suspend fun accept(result: MdbxWriteResult) { revision = result.revision; result.operation?.let { session.acknowledgeOperation(it) } }
            accept(session.write(revision, MdbxChange.Folder(title = "Synthetic")))
            val folder = session.folders(expected = revision).items.single().id
            val upload = MdbxUpload("historical.bin", null, original.copyOf())
            try { accept(session.write(revision, MdbxChange.Entry(folder = folder, type = "login", title = "Before",
                payload = "{\"password_plain\":\"synthetic\",\"future\":9007199254740993}", uploads = listOf(upload)))) }
            finally { upload.clear() }
            val item = session.items(folder, revision).items.single()
            val initial = session.reveal(item.id, revision)
            accept(session.changeSnapshot(revision, MdbxSnapshotAction.CREATE, "Retained"))
            val snapshot = session.snapshots(revision).items.single().id
            val second = MdbxUpload("current.bin", null, ByteArray(3 * 1024 * 1024) { 73 })
            try { accept(session.write(revision, MdbxChange.Entry(item.id, folder, "login", "After", initial.payload,
                uploads = listOf(second), removed = setOf(initial.attachments.single().id)))) }
            finally { second.clear() }
            val history = session.history(revision).items.map { it.id }
            assertEquals(archive.toString(), session.exportComplete(revision))
            session.lock()
            val restored = root.resolve("restored.mdbx")
            val gateway = DesktopMdbxWorkspaceGateway(DesktopExchangeFileGateway(JPanel()), access)
            val archiveHash = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(archive))
            val selected = gateway.stageCompleteImport(archive, restored)
            val rejectedPassword = gateway.session(selected.location)
            try { assertFails { rejectedPassword.open("wrong-synthetic-password", null, false, false) } }
            finally { rejectedPassword.lock() }
            assertFalse(Files.exists(restored))
            // A new gateway reconstructs the import from its persisted location.
            val cold = DesktopMdbxWorkspaceGateway(DesktopExchangeFileGateway(JPanel()), access).session(selected.location)
            try {
                var fresh = cold.open(password, null, false, false)
                val current = cold.reveal(item.id, fresh)
                assertEquals("After", current.item.title); assertEquals(initial.payload, current.payload)
                assertContentEquals(ByteArray(3 * 1024 * 1024) { 73 }, cold.attachment(fresh, current.attachments.single()))
                assertEquals(history, cold.history(fresh).items.map { it.id })
                assertEquals(snapshot, cold.snapshots(fresh).items.single().id)
                fresh = cold.changeSnapshot(fresh, MdbxSnapshotAction.RESTORE, snapshot).revision
                val historical = cold.reveal(item.id, fresh)
                assertEquals("Before", historical.item.title); assertEquals(initial.payload, historical.payload)
                assertContentEquals(original, cold.attachment(fresh, historical.attachments.single()))
            } finally { cold.lock() }
            assertContentEquals(archiveHash, java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(archive)))
            assertFails { gateway.stageCompleteImport(archive, restored) }
            val missing = root.resolve("missing-blob")
            Files.newInputStream(archive).use { NativeMdbxPackage.unpack(it, missing) }
            val blob = Files.walk(missing.resolve("vault.mdbx.blobs")).use { it.filter(Files::isRegularFile).findFirst().orElseThrow() }
            // Only this test's newly extracted corruption fixture is modified.
            Files.delete(blob)
            val corrupt = NativeMdbxSession(missing.resolve("vault.mdbx"), access.deviceId(), journalFactory = access.journalFactory())
            val rejected = root.resolve("must-not-publish.mdbx")
            try { assertFails { corrupt.copyComplete(corrupt.open(password), rejected, true) } }
            finally { corrupt.close() }
            assertFalse(Files.exists(rejected)); assertTrue(Files.isRegularFile(archive))
        } finally { session.lock(); local.close(); original.fill(0) }
    }

    @Test fun untrustedPackagePathsAndBoundedExpansionCannotEscapeNewDirectory() {
        val root = Files.createTempDirectory("mdbx-package-validation-")
        fun archive(name: String, data: ByteArray): ByteArray = ByteArrayOutputStream().also { target ->
            ZipOutputStream(target).use { zip -> zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() }
        }.toByteArray()
        for ((i, name) in listOf("../escape", "vault.mdbx.blobs/../escape", "vault.mdbx.blobs/a/../../escape", "/absolute", "vault.mdbx.blobs/C:/escape").withIndex()) {
            assertFails { NativeMdbxPackage.unpack(archive(name, byteArrayOf(1)).inputStream(), root.resolve("case$i")) }
        }
        assertFalse(Files.exists(root.resolve("escape")))
        val expanded = root.resolve("large.zip")
        ZipOutputStream(Files.newOutputStream(expanded)).use { zip ->
            zip.putNextEntry(ZipEntry("vault.mdbx"))
            val chunk = ByteArray(1024 * 1024)
            repeat(513) { zip.write(chunk) }
            zip.closeEntry()
        }
        assertFails { Files.newInputStream(expanded).use { NativeMdbxPackage.unpack(it, root.resolve("over-limit")) } }
        assertTrue(Files.size(root.resolve("over-limit/vault.mdbx")) <= NativeMdbxPackage.MAX_BYTES)
    }
}
