package com.monicapass.kmp.providers.backup

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

class FolderBackupServiceTest {
    private val localPassword = "local synthetic master"
    private val archivePassword = "independent synthetic archive"
    private val target = FolderBackupTarget("synthetic destination", "Synthetic")
    private class Files : FolderBackupGateway {
        override val available = true
        val data = mutableMapOf<String, ByteArray>()
        var loseReply = false
        var install = "own-installation"
        override suspend fun choose() = FolderBackupTarget("synthetic destination", "Synthetic")
        override suspend fun installation() = install
        override suspend fun create(target: FolderBackupTarget, name: String, bytes: ByteArray): String {
            check(name !in data); data[name] = bytes.copyOf(); if (loseReply) error("lost creation receipt")
            return name
        }
        override suspend fun find(target: FolderBackupTarget, name: String) = name.takeIf { it in data }
        override suspend fun read(target: FolderBackupTarget, name: String, handle: String) = data.getValue(name).copyOf()
        override suspend fun prune(target: FolderBackupTarget, version: FolderBackupVersion): Boolean {
            val bytes = data[version.name] ?: return true
            if (providerSha256(bytes) != version.hash) return false
            data.remove(version.name); return true
        }
    }
    private fun vault(storage: MemoryVaultStorage = MemoryVaultStorage()) = SecureVaultService(storage, JvmVaultCrypto(), workerContext = Dispatchers.Unconfined)

    @Test fun independentFileRestoresInEmptyInstallationWithoutSourcePasswordOrSchedulingSecrets() = runBlocking {
        val source = vault(); val restored = vault(); val fs = Files()
        try {
            source.create(localPassword); source.saveEntry(VaultEntry("one", "Synthetic", "user", "secret"), 1)
            val service = FolderBackupService(source, fs) { 10L }
            service.configure(target, archivePassword, 24, 2, true)
            val version = service.runDue().versions.single()
            val bytes = service.reviewedBytes(version)
            assertEquals(VaultRestoreResult.InvalidCredentials, restored.restoreEncryptedBackup(bytes, localPassword))
            assertEquals(VaultRestoreResult.Success, restored.restoreEncryptedBackup(bytes, archivePassword))
            assertEquals("secret", restored.getAll().single().password)
            assertEquals(FolderBackupConfig(), restored.folderBackupInfo().first)
            assertFalse(bytes.decodeToString().contains(archivePassword))
            val (revision, count) = source.previewFolderBackup(bytes, archivePassword)
            assertEquals(1, count)
            source.saveEntry(VaultEntry("two", "After review", "", ""), 2)
            assertIs<VaultRestoreResult.StorageFailure>(source.restoreEncryptedBackup(bytes, archivePassword, source.sessionGeneration, revision))
            assertEquals(2, source.getAll().size)
            val reviewedAgain = source.previewFolderBackup(bytes, archivePassword)
            assertEquals(VaultRestoreResult.Success, source.restoreEncryptedBackup(bytes, archivePassword, source.sessionGeneration, reviewedAgain.first))
            source.lock(); assertEquals(VaultOpenResult.Success, source.unlock(localPassword)); assertEquals(1, source.getAll().size)
            assertEquals(target, source.folderBackupInfo().first.target); bytes.fill(0)
        } finally { source.close(); restored.close() }
    }

    @Test fun periodicAndContentChangesExcludeReceiptsAndPreserveUnownedOrReplacedFiles() = runBlocking {
        val source = vault(); val fs = Files(); var now = 1_000L
        try {
            source.create(localPassword)
            val service = FolderBackupService(source, fs) { now }
            service.configure(target, archivePassword, 1, 2, true)
            val first = service.runDue().versions.single()
            repeat(3) { now += 30_000; service.runDue() }; assertEquals(1, fs.data.size)
            source.saveEntry(VaultEntry("one", "Changed", "", ""), 1)
            assertEquals(2, service.runDue().versions.size)
            fs.data["unrelated.mkv"] = byteArrayOf(8)
            fs.data[first.name] = byteArrayOf(9)
            now += 3_600_000; val result = service.runDue()
            assertEquals(BackupStatus.RETENTION, result.status); assertEquals(3, result.versions.size)
            assertContentEquals(byteArrayOf(9), fs.data[first.name]); assertContentEquals(byteArrayOf(8), fs.data["unrelated.mkv"])
            now += 3_600_000; service.runDue(); assertEquals(4, fs.data.size)
            fs.install = "different installation"; assertFails { service.runDue(true) }; assertEquals(4, fs.data.size)
        } finally { source.close() }
    }

    @Test fun crashAfterCreateFindsExactlyOneFileAndVerifiesBytesWithoutWritingAgain() = runBlocking {
        val source = vault(); val fs = Files()
        try {
            source.create(localPassword)
            val first = FolderBackupService(source, fs) { 1_000 }
            first.configure(target, archivePassword, 24, 1, false); fs.loseReply = true
            val failed = first.runDue(); assertEquals(BackupStatus.REVIEW, failed.status); assertNotNull(failed.pending)
            source.lock(); source.unlock(localPassword); fs.loseReply = false
            val after = FolderBackupService(source, fs) { 2_000 }.runDue(true)
            assertNull(after.pending); assertEquals(BackupStatus.COMPLETE, after.status); assertEquals(1, fs.data.size)
            assertEquals(failed.pending!!.name, after.versions.single().name)
        } finally { source.close() }
    }

    @Test fun windowsRetentionRejectsChangedBytesAndDeletesOnlyTheVerifiedOpenFile() = runBlocking {
        org.junit.Assume.assumeTrue(com.sun.jna.Platform.isWindows())
        val directory = java.nio.file.Files.createTempDirectory("monica-folder-retention-").toRealPath()
        val gateway = DesktopFolderBackupGateway(directory.toFile()) { directory.toFile() }
        assertEquals(directory.toRealPath().toString(), gateway.choose()?.location)
        val folder = FolderBackupTarget(directory.toString(), "test")
        val name = "monica-auto-" + "a".repeat(32) + "-" + "b".repeat(32) + ".mkv"
        val original = "synthetic complete version".encodeToByteArray()
        val handle = gateway.create(folder, name, original)
        val receipt = FolderBackupVersion(name, providerSha256(original), 1, 1, handle)
        assertFails { gateway.create(folder, name, byteArrayOf(1)) }
        java.nio.file.Files.write(directory.resolve(name), byteArrayOf(9))
        assertFalse(gateway.prune(folder, receipt)); assertContentEquals(byteArrayOf(9), gateway.read(folder, name, handle))
        java.nio.file.Files.write(directory.resolve(name), original)
        assertTrue(gateway.prune(folder, receipt)); assertNull(gateway.find(folder, name))
    }
}
