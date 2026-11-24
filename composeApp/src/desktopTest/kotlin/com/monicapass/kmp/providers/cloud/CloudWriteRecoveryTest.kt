package com.monicapass.kmp.providers.cloud

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.models.Meta
import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.JvmBackupPayloadStore
import com.monicapass.kmp.providers.backup.BackupPayloadStore
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.toByteString
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import kotlin.test.*

class CloudWriteRecoveryTest {
    private val account = SavedCloudAccount(CloudProvider.ONEDRIVE, "synthetic-client", "stable", "synthetic@example.invalid", "Synthetic",
        CloudOAuthTokens("synthetic-access", "synthetic-refresh", 5000, emptySet()))
    private val key = CloudFileKey(account.identity, "drive", "file")
    private fun encrypted(name: String): ByteArray {
        val base = KeePassDatabase.Ver4x.create("Root", Meta(name = name), Credentials.from(EncryptedValue.fromString("synthetic-native-master")))
        val db = base.copy(header = base.header.copy(kdfParameters = KdfParameters.Aes(6000UL, ByteArray(32) { 7 }.toByteString())))
        return ByteArrayOutputStream().also { db.encode(it) }.toByteArray()
    }

    private inner class Drive(var bytes: ByteArray, var etag: String? = "\"v1\"") : CloudDrive {
        override val accountIdentity = account.identity
        var reads = 0
        override suspend fun root(): CloudFileMetadata = error("unused")
        override suspend fun list(folder: CloudFileKey): List<CloudFileMetadata> = error("unused")
        override suspend fun stat(key: CloudFileKey) = CloudFileMetadata(key, "Synthetic.kdbx", CloudFileKind.FILE, bytes.size.toLong(), etag, null, null)
        override suspend fun read(key: CloudFileKey): CloudFileRead { reads++; return CloudFileRead(stat(key), bytes.copyOf(), providerSha256(bytes)) }
        override suspend fun createFolder(parent: CloudFileKey, name: String): CloudFileMetadata = error("unused")
    }
    private inner class Fixture {
        val directory = Files.createTempDirectory("monica-cloud-recovery-owned-").toFile()
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(), workerContext = Dispatchers.IO)
        val old = encrypted("Old"); val next = encrypted("New")
        val drive = Drive(old.copyOf())
        val payloads = JvmBackupPayloadStore(directory.resolve("pending"), 1)
        var writes = 0
        var commit = true
        var result = CloudConditionalResult.WRITTEN
        var error: Exception? = null
        var duringWrite: suspend (CloudWriteIntent) -> Unit = {}
        val writer = object : VerifiedCloudConditionalWriter {
            override suspend fun replace(key: CloudFileKey, expectedEtag: String, encryptedBytes: ByteArray, ensureActive: () -> Unit): CloudConditionalResult {
                val intent = vault.getProviderConnections().pendingCloudWrites.getValue(key.identity)
                assertEquals(expectedEtag, intent.expectedEtag)
                val retained = payloads.cloudRecovery.read(intent.id)
                try { assertContentEquals(old, retained) } finally { retained.fill(0) }
                assertEquals(providerSha256(encryptedBytes), intent.newSha256)
                duringWrite(intent); ensureActive(); writes++
                if (commit && result != CloudConditionalResult.CONFLICT) { drive.bytes = encryptedBytes.copyOf(); drive.etag = "\"v2\"" }
                error?.let { throw it }
                return result
            }
        }
        fun source(writer: VerifiedCloudConditionalWriter? = this.writer, payloads: BackupPayloadStore = this.payloads) = CloudKeePassSource(vault, drive, key, payloads, { 1000 }, writer)
        suspend fun close() {
            vault.close(); old.fill(0); next.fill(0); drive.bytes.fill(0)
            val target = directory.toPath().toAbsolutePath().normalize()
            check(target.parent == java.nio.file.Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize())
            check(target.fileName.toString().startsWith("monica-cloud-recovery-owned-"))
            directory.deleteRecursively()
        }
    }
    private fun fixture(action: suspend CoroutineScope.(Fixture) -> Unit): Unit = runBlocking {
        val f = Fixture()
        try { f.vault.create("synthetic-vault-master"); f.vault.saveCloudAccount(account, null, f.vault.sessionGeneration); action(f) }
        finally { f.close() }
    }
    private suspend fun open(source: CloudKeePassSource): String = source.read().let { read -> read.bytes.fill(0); read.revision }
    private suspend fun code(expected: KeePassFailureCode, action: suspend () -> Unit) =
        assertEquals(expected, assertFailsWith<KeePassProviderException> { action() }.code)

    @Test fun exactNativeCiphertextRecoveryAndEncryptedIntentPrecedeWriteAndRemainAfterVerification() = fixture { f ->
        val source = f.source(); val oldHash = open(source)
        assertTrue(source.writable)
        assertEquals(providerSha256(f.next), source.write(oldHash, f.old, f.next) {})
        val current = f.vault.getProviderConnections()
        assertTrue(current.pendingCloudWrites.isEmpty())
        val point = current.cloudRecoveryHistory.single()
        assertEquals(CloudRecoveryStatus.VERIFIED_WRITE, point.status)
        val retained = f.payloads.cloudRecovery.read(point.intent.id)
        try { assertContentEquals(f.old, retained) } finally { retained.fill(0) }
        assertFalse(f.storage.read()!!.decodeToString().contains(point.intent.id))
        assertFalse(Json.encodeToString(f.vault.exportPortableData(1)).contains(point.intent.id))
        assertEquals(1, f.writes)
    }

    @Test fun droppedSuccessResponseSurvivesColdReopenAndNeverAutomaticallyRetries() = fixture { f ->
        f.result = CloudConditionalResult.UNCERTAIN
        val source = f.source(); val oldHash = open(source)
        code(KeePassFailureCode.WRITE_UNCERTAIN) { source.write(oldHash, f.old, f.next) {} }
        assertFalse(source.writable)
        f.vault.lock(); assertIs<VaultOpenResult.Success>(f.vault.unlock("synthetic-vault-master"))
        val reopened = f.source(); open(reopened)
        val review = assertNotNull(reopened.reviewPending())
        assertTrue(review.matchesNew); assertFalse(review.matchesPrevious)
        code(KeePassFailureCode.WRITE_UNCERTAIN) { reopened.write(oldHash, f.old, f.next) {} }
        assertEquals(1, f.writes); assertEquals(1, f.vault.getProviderConnections().pendingCloudWrites.size)
        reopened.acknowledge(review)
        assertTrue(f.vault.getProviderConnections().pendingCloudWrites.isEmpty())
        assertEquals(CloudRecoveryStatus.REVIEWED, f.vault.getProviderConnections().cloudRecoveryHistory.single().status)
        assertEquals(1, f.writes)
    }

    @Test fun reviewedResultThatChangesAgainCannotClearPendingMarker() = fixture { f ->
        f.result = CloudConditionalResult.UNCERTAIN
        val source = f.source(); val hash = open(source)
        code(KeePassFailureCode.WRITE_UNCERTAIN) { source.write(hash, f.old, f.next) {} }
        val review = assertNotNull(source.reviewPending())
        f.drive.bytes = f.old.copyOf(); f.drive.etag = "\"external\""
        code(KeePassFailureCode.CONFLICT) { source.acknowledge(review) }
        assertEquals(1, f.vault.getProviderConnections().pendingCloudWrites.size); assertEquals(1, f.writes)
    }

    @Test fun remoteConflictAndUnexpectedTransportErrorRetainOldCiphertextWithoutRetry() = fixture { f ->
        f.result = CloudConditionalResult.CONFLICT
        val source = f.source(); val hash = open(source)
        code(KeePassFailureCode.CONFLICT) { source.write(hash, f.old, f.next) {} }
        assertEquals(CloudRecoveryStatus.CONFLICT, f.vault.getProviderConnections().cloudRecoveryHistory.single().status)
        assertContentEquals(f.old, f.drive.bytes)
        f.result = CloudConditionalResult.WRITTEN; f.error = java.io.IOException("synthetic secret provider body")
        val another = f.source(); val secondHash = open(another)
        val error = assertFailsWith<KeePassProviderException> { another.write(secondHash, f.old, f.next) {} }
        assertEquals(KeePassFailureCode.WRITE_UNCERTAIN, error.code); assertFalse(error.toString().contains("secret"))
        assertEquals(1, f.vault.getProviderConnections().pendingCloudWrites.size); assertEquals(2, f.writes)
    }

    @Test fun unreadableRecoveryOrWeakRevisionOrUnverifiedWriterCannotWrite() = fixture { f ->
        val source = f.source(writer = null); val hash = open(source)
        assertFalse(source.writable)
        code(KeePassFailureCode.READ_ONLY) { source.write(hash, f.old, f.next) {} }
        f.drive.etag = "W/\"weak\""
        val weak = f.source(); open(weak)
        code(KeePassFailureCode.READ_ONLY) { weak.write(hash, f.old, f.next) {} }
        f.drive.etag = "\"v1\""
        val broken = object : BackupPayloadStore by f.payloads {
            override val cloudRecovery: BackupPayloadStore get() = this
            override suspend fun read(id: String) = byteArrayOf(1)
        }
        val damaged = f.source(payloads = broken); open(damaged)
        code(KeePassFailureCode.RECOVERY_FAILED) { damaged.write(hash, f.old, f.next) {} }
        assertEquals(0, f.writes); assertTrue(f.vault.getProviderConnections().pendingCloudWrites.isEmpty())
    }

    @Test fun sourceChangedBeforeRecoveryOrLockBeforeSideEffectRejectsWrite() = fixture { f ->
        val source = f.source(); val hash = open(source)
        f.drive.bytes = f.next.copyOf(); f.drive.etag = "\"external\""
        code(KeePassFailureCode.CONFLICT) { source.write(hash, f.old, f.next) {} }
        assertEquals(0, f.writes)
        f.drive.bytes = f.old.copyOf(); f.drive.etag = "\"v1\""
        val fresh = f.source(); val freshHash = open(fresh)
        f.duringWrite = { f.vault.lock() }
        assertFailsWith<CancellationException> { fresh.write(freshHash, f.old, f.next) {} }
        assertEquals(0, f.writes)
        assertIs<VaultOpenResult.Success>(f.vault.unlock("synthetic-vault-master"))
        assertEquals(1, f.vault.getProviderConnections().pendingCloudWrites.size)
    }

    @Test fun staleWholeProviderSaveCannotEraseRollbackOrResurrectCloudJournalAndHistory() = fixture { f ->
        val stale = f.vault.getProviderConnections()
        f.result = CloudConditionalResult.UNCERTAIN
        val source = f.source(); val hash = open(source)
        code(KeePassFailureCode.WRITE_UNCERTAIN) { source.write(hash, f.old, f.next) {} }
        val pending = f.vault.getProviderConnections()
        f.vault.saveProviderConnections(stale, f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
        assertEquals(pending.pendingCloudWrites, f.vault.getProviderConnections().pendingCloudWrites)
        source.acknowledge(assertNotNull(source.reviewPending()))
        val finished = f.vault.getProviderConnections()
        f.vault.saveProviderConnections(pending, f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
        assertEquals(finished.cloudRecoveryHistory, f.vault.getProviderConnections().cloudRecoveryHistory)
        assertTrue(f.vault.getProviderConnections().pendingCloudWrites.isEmpty())
        assertEquals(1, f.writes)
    }

    @Test fun cloudBudgetIsSeparateFromSchedulingAndRetainedSteamRecovery() = fixture { f ->
        val scheduler = "00000000-0000-0000-0000-000000000001"
        val steam = "00000000-0000-0000-0000-000000000002"
        f.payloads.create(scheduler, f.old)
        f.payloads.steamReplacement.create(steam, f.old)
        val source = f.source(); val hash = open(source)
        source.write(hash, f.old, f.next) {}
        assertEquals(1, f.directory.resolve("pending/cloud-recovery").listFiles()!!.size)
        assertTrue(f.directory.resolve("pending/$scheduler.pending").isFile)
        assertTrue(f.directory.resolve("pending/steam-replacements/$steam.pending").isFile)
    }
}
