package com.monicapass.kmp.providers.mdbx.sync

import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.mdbx.MdbxSyncSummary
import com.monicapass.kmp.providers.webdav.*
import java.io.*
import java.nio.channels.FileChannel
import java.nio.file.*
import java.util.UUID
import kotlinx.coroutines.*

/** Coordinates one local source, account environment and remote path; never stores WebDAV credentials here. */
internal suspend fun nativeRemoteSync(native: NativeMdbxSession, access: NativeMdbxJournalAccess,
    saved: SavedWebDavConnection, remote: String, bootstrapProof: String? = null,
    registrationOnly: Boolean = false, clientFactory: (WebDavAccount) -> WebDavClient = ::createWebDavClient): MdbxSyncSummary = withContext(Dispatchers.IO) {
    require(!registrationOnly || bootstrapProof != null)
    val origin = native.currentSourceIdentity()
    val route = MdbxRemoteSyncPaths.normalizePath(remote)
    require(route == remote && route.endsWith(".mdbx", ignoreCase = true))
    val fields = listOf(origin, saved.id, webDavProviderIdentity(saved.account), route)
    val scope = providerSha256(fields.joinToString("") { "${it.length}:$it" }.encodeToByteArray())
    val (root, cipher) = access.remoteSyncFiles(scope)
    Files.createDirectories(root); require(root.toRealPath() == root.toAbsolutePath().normalize())
    val (vaultId, deviceId) = native.withSyncCiphertext(origin) { it.identifiers() }
    val engine = NativeMdbx2SyncEngine(native, origin, vaultId, deviceId)
    val client = clientFactory(saved.account)
    try {
        FileChannel.open(root.resolve("run.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { lock ->
            checkNotNull(lock.tryLock()) { "A synchronization is active" }.use {
                val store = MdbxSyncStateStore(CheckpointFile(root.resolve("checkpoint.enc"), scope, cipher))
                val coordinator = Mdbx2RemoteSyncCoordinator(root.toFile(), object : Mdbx2SyncSessionProvider {
                    override suspend fun <T> withSession(databaseId: Long, block: suspend (Mdbx2SyncEngine) -> T) = block(engine)
                }, store)
                val transport = MdbxWebDavTransport(client) { native.withSyncCiphertext(origin) { it.identifiers() } }
                if (store.read(1).exportCheckpoint == null) {
                    if (bootstrapProof != null) {
                        // Only a new download, checked before native open, may adopt a remote bootstrap.
                        native.withSyncCiphertext(origin) { it.identifiers() }
                        val remoteFile = client.read(WebDavPath(route), WebDavClient.DEFAULT_MAX_FILE_BYTES)
                        try { check(providerSha256(remoteFile.bytes) == bootstrapProof) } finally { remoteFile.bytes.fill(0) }
                        native.withSyncCiphertext(origin) { it.identifiers() }
                        coordinator.registerDownloadedBootstrap(1, route)
                    } else coordinator.publishBootstrap(1, route, transport)
                }
                if (registrationOnly) return@withContext MdbxSyncSummary(0, 0, 0, 0, 0)
                val result = coordinator.synchronize(1, route, transport)
                MdbxSyncSummary(result.uploadedSegments, result.downloadedSegments,
                    result.uploadedBlobs + result.downloadedBlobs, result.conflicts, result.blockedStreams)
            }
        }
    } finally { client.close() }
}

/** Each bounded frame is bound to this profile, source, endpoint, random write ID, count and position. */
private class CheckpointFile(private val path: Path, private val scope: String, private val cipher: NativeMdbxJournalCipher) : MdbxSyncStateDao {
    override suspend fun get(databaseId: Long): MdbxSyncStateEntity? {
        require(databaseId == 1L)
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return null
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) in 1..MAX.toLong()+8192)
        DataInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)).use { input ->
            val generation = UUID.fromString(input.readUTF()); val count = input.readInt(); require(count in 1..64)
            val decoded = ByteArrayOutputStream()
            for (i in 0 until count) {
                val length = input.readInt(); require(length in 1..(FRAME+64))
                val frame = ByteArray(length); input.readFully(frame)
                val plain = try { cipher.open("$scope:$generation:$count:$i", frame) } finally { frame.fill(0) }
                try { require(decoded.size() + plain.size <= MAX); decoded.write(plain) } finally { plain.fill(0) }
            }
            require(input.read() == -1); val bytes = decoded.toByteArray()
            return try { MdbxSyncStateEntity(databaseId, bytes.decodeToString(throwOnInvalidSequence = true)) } finally { bytes.fill(0) }
        }
    }
    override suspend fun upsert(state: MdbxSyncStateEntity) {
        require(state.databaseId == 1L)
        val bytes = state.stateJson.encodeToByteArray(); require(bytes.size in 1..MAX)
        val tmp = Files.createTempFile(path.parent, "cursor-", ".tmp")
        try {
            FileOutputStream(tmp.toFile()).use { file ->
                val output = DataOutputStream(file); val generation = UUID.randomUUID()
                val count = (bytes.size + FRAME - 1) / FRAME
                output.writeUTF(generation.toString()); output.writeInt(count)
                repeat(count) { i ->
                    val part = bytes.copyOfRange(i * FRAME, minOf((i+1)*FRAME, bytes.size))
                    val encrypted = try { cipher.seal("$scope:$generation:$count:$i", part) } finally { part.fill(0) }
                    try { output.writeInt(encrypted.size); output.write(encrypted) } finally { encrypted.fill(0) }
                }
                output.flush(); file.fd.sync()
            }
            currentCoroutineContext().ensureActive()
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { bytes.fill(0); Files.deleteIfExists(tmp) }
    }
    override suspend fun delete(databaseId: Long) { error("Sync checkpoints are retained") }
    private companion object { const val FRAME = 48 * 1024; const val MAX = FRAME * 64 }
}
